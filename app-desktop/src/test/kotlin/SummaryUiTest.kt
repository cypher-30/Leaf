import leaf.app.AppState
import leaf.pdf.Note
import leaf.pdf.PagePoint
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SummaryUiTest {
    private val dir = Files.createTempDirectory("leaf-sumui").toFile().also { it.deleteOnExit() }
    private fun copy(n: String) = File("../testdata/$n").copyTo(File(dir, n), overwrite = true)
    private fun ready(s: AppState) { val end = System.nanoTime() + 20_000_000_000L; while (s.active!!.summaryText == null && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } } }

    @Test fun withNoFileItAsksForOneAndOpensAfterwards() {
        val s = AppState(); assertFalse(s.openSummary()); assertTrue(s.summaryAfterOpen)
        s.open(copy("leaf-test-1-report.pdf"), wait = true); assertTrue(s.summaryOpen); assertFalse(s.summaryAfterOpen)
    }
    @Test fun aFileWithNoNotesSaysSo() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openSummary(); ready(s)
        assertTrue(s.active!!.summaryText!!.contains("no notes")); assertEquals(0, s.active!!.summaryCount)
    }
    @Test fun notesAppearAndCanBeSavedAsATextFile() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true)
        val t = s.active!!; t.doc.addNotes(listOf(Note.Comment(0, 0xFFFF00, PagePoint(0.3f, 0.3f), "Fix this date")))
        s.openSummary(); ready(s)
        assertEquals(1, t.summaryCount); assertTrue(t.summaryText!!.contains("- Comment: Fix this date"))
        val out = File(dir, "n.txt"); s.saveSummary(out); assertTrue(out.readText().contains("Fix this date")); assertTrue(t.summaryNote!!.contains("n.txt"))
    }
    @Test fun anUnwritableTargetGivesAPlainError() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openSummary(); ready(s)
        s.saveSummary(File(dir, "no-such-folder/x.txt")); assertTrue(s.active!!.summaryError!!.contains("could not write"), s.active!!.summaryError)
    }
    @Test fun escClosesThePanel() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openSummary(); assertTrue(s.escapePanel()); assertFalse(s.summaryOpen); assertNull(s.active!!.summaryText)
    }
}
