import androidx.compose.ui.input.key.Key
import leaf.app.AppState
import leaf.pdf.Note
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F020: with a picture picked, the arrow keys move it (1 point, 10 with Shift) as one undoable step each; without one they scroll as before. */
class NudgeTest {
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun png(): ByteArray {
        val img = java.awt.image.BufferedImage(60, 30, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        img.createGraphics().apply { color = java.awt.Color.BLUE; fillRect(0, 0, 60, 30); dispose() }
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun arrowsMoveThePickedPicture() {
        val s = AppState(); s.open(File("../testdata/leaf-test-1-report.pdf"), wait = true)
        val d = s.doc!!
        d.addNotes(listOf(Note.Picture(0, PageRect(0.4f, 0.4f, 0.5f, 0.45f), png(), "Picture")))
        s.active!!.refresh()
        val n = d.view.allNotes().last { it.kind == NoteKind.Picture }
        s.selectPicture(n.id)
        val w = d.view.pageSize(0).widthPt
        assertTrue(s.readingKey(Key.DirectionRight, true)); idle(s)
        val moved = d.view.allNotes().last { it.kind == NoteKind.Picture }
        assertEquals(n.bounds.left + 10f / w, moved.bounds.left, 0.002f)
        assertEquals(n.bounds.top, moved.bounds.top, 0.002f)
        s.selectPicture(moved.id)
        assertTrue(s.readingKey(Key.DirectionUp, false)); idle(s)
        assertTrue(d.view.allNotes().last { it.kind == NoteKind.Picture }.bounds.top < moved.bounds.top)
        s.selectPicture(null)
        assertTrue(!s.nudgePicked(1f, 0f), "nothing picked: the arrows scroll")
        s.tabs.toList().forEach { it.close() }
    }
}
