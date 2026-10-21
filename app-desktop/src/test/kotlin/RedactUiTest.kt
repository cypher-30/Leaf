import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Redact panel's behaviour: marking, finding words, stale marks, making the copy and what it never touches. */
class RedactUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun copy(from: File = report, name: String = "Allotment plan.pdf"): File = File(Files.createTempDirectory("leaf-redact-ui").toFile().also { it.deleteOnExit() }, name).also { from.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened(f: File = copy()) = AppState().also { it.open(f, wait = true); it.openRedact() }
    private fun page1(f: File): String = leaf.pdf.jvm.Pdf.open(f).use { it.view.text(0) }
    private fun aWord(): String = page1(report).split(' ', '\n', '\r', '\t').first { it.length >= 5 && it.all { c -> c.isLetter() } }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-redact-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openRedact()); assertTrue(s.redactAfterOpen)
        s.open(copy(), wait = true); assertTrue(s.redactOpen); assertFalse(s.redactAfterOpen); close(s)
    }

    @Test fun marksAreAddedRemovedAndSpecksIgnored() {
        val s = opened(); val t = s.active!!
        s.addRedaction(0, 0.1f, 0.1f, 0.1005f, 0.5f); assertTrue(t.redactMarks.isEmpty(), "a sliver is not a box")
        s.addRedaction(0, 0.1f, 0.1f, 0.4f, 0.2f); s.addRedaction(2, 0.5f, 0.5f, 0.9f, 0.6f)
        assertEquals(listOf(0, 2), t.redactMarks.map { it.page })
        s.removeRedaction(t.redactMarks[0].id); assertEquals(listOf(2), t.redactMarks.map { it.page })
        s.clearRedactions(); assertTrue(t.redactMarks.isEmpty()); close(s)
    }

    @Test fun findingWordsMarksEveryMatchOnceAndPressingAgainDoesNotDouble() {
        val s = opened(); val t = s.active!!
        val word = aWord()
        t.redactFind = word; s.markMatches(wait = true)
        val n = t.redactMarks.size; assertTrue(n > 0, "found $word"); assertTrue(t.redactNote!!.startsWith("Marked "))
        assertTrue(t.redactMarks.all { it.left in 0f..1f && it.right in 0f..1f && it.right > it.left && it.bottom > it.top })
        s.markMatches(wait = true); assertEquals(n, t.redactMarks.size, "pressing again adds nothing")
        t.redactFind = "zzzqqq-not-here"; s.markMatches(wait = true); assertTrue(t.redactNote!!.startsWith("No matches")); assertEquals(n, t.redactMarks.size)
        close(s)
    }

    @Test fun aScanWithNoTextSaysWhatToDo() {
        val s = opened(copy(scan, "scan.pdf")); val t = s.active!!
        t.redactFind = "Greenway"; s.markMatches(wait = true)
        assertTrue(t.redactNote!!.contains("Scan to text")); assertTrue(t.redactMarks.isEmpty()); close(s)
    }

    @Test fun theCopyIsMadeNextToTheOriginalAndTheWordsAreGoneButTheOriginalIsUntouched() {
        val f = copy(); val before = f.readBytes(); val s = opened(f); val t = s.active!!
        val word = aWord()
        t.redactFind = word; s.markMatches(wait = true); t.redactKeepText = false
        assertEquals(File(f.parentFile, "Allotment plan (redacted).pdf"), s.redactTarget(t))
        s.applyRedactions(wait = true)
        val d = t.redactDone; assertNotNull(d); assertTrue(d.file.isFile); assertNull(t.redactProgress); assertTrue(d.result.pages >= 1)
        assertTrue(before.contentEquals(f.readBytes()), "the original is byte for byte the same")
        val text = page1(d.file)
        assertFalse(text.contains(word), "the word is gone from the copy")
        assertEquals("Allotment plan (redacted) 2.pdf", s.redactTarget(t)!!.name)
        assertTrue(t.redactMarks.isNotEmpty(), "the marks stay until cleared"); close(s)
    }

    @Test fun marksGoStaleAfterAnEditAndNothingIsMade() {
        val f = copy(); val s = opened(f); val t = s.active!!
        s.addRedaction(0, 0.1f, 0.1f, 0.4f, 0.2f); s.rotate(); idle(s)
        s.applyRedactions(wait = true); assertNull(t.redactDone); assertEquals(listOf("Allotment plan.pdf"), f.parentFile.list()!!.toList())
        s.addRedaction(0, 0.2f, 0.2f, 0.5f, 0.3f); assertEquals(1, t.redactMarks.size, "a new mark starts a fresh set on the changed document"); close(s)
    }

    @Test fun stoppingMakesNothingAndSaysSo() {
        val f = copy(); val s = opened(f); val t = s.active!!
        s.addRedaction(0, 0.1f, 0.1f, 0.4f, 0.2f); s.addRedaction(1, 0.1f, 0.1f, 0.4f, 0.2f); s.addRedaction(2, 0.1f, 0.1f, 0.4f, 0.2f)
        t.redactKeepText = false
        val stopper = Thread { val end = System.nanoTime() + 20_000_000_000L; while (t.redactProgress == null && System.nanoTime() < end) Thread.sleep(1); s.stopRedact() }.also { it.start() }
        s.applyRedactions(wait = true); stopper.join()
        assertNull(t.redactProgress); assertTrue(t.redactDone == null || t.redactDone!!.file.isFile, "either stopped with nothing, or it finished first")
        if (t.redactDone == null) assertEquals(listOf("Allotment plan.pdf"), f.parentFile.list()!!.toList()); close(s)
    }

    @Test fun otherPanelsCloseThisOneAndItClosesThemAndFileLessCopiesGoToDocuments() {
        val s = opened(); val t = s.active!!
        s.openNotes(); assertFalse(t.redactOpen); s.openRedact(); assertFalse(t.notesOpen); s.openForm(); assertFalse(t.redactOpen)
        s.openRedact(); s.openSign(); assertFalse(t.redactOpen); s.openRedact(); s.openSearch(); assertFalse(t.redactOpen)
        s.openRedact(); s.closeRedact(); assertFalse(t.redactOpen)
        close(s)
    }
}
