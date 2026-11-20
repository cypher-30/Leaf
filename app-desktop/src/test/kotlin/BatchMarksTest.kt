import leaf.app.AppState
import leaf.app.BatchAction
import leaf.app.BatchItem
import leaf.app.BatchRunner
import leaf.app.BatchSettings
import leaf.app.BatchStatus
import leaf.app.MarkOptions
import leaf.app.Workflow
import leaf.app.WorkflowStep
import leaf.app.WorkflowStore
import leaf.pdf.PageMarkKind
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F069/F070: watermark, header or footer, Bates numbers (counting on across files), turning pages and saving the words, in Batch and in saved workflows. */
class BatchMarksTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private val form = File("../testdata/leaf-test-2-form.pdf") // 2 pages
    private fun dir(): File = Files.createTempDirectory("leaf-bmarks").toFile().also { it.deleteOnExit() }
    @BeforeTest fun dataFolder() { PdfBoxTools.dataDir = Files.createTempDirectory("leaf-bmarks-data").toFile() }

    private fun run(files: List<File>, s: BatchSettings): List<BatchItem> {
        val items = files.map { BatchItem(it) }
        BatchRunner.run(PdfBoxTools, items, s, cancelled = { false })
        return items
    }

    @Test fun batesNumbersCountOnFromOneFileToTheNext() {
        val d = dir(); val a = File(d, "a.pdf").also { report.copyTo(it) }; val b = File(d, "b.pdf").also { form.copyTo(it) }
        val items = run(listOf(a, b), BatchSettings(BatchAction.Bates, option = "BottomRight|4|7|1|CASE-|"))
        assertEquals(listOf(BatchStatus.Done, BatchStatus.Done), items.map { it.status }, items.map { it.note }.toString())
        assertEquals("CASE-0007 to CASE-0017.", items[0].note); assertEquals("CASE-0018 to CASE-0019.", items[1].note)
        Pdf.open(items[1].output!!).use { assertTrue(it.view.text(0).contains("CASE-0018")); assertEquals(2, it.pageMarks().counts[PageMarkKind.Bates]) }
        assertTrue(report.readBytes().contentEquals(a.readBytes()), "the original is not changed")
        val again = run(listOf(a, b), BatchSettings(BatchAction.Bates, option = "BottomRight|4|7|0|CASE-|"))
        assertEquals("CASE-0007 to CASE-0008.", again[1].note, "each file starts again when counting on is off")
    }

    @Test fun watermarkHeaderTurnAndWords() {
        val d = dir(); val f = File(d, "r.pdf").also { report.copyTo(it) }
        val w = run(listOf(f), BatchSettings(BatchAction.Watermark, option = "0|DRAFT")).single()
        assertEquals(BatchStatus.Done, w.status, w.note); Pdf.open(w.output!!).use { assertTrue(it.view.text(3).contains("DRAFT")) }
        val h = run(listOf(f), BatchSettings(BatchAction.HeaderFooter, option = "TopLeft|{file} p{page}/{pages}")).single()
        assertEquals(BatchStatus.Done, h.status, h.note); Pdf.open(h.output!!).use { assertTrue(it.view.text(1).contains("p2/11"), it.view.text(1).take(200)) }
        val t = run(listOf(f), BatchSettings(BatchAction.Turn, option = "90")).single()
        Pdf.open(t.output!!).use { val s = it.view.pageSize(0); assertTrue(s.widthPt > s.heightPt, "turned sideways") }
        val x = run(listOf(f), BatchSettings(BatchAction.ToText, option = "Markdown")).single()
        assertEquals("r.md", x.output!!.name); assertTrue(x.output!!.readText().contains("Honey Bee"))
        assertEquals("Type the words for the watermark.", BatchRunner.problem(BatchSettings(BatchAction.Watermark, option = "0| "), 1))
    }

    @Test fun workflowsKeepTheChoicesCanBeChangedAndReordered() {
        val store = WorkflowStore(dir())
        val wf = Workflow("Court bundle", listOf(WorkflowStep(BatchAction.Turn, "180"), WorkflowStep(BatchAction.Bates, "TopRight|5|1|1|EX-|"), WorkflowStep(BatchAction.ToText, "Text")))
        store.save(wf)
        val back = store.list().single(); assertEquals(listOf("180", "TopRight|5|1|1|EX-|", "Text"), back.steps.map { it.option })
        assertEquals("Add Bates numbers (EX-00001, counting on across files)", back.steps[1].describe())
        assertEquals("Saving the words has to be the last step, because a text file cannot go through the other steps.", Workflow("x", listOf(WorkflowStep(BatchAction.ToText, "Text"), WorkflowStep(BatchAction.Turn, "90"))).problem())
        val d = dir(); val f = File(d, "r.pdf").also { report.copyTo(it) }
        val item = run(listOf(f), BatchSettings(BatchAction.Workflow, workflow = back)).single()
        assertEquals(BatchStatus.Done, item.status, item.note); assertEquals("r (Court bundle).txt", item.output!!.name)
        assertTrue(item.output!!.readText().contains("Honey Bee"))
        // (Save the words leaves out repeating headers and footers, Bates numbers among them, so the numbers are checked in a PDF result)
        val pdfWf = Workflow("Numbered", listOf(WorkflowStep(BatchAction.Turn, "180"), WorkflowStep(BatchAction.Bates, "TopRight|5|1|1|EX-|")))
        val made = run(listOf(f), BatchSettings(BatchAction.Workflow, workflow = pdfWf)).single()
        assertEquals("r (Numbered).pdf", made.output!!.name); Pdf.open(made.output!!).use { assertTrue(it.view.text(0).contains("EX-00001")) }

        val s = AppState(); s.workflowStore = store; s.loadWorkflows()
        s.editWorkflow("Court bundle"); assertEquals("Court bundle", s.workflowName); assertEquals(3, s.workflowSteps.size)
        s.moveWorkflowStep(1, -1); assertEquals(BatchAction.Bates, s.workflowSteps[0].action)
        s.moveWorkflowStep(0, -1); assertEquals(BatchAction.Bates, s.workflowSteps[0].action, "the first step cannot go higher")
        s.batchMarkText = "COPY"; s.addWorkflowStep(BatchAction.Watermark); assertEquals("0|COPY", s.workflowSteps.last().option)
        s.removeWorkflowStep(3); s.saveWorkflow(); assertEquals(null, s.workflowError)
        assertEquals(listOf(BatchAction.Bates, BatchAction.Turn, BatchAction.ToText), store.list().single().steps.map { it.action }, "saved under the same name, replacing it")
    }
}
