import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompareUiTest {
    private val dir = Files.createTempDirectory("leaf-cmpui").toFile().also { it.deleteOnExit() }
    private fun copy(n: String) = File("../testdata/$n").copyTo(File(dir, n), overwrite = true)

    @Test fun withNoFileItAsksForOneAndOpensAfterwards() {
        val s = AppState(); assertFalse(s.openCompare()); assertTrue(s.compareAfterOpen)
        s.open(copy("leaf-test-1-report.pdf"), wait = true); assertTrue(s.compareOpen); assertFalse(s.compareAfterOpen)
    }
    @Test fun differentFilesGiveAResultAndChangeNothing() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openCompare()
        s.chooseCompareFile(copy("leaf-test-2-form.pdf")); s.runCompare(wait = true)
        val t = s.active!!; assertNotNull(t.compareResult); assertTrue(t.compareResult!!.different.isNotEmpty()); assertFalse(t.doc.dirty); assertNull(t.compareError)
    }
    @Test fun sameFileMatches() {
        val s = AppState(); val f = copy("leaf-test-1-report.pdf"); s.open(f, wait = true); s.openCompare()
        s.chooseCompareFile(File(dir, "same.pdf").also { f.copyTo(it, overwrite = true) }); s.runCompare(wait = true)
        assertTrue(s.active!!.compareResult!!.different.isEmpty())
    }
    @Test fun aBadOtherFileShowsAPlainError() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openCompare()
        s.chooseCompareFile(File(dir, "bad.pdf").also { it.writeText("nope") }); s.runCompare(wait = true)
        assertNull(s.active!!.compareResult); assertTrue(s.active!!.compareError!!.contains("bad.pdf"), s.active!!.compareError)
    }
    @Test fun choosingAgainClearsTheOldResultAndEscCloses() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openCompare()
        s.chooseCompareFile(copy("leaf-test-2-form.pdf")); s.runCompare(wait = true); assertNotNull(s.active!!.compareResult)
        s.chooseCompareFile(copy("leaf-test-3-scan.pdf")); assertNull(s.active!!.compareResult)
        assertTrue(s.escapePanel()); assertFalse(s.compareOpen)
    }
}
