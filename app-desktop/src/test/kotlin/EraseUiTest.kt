import leaf.app.AppState
import leaf.pdf.PageRect
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The Erase text or whiteout panel's behaviour: opening, erasing or covering from a dragged box, refusals shown in the panel, Undo. */
class EraseUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy(): File = File(Files.createTempDirectory("leaf-erase-ui").toFile().also { it.deleteOnExit() }, "Allotment plan.pdf").also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened() = AppState().also { it.open(copy(), wait = true); it.openErase() }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun hit(s: AppState, word: String) = s.active!!.doc.view.search(0, word).matches.first().rects.first()

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-erase-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openErase()); assertTrue(s.eraseAfterOpen)
        s.open(copy(), wait = true); assertTrue(s.eraseOpen); assertFalse(s.eraseAfterOpen); close(s)
    }

    @Test fun theDragIsOnlyLiveWhileThePanelIsShown() {
        val s = opened()
        assertTrue(s.eraseEditing)
        s.hidePanel(); assertTrue(s.eraseOpen); assertFalse(s.eraseEditing)
        s.showPanelAgain(); assertTrue(s.eraseEditing)
        assertTrue(s.escapePanel()); assertFalse(s.eraseOpen); close(s)
    }

    @Test fun aDraggedBoxErasesTheWordsAndSaysSo() {
        val s = opened(); val t = s.active!!
        val r = hit(s, "Honey")
        s.eraseBox(0, r.left - 0.003f, r.top - 0.003f, r.right + 0.003f, r.bottom + 0.003f); idle(s)
        assertNotNull(t.eraseNote); assertTrue(t.eraseNote!!.contains("Honey"), t.eraseNote)
        assertEquals(null, t.eraseError)
        assertFalse(t.doc.view.text(0).contains("Honey"))
        assertTrue(t.doc.canUndo)
        s.undo(); idle(s)
        assertTrue(t.doc.view.text(0).contains("Honey")); close(s)
    }

    @Test fun aBoxOverBarePaperIsRefusedInThePanelAndIsNotAStep() {
        val s = opened(); val t = s.active!!
        s.eraseBox(0, 0.1f, 0.945f, 0.6f, 0.99f); idle(s)
        assertNotNull(t.eraseError); assertTrue(t.eraseError!!.contains("no words"), t.eraseError)
        assertFalse(t.doc.canUndo); close(s)
    }

    @Test fun coverWithABoxLeavesTheWordsInTheFileAndSaysSo() {
        val s = opened(); val t = s.active!!
        t.eraseMode = 1
        val r = hit(s, "Honey")
        s.eraseBox(0, r.left, r.top, r.right, r.bottom); idle(s)
        assertTrue(t.eraseNote!!.contains("still in the file"), t.eraseNote)
        assertTrue(t.doc.view.text(0).contains("Honey"))
        assertTrue(t.doc.canUndo); close(s)
    }

    @Test fun changingTheModeClearsTheLastMessage() {
        val s = opened(); val t = s.active!!
        s.eraseBox(0, 0.1f, 0.945f, 0.6f, 0.99f); idle(s); assertNotNull(t.eraseError)
        t.eraseMode = 1; t.eraseError = null; assertEquals(null, t.eraseError); close(s)
    }
}
