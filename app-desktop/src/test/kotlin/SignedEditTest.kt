import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** F034: Leaf asks before the first change to a signed file, once per tab; the signed file is never saved over. */
class SignedEditTest {
    private val signed = File("../testdata/leaf-test-6-signed.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun until(cond: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000L; while (!cond() && System.nanoTime() < end) { javax.swing.SwingUtilities.invokeAndWait { }; Thread.sleep(20) } }

    @Test fun theFirstChangeAsksAndCancelChangesNothing() {
        val s = AppState(); s.open(signed, wait = true)
        until { s.active?.signedFile == true }
        s.rotate(); idle(s)
        val ask = assertNotNull(s.askSignedEdit, "asks first"); assertEquals("leaf-test-6-signed.pdf", ask.name)
        assertEquals(0, s.doc!!.revision)
        s.answerSignedEdit(false); assertNull(s.askSignedEdit); assertEquals(0, s.doc!!.revision)
        s.rotate(); idle(s); assertNotNull(s.askSignedEdit, "asks again after Cancel")
        s.answerSignedEdit(true); idle(s); assertEquals(1, s.doc!!.revision)
        s.rotate(); idle(s); assertNull(s.askSignedEdit, "only once per tab"); assertEquals(2, s.doc!!.revision)
        s.save(); assertEquals("This file is signed", s.message?.title, "Save is still refused")
        s.tabs.toList().forEach { it.close() }
    }
}
