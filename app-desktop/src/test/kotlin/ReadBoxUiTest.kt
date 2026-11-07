import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadBoxUiTest {
    private val dir = Files.createTempDirectory("leaf-readbox").toFile().also { it.deleteOnExit() }
    private fun opened(name: String) = AppState().also { it.open(File("../testdata/$name").copyTo(File(dir, name), overwrite = true), wait = true); it.openReadBox() }
    private fun limitKnown(s: AppState) { val end = System.nanoTime() + 20_000_000_000L; while (s.active!!.boxLimited == null && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } } }

    @Test fun withNoFileItAsksForOneAndOpensAfterwards() {
        val s = AppState(); assertFalse(s.openReadBox()); assertTrue(s.readBoxAfterOpen)
        s.open(File("../testdata/leaf-test-1-report.pdf"), wait = true); assertTrue(s.readBoxOpen); assertFalse(s.readBoxAfterOpen)
    }

    @Test fun aBoxOverTheTitleGivesThePagesOwnWordsAndChangesNothing() {
        val s = opened("leaf-test-1-report.pdf"); val t = s.active!!; limitKnown(s)
        s.readBox(0, 0.1f, 0.3f, 0.9f, 0.45f, wait = true)
        assertTrue(t.boxWords!!.contains("Honey Bee"), t.boxWords); assertEquals("the page's own words", t.boxSource); assertFalse(t.doc.dirty); assertNull(t.boxError)
    }

    @Test fun anEmptyPartOfThePageSaysNothingWasFound() {
        val s = opened("leaf-test-1-report.pdf"); val t = s.active!!; limitKnown(s)
        s.readBox(0, 0.1f, 0.62f, 0.9f, 0.7f, wait = true)
        assertNull(t.boxWords); assertTrue(t.boxNote!!.contains("no words"), t.boxNote)
    }

    @Test fun aScanIsReadAsAPictureWithOcr() {
        val s = opened("leaf-test-3-scan.pdf"); val t = s.active!!; limitKnown(s)
        s.readBox(0, 0.05f, 0.03f, 0.95f, 0.2f, wait = true)
        assertTrue(t.boxWords!!.contains("Allotment"), t.boxWords); assertTrue(t.boxSource!!.contains("OCR"))
    }

    @Test fun aFileThatLimitsCopyingIsRefusedWithTheReason() {
        val s = opened("leaf-test-5-limited.pdf")
        // opened without the owner password: the file's limit is known once the check finishes (or the file asked for the open password)
        val t = s.active ?: return; limitKnown(s)
        s.readBox(0, 0.1f, 0.3f, 0.9f, 0.45f, wait = true)
        assertNull(t.boxWords); assertTrue(t.boxError!!.contains("turned off copying"), t.boxError)
    }

    @Test fun escPutsTheWordsAwayThenClosesThePanel() {
        val s = opened("leaf-test-1-report.pdf"); val t = s.active!!; limitKnown(s)
        s.readBox(0, 0.1f, 0.3f, 0.9f, 0.45f, wait = true)
        assertTrue(s.escapePanel()); assertNull(t.boxWords); assertTrue(s.readBoxOpen)
        assertTrue(s.escapePanel()); assertFalse(s.readBoxOpen)
    }
}
