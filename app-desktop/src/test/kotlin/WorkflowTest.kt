import leaf.app.AppState
import leaf.app.BatchAction
import leaf.app.BatchItem
import leaf.app.BatchRunner
import leaf.app.BatchSettings
import leaf.app.BatchStatus
import leaf.app.Workflow
import leaf.app.WorkflowStep
import leaf.app.WorkflowStore
import leaf.pdf.Protection
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Saved workflows (F070): saving and loading, running a chain of steps on files, and never touching the originals. */
class WorkflowTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir(): File = Files.createTempDirectory("leaf-wf").toFile().also { it.deleteOnExit() }
    private fun copy(name: String, d: File = dir()): File = File(d, name).also { report.copyTo(it) }
    private val tools = PdfBoxTools
    @BeforeTest fun dataFolder() { PdfBoxTools.dataDir = Files.createTempDirectory("leaf-wf-data").toFile() }

    private fun run(f: File, wf: Workflow, password: String = "", folder: File? = null): BatchItem {
        val item = BatchItem(f)
        BatchRunner.runItem(tools, item, BatchSettings(action = BatchAction.Workflow, folder = folder, password = password, workflow = wf), cancelled = { false })
        return item
    }

    @Test fun storeSavesListsAndDeletesAndRoundTripsOptions() {
        val store = WorkflowStore(dir())
        store.save(Workflow("Monthly", listOf(WorkflowStep(BatchAction.Compress, "Strong"), WorkflowStep(BatchAction.ToPictures, "Jpeg|Sharp"))))
        val w = store.list().single(); assertEquals("Monthly", w.name); assertEquals(2, w.steps.size)
        assertEquals(leaf.pdf.CompressPreset.Strong, w.steps[0].compress()); assertEquals(leaf.pdf.PictureFormat.Jpeg to leaf.pdf.PictureDetail.Sharp, w.steps[1].picture())
        assertTrue(store.exists("Monthly")); store.delete("Monthly"); assertTrue(store.list().isEmpty())
    }

    @Test fun invalidWorkflowsAreRefusedInPlainWords() {
        val store = WorkflowStore(dir())
        assertTrue(assertFailsWith<IllegalArgumentException> { store.save(Workflow("", listOf(WorkflowStep(BatchAction.Compress)))) }.message!!.contains("name"))
        assertTrue(assertFailsWith<IllegalArgumentException> { store.save(Workflow("a/b", listOf(WorkflowStep(BatchAction.Compress)))) }.message!!.contains("cannot have"))
        assertTrue(assertFailsWith<IllegalArgumentException> { store.save(Workflow("x", emptyList())) }.message!!.contains("at least one step"))
        assertTrue(assertFailsWith<IllegalArgumentException> { store.save(Workflow("x", listOf(WorkflowStep(BatchAction.ToPictures), WorkflowStep(BatchAction.Compress)))) }.message!!.contains("last step"))
        assertTrue(assertFailsWith<IllegalArgumentException> { store.save(Workflow("x", listOf(WorkflowStep(BatchAction.Workflow)))) }.message!!.contains("another workflow"))
    }

    @Test fun aDamagedWorkflowFileIsLeftOutNotCrashed() {
        val d = dir(); File(d, "bad.workflow").writeText("garbage\nstep=Nonsense:"); File(d, "empty.workflow").writeText("name=Nothing\n")
        val store = WorkflowStore(d); store.save(Workflow("Good", listOf(WorkflowStep(BatchAction.Compress))))
        assertEquals(listOf("Good"), store.list().map { it.name })
    }

    @Test fun twoStepsRunInOrderAndOnlyTheFinalFileIsKept() {
        val f = copy("report.pdf"); val before = f.readBytes()
        val item = run(f, Workflow("Safe copy", listOf(WorkflowStep(BatchAction.Compress, "Strong"), WorkflowStep(BatchAction.AddPassword))), password = "pw")
        assertEquals(BatchStatus.Done, item.status, item.note)
        val out = item.output!!; assertEquals("report (Safe copy).pdf", out.name); assertEquals(Protection.NeedsPassword, tools.protection(out))
        assertTrue(tools.protection(out) != Protection.None, "the final file has the password step applied")
        assertContentEqualsFile(before, f)
        assertEquals(setOf("report.pdf", "report (Safe copy).pdf"), f.parentFile.list()!!.toSet(), "no intermediate files are left behind")
    }

    @Test fun aFolderChoiceSendsTheResultThereAndTheOriginalFolderStaysClean() {
        val f = copy("a.pdf"); val out = dir()
        val item = run(f, Workflow("W", listOf(WorkflowStep(BatchAction.Compress, "Strong"))), folder = out)
        assertTrue(item.status == BatchStatus.Done || item.status == BatchStatus.Skipped, item.note)
        assertEquals(listOf("a.pdf"), f.parentFile.list()!!.toList())
        if (item.status == BatchStatus.Done) assertTrue(out.list()!!.single().startsWith("a (W)"))
    }

    @Test fun aStepThatFailsStopsThatFileAndSaysWhichStep() {
        val bad = File(dir(), "bad.pdf").also { it.writeText("not a pdf") }
        val item = run(bad, Workflow("W", listOf(WorkflowStep(BatchAction.Compress), WorkflowStep(BatchAction.AddPassword))), password = "pw")
        assertEquals(BatchStatus.Failed, item.status); assertTrue(item.note.startsWith("Step 1"), item.note); assertNull(item.output)
        assertEquals(listOf("bad.pdf"), bad.parentFile.list()!!.toList())
    }

    @Test fun missingPasswordIsAskedForBeforeStarting() {
        val wf = Workflow("W", listOf(WorkflowStep(BatchAction.AddPassword)))
        assertEquals("Type the password first.", BatchRunner.problem(BatchSettings(action = BatchAction.Workflow, workflow = wf), 1))
        assertEquals("Choose a workflow, or make one.", BatchRunner.problem(BatchSettings(action = BatchAction.Workflow), 1))
    }

    @Test fun picturesAsTheLastStepMakeAFolder() {
        val f = copy("r.pdf")
        val item = run(f, Workflow("Pics", listOf(WorkflowStep(BatchAction.Compress), WorkflowStep(BatchAction.ToPictures, "Png|Small"))))
        assertEquals(BatchStatus.Done, item.status, item.note); val o = item.output!!; assertTrue(o.isDirectory && o.name == "r (Pics)"); assertTrue(o.list()!!.size >= 11)
    }

    @Test fun stateSavesAChosenWorkflowAndAddsAWholeFolder() {
        val s = AppState(); s.addWorkflowStep(BatchAction.Compress); s.workflowName = "Mine"; s.saveWorkflow()
        assertEquals(listOf("Mine"), s.workflows.map { it.name }); assertEquals("Mine", s.workflowChosen); assertTrue(s.workflowSteps.isEmpty())
        val d = dir(); report.copyTo(File(d, "a.pdf")); report.copyTo(File(d, "B.PDF")); File(d, "notes.txt").writeText("x"); File(d, "sub").mkdirs(); report.copyTo(File(d, "sub/c.pdf"))
        s.addBatchFolder(d); assertEquals(listOf("a.pdf", "B.PDF"), s.batchItems.map { it.file.name })
        s.saveWorkflow(); assertNotNull(s.workflowError)
    }

    private fun assertContentEqualsFile(expected: ByteArray, f: File) = assertTrue(expected.contentEquals(f.readBytes()), "the original file must not change")
}
