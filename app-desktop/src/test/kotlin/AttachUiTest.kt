import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttachUiTest {
    private val dir = Files.createTempDirectory("leaf-attui").toFile().also { it.deleteOnExit() }
    private fun copy(n: String) = File("../testdata/$n").copyTo(File(dir, n), overwrite = true)
    private fun ready(s: AppState) { val end = System.nanoTime() + 20_000_000_000L; while (s.active!!.attachList == null && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } } }

    @Test fun withNoFileItAsksForOneAndOpensAfterwards() {
        val s = AppState(); assertFalse(s.openAttach()); assertTrue(s.attachAfterOpen)
        s.open(copy("leaf-test-1-report.pdf"), wait = true); assertTrue(s.attachOpen); assertFalse(s.attachAfterOpen)
    }
    @Test fun attachSaveOutAndTakeOutRoundTrip() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openAttach(); ready(s)
        val t = s.active!!; assertTrue(t.attachList!!.isEmpty())
        val src = File(dir, "notes.txt").also { it.writeText("hello inside") }
        s.attachFile(src); Thread.sleep(500); javax.swing.SwingUtilities.invokeAndWait { }
        val end = System.nanoTime() + 20_000_000_000L; while (t.attachList!!.isEmpty() && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } }
        assertEquals(listOf("notes.txt"), t.attachList!!.map { it.name }); assertTrue(t.doc.dirty)
        val out = File(dir, "out.txt"); s.saveAttachment(t.attachList!![0], out, wait = true); assertEquals("hello inside", out.readText())
        s.removeAttachment(t.attachList!![0]); val e2 = System.nanoTime() + 20_000_000_000L; while (t.attachList!!.isNotEmpty() && System.nanoTime() < e2) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } }
        assertTrue(t.attachList!!.isEmpty())
    }
    @Test fun aFileThatLimitsCopyingCannotHaveItsAttachmentsSavedOut() {
        val s = AppState(); s.open(copy("leaf-test-5-limited.pdf"), wait = true); val t = s.active ?: return; s.openAttach(); ready(s)
        val a = leaf.pdf.AttachmentInfo("k", "k", 1, ""); s.saveAttachment(a, File(dir, "x.bin"), wait = true)
        assertTrue(t.attachError!!.contains("turned off copying"), t.attachError)
    }
    @Test fun escClosesThePanel() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openAttach(); assertTrue(s.escapePanel()); assertFalse(s.attachOpen); assertNull(s.active!!.attachList)
    }
}
