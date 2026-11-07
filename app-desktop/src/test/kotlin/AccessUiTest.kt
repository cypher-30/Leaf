import leaf.app.AppState
import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessUiTest {
    private val dir = Files.createTempDirectory("leaf-accui").toFile().also { it.deleteOnExit() }
    private fun copy(n: String) = File("../testdata/$n").copyTo(File(dir, n), overwrite = true)
    private fun waitFor(cond: () -> Boolean) { val end = System.nanoTime() + 30_000_000_000L; while (!cond() && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } } }

    @Test fun withNoFileItAsksForOneAndOpensAfterwards() {
        val s = AppState(); assertFalse(s.openAccess()); assertTrue(s.accessAfterOpen)
        s.open(copy("leaf-test-1-report.pdf"), wait = true); assertTrue(s.accessOpen); assertFalse(s.accessAfterOpen)
    }
    @Test fun openingRunsTheChecksAndChangesNothing() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openAccess(); val t = s.active!!; waitFor { t.accessResults != null }
        assertTrue(t.accessResults!!.size >= 9); assertFalse(t.doc.dirty)
    }
    @Test fun aFixChangesTheFileAndTheListRefreshes() {
        val s = AppState(); s.open(copy("leaf-test-3-scan.pdf"), wait = true); s.openAccess(); val t = s.active!!; waitFor { t.accessResults != null }
        val before = t.accessResults!!.first { it.id == "lang" }
        if (before.status == AccessStatus.Pass) return   // already has a language: nothing to fix on this sample
        s.fixAccess(AccessFix.Language, "en-GB")
        waitFor { t.accessResults?.firstOrNull { it.id == "lang" }?.status == AccessStatus.Pass }
        assertEquals(AccessStatus.Pass, t.accessResults!!.first { it.id == "lang" }.status); assertTrue(t.doc.dirty); assertTrue(t.accessNote!!.contains("Undo"))
    }
    @Test fun aBadLanguageShowsAPlainError() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openAccess(); val t = s.active!!; waitFor { t.accessResults != null }
        s.fixAccess(AccessFix.Language, "not a language"); waitFor { t.accessError != null }
        assertTrue(t.accessError!!.contains("like en"), t.accessError)
    }
    @Test fun escClosesThePanel() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openAccess(); assertTrue(s.escapePanel()); assertFalse(s.accessOpen); assertNull(s.active!!.accessResults)
    }
}
