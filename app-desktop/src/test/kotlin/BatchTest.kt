import leaf.app.AppState
import leaf.app.BatchAction
import leaf.app.BatchItem
import leaf.app.BatchRunner
import leaf.app.BatchSettings
import leaf.app.BatchStatus
import leaf.app.batchSummary
import leaf.pdf.CompressPreset
import leaf.pdf.OcrQuality
import leaf.pdf.PdfPermissions
import leaf.pdf.PictureDetail
import leaf.pdf.Protection
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Batch: one action on many PDFs, a bad file never stopping the rest, and the originals never changing. */
class BatchTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun dir(): File = Files.createTempDirectory("leaf-batch").toFile().also { it.deleteOnExit() }
    private fun copy(from: File, name: String, d: File = dir()): File = File(d, name).also { from.copyTo(it) }
    private val tools = PdfBoxTools

    @BeforeTest fun dataFolder() { PdfBoxTools.dataDir = Files.createTempDirectory("leaf-batch-data").toFile() }

    private fun run(files: List<File>, s: BatchSettings, stopAfter: Int = Int.MAX_VALUE): List<BatchItem> {
        val items = files.map { BatchItem(it) }; var done = 0
        BatchRunner.run(tools, items, s, cancelled = { done >= stopAfter }, onItem = { d, _ -> done = d })
        return items
    }

    @Test fun compressWorksThroughTheListAndABadFileDoesNotStopTheRest() {
        val a = copy(scan, "scan a.pdf"); val bad = File(dir(), "broken.pdf").also { it.writeText("not a pdf") }; val c = copy(scan, "scan c.pdf")
        val before = listOf(a, bad, c).map { it.readBytes() }
        val items = run(listOf(a, bad, c), BatchSettings(BatchAction.Compress, compress = CompressPreset.Strong))
        assertEquals(listOf(BatchStatus.Done, BatchStatus.Failed, BatchStatus.Done), items.map { it.status })
        assertTrue(items[0].note.endsWith(")."), items[0].note); assertTrue(items[0].note.contains("% smaller"))
        assertEquals("It is damaged or not a PDF Leaf can read.", items[1].note)
        assertEquals(File(a.parentFile, "scan a (compressed).pdf"), items[0].output); assertTrue(items[0].output!!.isFile); assertTrue(items[2].output!!.isFile)
        assertNull(items[1].output); assertEquals(listOf(before[0], before[1], before[2]).map { it.size }, listOf(a, bad, c).map { it.readBytes().size })
        assertTrue(before.indices.all { before[it].contentEquals(listOf(a, bad, c)[it].readBytes()) }, "originals untouched")
        assertEquals("2 done, 1 failed", batchSummary(items))
    }

    @Test fun compressSkipsAFileItCannotMakeSmaller() {
        val f = copy(report, "report.pdf")
        val first = run(listOf(f), BatchSettings(BatchAction.Compress, compress = CompressPreset.Light))[0]
        if (first.status == BatchStatus.Skipped) assertEquals("It would not be smaller, so no copy was made.", first.note)
        else assertEquals(BatchStatus.Done, first.status)
    }

    @Test fun scanToTextReadsScansAndSkipsFilesThatAlreadyHaveText() {
        val s = copy(scan, "scan.pdf"); val r = copy(report, "report.pdf")
        val items = run(listOf(s, r), BatchSettings(BatchAction.ScanToText, quality = OcrQuality.Fast))
        assertEquals(BatchStatus.Done, items[0].status); assertTrue(items[0].note.contains("6 pages read")); assertTrue(items[0].output!!.name == "scan (searchable).pdf")
        assertEquals(BatchStatus.Skipped, items[1].status); assertEquals("Every page already has text.", items[1].note); assertNull(items[1].output)
        assertNull(items[0].progress, "progress is cleared when a file ends")
    }

    @Test fun addingAPasswordProtectsEveryFileAndRefusesOneThatIsAlreadyProtected() {
        val d = dir(); val a = copy(report, "a.pdf", d); val b = copy(scan, "b.pdf", d); val locked = File(d, "c.pdf").also { tools.addPassword(report, "old-pass-12", "", PdfPermissions(), it) }
        val items = run(listOf(a, b, locked), BatchSettings(BatchAction.AddPassword, password = "batch-pass-1"))
        assertEquals(listOf(BatchStatus.Done, BatchStatus.Done, BatchStatus.Failed), items.map { it.status })
        assertEquals("It already has a password or limits. Remove them first.", items[2].note)
        for (i in 0..1) { assertEquals(Protection.NeedsPassword, tools.protection(items[i].output!!)); assertTrue(tools.passwordWorks(items[i].output!!, "batch-pass-1")) }
        assertEquals(Protection.None, tools.protection(a), "the originals are still open")
    }

    @Test fun removingPasswordsHandlesRightWrongAndNoPassword() {
        val d = dir(); val p1 = File(d, "p1.pdf").also { tools.addPassword(report, "shared-1234", "", PdfPermissions(), it) }
        val p2 = File(d, "p2.pdf").also { tools.addPassword(scan, "shared-1234", "", PdfPermissions(), it) }
        val other = File(d, "other.pdf").also { tools.addPassword(report, "different-77", "", PdfPermissions(), it) }
        val open = copy(report, "open.pdf", d)
        val items = run(listOf(p1, other, open, p2), BatchSettings(BatchAction.RemovePassword, password = "shared-1234"))
        assertEquals(listOf(BatchStatus.Done, BatchStatus.Failed, BatchStatus.Skipped, BatchStatus.Done), items.map { it.status })
        assertEquals("That password is not right.", items[1].note); assertEquals("It has no password.", items[2].note)
        assertEquals(Protection.None, tools.protection(items[0].output!!)); assertEquals(Protection.NeedsPassword, tools.protection(p1))
    }

    @Test fun pagesBecomePicturesInAFolderPerFile() {
        val f = copy(report, "my report.pdf")
        val it = run(listOf(f), BatchSettings(BatchAction.ToPictures, detail = PictureDetail.Small))[0]
        assertEquals(BatchStatus.Done, it.status); assertEquals(File(f.parentFile, "my report (pictures)"), it.output)
        assertEquals(11, it.output!!.list()!!.size); assertTrue(it.note.startsWith("11 pictures"))
        val again = run(listOf(f), BatchSettings(BatchAction.ToPictures, detail = PictureDetail.Small))[0]
        assertEquals("my report (pictures) 2", again.output!!.name, "never reuses a folder")
    }

    @Test fun oneFolderOutputKeepsSameNamedFilesApart() {
        val out = dir(); val a = copy(scan, "scan.pdf"); val b = copy(scan, "scan.pdf")
        val items = run(listOf(a, b), BatchSettings(BatchAction.Compress, folder = out, compress = CompressPreset.Strong))
        assertEquals(listOf("scan (compressed) 2.pdf", "scan (compressed).pdf").sorted(), out.list()!!.sorted())
        assertTrue(items.all { it.output!!.parentFile == out }); assertTrue(a.parentFile.list()!!.toList() == listOf("scan.pdf"), "nothing beside the original")
    }

    @Test fun stoppingKeepsFinishedFilesAndMarksTheRestNotStarted() {
        val files = (1..3).map { copy(scan, "s$it.pdf") }
        val items = run(files, BatchSettings(BatchAction.Compress, compress = CompressPreset.Strong), stopAfter = 1)
        assertEquals(listOf(BatchStatus.Done, BatchStatus.Stopped, BatchStatus.Stopped), items.map { it.status })
        assertEquals("Not started.", items[1].note); assertTrue(items[0].output!!.isFile); assertFalse(File(files[1].parentFile, "s2 (compressed).pdf").exists())
    }

    @Test fun theListFiltersDuplicatesAndOtherFiles() {
        val a = copy(report, "a.pdf"); val txt = File(a.parentFile, "n.txt").also { it.writeText("x") }
        val s = AppState(); s.openBatch()
        s.addBatchFiles(listOf(a, txt, a)); assertEquals(1, s.batchItems.size); assertEquals("Some files were left out", s.message?.title)
        s.addBatchFiles(listOf(copy(report, "b.pdf"))); assertEquals(2, s.batchItems.size); assertNull(s.message)
        s.removeBatchItem(s.batchItems[0]); assertEquals(listOf("b.pdf"), s.batchItems.map { it.file.name })
        s.clearBatch(); assertTrue(s.batchItems.isEmpty())
    }

    @Test fun startingNeedsWhatTheActionNeedsAndSaysSo() {
        val s = AppState(); s.openBatch()
        assertEquals("Add at least one PDF first.", s.batchProblem())
        s.addBatchFiles(listOf(copy(report, "a.pdf")))
        assertNull(s.batchProblem())
        s.chooseBatchAction(BatchAction.AddPassword); assertEquals("Type the password first.", s.batchProblem())
        s.batchPassword = "abc-12345"; assertEquals("The two passwords are not the same.", s.batchProblem()); s.batchPasswordRepeat = "abc-12345"; assertNull(s.batchProblem())
        s.chooseBatchAction(BatchAction.RemovePassword); assertNull(s.batchProblem(), "removing needs no repeat")
        s.chooseBatchAction(BatchAction.ScanToText); s.toggleOcrLanguage("eng"); assertEquals("Tick at least one language.", s.batchProblem())
    }

    @Test fun aRunThroughTheScreenStateEndsWithTheResultsAndRetryRunsOnlyTheFailed() {
        val d = dir(); val ok = copy(scan, "ok.pdf", d); val bad = File(d, "bad.pdf").also { it.writeText("junk") }
        val s = AppState(); s.openBatch(); s.addBatchFiles(listOf(ok, bad)); s.chooseBatchAction(BatchAction.Compress); s.batchCompress = CompressPreset.Strong
        s.startBatch(wait = true)
        assertFalse(s.batchRunning); assertEquals(listOf(BatchStatus.Done, BatchStatus.Failed), s.batchItems.map { it.status })
        assertEquals(d, s.batchFirstOutput())
        // fix the bad file, then retry: only it runs again
        scan.copyTo(bad, overwrite = true)
        val doneOutput = s.batchItems[0].output
        s.retryBatchFailed(wait = true); assertEquals(listOf(BatchStatus.Done, BatchStatus.Done), s.batchItems.map { it.status }); assertEquals(doneOutput, s.batchItems[0].output, "the finished file was not run again")
        s.resetBatch(); assertTrue(s.batchItems.all { it.status == BatchStatus.Waiting && it.output == null })
    }

    @Test fun passwordIsForgottenWhenThePageCloses() {
        val s = AppState(); s.openBatch(); s.batchPassword = "secret-one"; s.batchPasswordRepeat = "secret-one"; s.closeBatch()
        assertFalse(s.batchOpen); assertEquals("", s.batchPassword); assertEquals("", s.batchPasswordRepeat)
    }

    @Test fun otherPagesCloseThisOneAndUnsavedChangesAreFlagged() {
        val f = copy(report, "open.pdf"); val s = AppState(); s.open(f, wait = true); s.rotate(); while (s.busy != null) Thread.sleep(5)
        s.openBatch(); s.addBatchFiles(listOf(f)); assertEquals(listOf("open.pdf"), s.batchUnsaved)
        s.openProtect(); assertFalse(s.batchOpen); s.openBatch(); s.openConvert(); assertFalse(s.batchOpen); s.openBatch(); s.openCompress(); assertFalse(s.batchOpen)
        s.tabs.toList().forEach { it.close() }
    }
}
