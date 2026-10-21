import leaf.app.AppState
import leaf.app.ocrEstimate
import leaf.pdf.OcrQuality
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Scan to text screen's behaviour: choosing the file, languages, running, stopping, and what it never touches. */
class OcrUiTest {
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy(from: File = scan, name: String = "Allotment scan.pdf"): File = Files.createTempDirectory("leaf-ocr-ui").toFile().also { it.deleteOnExit() }.let { File(it, name).also { f -> from.copyTo(f) } }
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(f: File = copy()) = AppState().also { it.openOcr(); it.setOcrSource(f, wait = true) }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-ocr-ui-data").toFile() }

    @Test fun startsWithTheShownTabAndListsTheLanguages() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.openOcr(); idle(s)
        assertEquals(f, s.ocrSource?.file); assertEquals(6, s.ocrSource?.survey?.pages); assertEquals(0, s.ocrSource?.survey?.pagesWithText)
        assertEquals(setOf("eng"), s.ocrChosen); assertTrue(s.ocrLanguages.any { it.code == "swa" && it.bundled })
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun badFilesGetPlainMessages() {
        val s = AppState(); s.openOcr(); assertNull(s.ocrSource); assertNull(s.ocrTarget())
        s.setOcrSource(File("nope.txt")); assertEquals("That is not a PDF", s.message?.title)
        val junk = File.createTempFile("junk", ".pdf").also { it.writeText("x"); it.deleteOnExit() }
        s.setOcrSource(junk, wait = true); assertTrue(s.message!!.body.contains("damaged")); assertNull(s.ocrSource)
    }

    @Test fun languagesAreTickedAndUntickedAndTheCopyIsNamedNextToTheOriginal() {
        val f = copy(); val s = ready(f)
        s.toggleOcrLanguage("swa"); assertEquals(setOf("eng", "swa"), s.ocrChosen); s.toggleOcrLanguage("eng"); assertEquals(setOf("swa"), s.ocrChosen)
        val first = s.ocrTarget()!!; assertEquals(File(f.parentFile, "Allotment scan (searchable).pdf"), first)
        first.writeText("taken"); assertEquals("Allotment scan (searchable) 2.pdf", s.ocrTarget()!!.name)
    }

    @Test fun scanningMakesASearchableCopyAndLeavesTheOriginalAlone() {
        val f = copy(); val before = f.readBytes(); val s = ready(f)
        s.ocrQuality = OcrQuality.Fast; val target = s.ocrTarget()!!
        s.ocr(wait = true)
        val d = s.ocrDone; assertNotNull(d); assertTrue(d.result.written && target.isFile); assertTrue(d.result.words > 100)
        assertNull(s.ocrProgress, "progress is cleared when it ends")
        assertTrue(before.contentEquals(f.readBytes()), "the original is byte for byte the same")
        assertTrue(leaf.pdf.jvm.Pdf.open(target).use { doc -> (0 until 6).any { doc.view.search(it, "Greenway").matches.isNotEmpty() } }, "the new file can be searched")
    }

    @Test fun aFileThatAlreadyHasTextIsLeftAloneAndSaysSo() {
        val f = copy(report, "Report.pdf"); val s = ready(f)
        s.ocr(wait = true)
        val d = s.ocrDone; assertNotNull(d); assertFalse(d.result.written); assertTrue(d.allSkipped)
        assertFalse(s.ocrTarget()!!.name.contains("2"), "no file was made, so the name is still free")
    }

    @Test fun stoppingSavesNothingAndSaysWhy() {
        val f = copy(); val s = ready(f); s.ocrQuality = OcrQuality.Careful
        val target = s.ocrTarget()!!
        s.stopOcr(); // the stop flag is cleared when a scan starts, so stop from another thread just after it starts
        val stopper = Thread { val end = System.nanoTime() + 20_000_000_000L; while (s.ocrProgress == null && System.nanoTime() < end) Thread.sleep(2); s.stopOcr() }.also { it.start() }
        s.ocr(wait = true); stopper.join()
        assertFalse(target.exists()); assertNull(s.ocrProgress)
        assertTrue(s.ocrDone == null || !s.ocrDone!!.result.written)
        assertTrue(s.message?.title == "Stopped" || s.ocrDone != null, "either stopped, or it finished first")
    }

    @Test fun unsavedChangesAreFlaggedAndOtherPagesCloseThisOne() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.rotate(); idle(s); s.openOcr(); idle(s)
        assertTrue(s.ocrUnsaved); s.tabs.toList().forEach { it.close() }
        val t = AppState(); t.openOcr(); t.openCompress(); assertFalse(t.ocrOpen); t.openOcr(); assertFalse(t.compressOpen); t.openSplit(); assertFalse(t.ocrOpen)
    }

    @Test fun theEstimateIsPlainAndGrowsWithPages() {
        assertEquals("less than half a minute", ocrEstimate(3, OcrQuality.Fast, workers = 2))
        assertEquals("about a minute", ocrEstimate(30, OcrQuality.Standard, workers = 2))
        assertTrue(ocrEstimate(500, OcrQuality.Careful, workers = 1).contains("minutes") || ocrEstimate(500, OcrQuality.Careful, workers = 1).contains("hours"))
    }
}
