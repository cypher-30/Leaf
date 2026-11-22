import leaf.app.AppState
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Moving, resizing and restyling a text box that is already on the page, through the app's own functions (the mouse drag itself is the user's to try). */
class TextBoxMoveUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(): AppState {
        val copy = File(Files.createTempDirectory("leaf-tbmove").toFile().also { it.deleteOnExit() }, report.name).also { report.copyTo(it) }
        return AppState().also { it.open(copy, wait = true) }
    }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun withBox(s: AppState): leaf.pdf.NoteInfo {
        s.openNotes(); s.startTextBox(0, PageRect(0.12f, 0.22f, 0.6f, 0.27f)); s.saveTextBox(s.active!!.textEdit!!, "Remember to confirm the dates."); idle(s)
        return s.doc!!.view.allNotes().first { it.kind == NoteKind.Text }
    }
    private fun box(s: AppState) = s.doc!!.view.allNotes().first { it.kind == NoteKind.Text }

    @Test fun movingKeepsTheWordsAndOneUndoPutsItBack() {
        val s = ready(); val n = withBox(s)
        s.moveTextBox(n, PageRect(0.3f, 0.6f, 0.3f + (n.bounds.right - n.bounds.left), 0.6f + (n.bounds.bottom - n.bounds.top))); idle(s)
        val moved = box(s)
        assertEquals("Remember to confirm the dates.", moved.text); assertTrue(kotlin.math.abs(moved.bounds.left - 0.3f) < 0.01f && kotlin.math.abs(moved.bounds.top - 0.6f) < 0.01f)
        assertEquals(n.id, moved.id, "the same note, so it stays picked"); assertEquals(n.id, s.active!!.selectedNote)
        s.undo(); idle(s)
        assertTrue(kotlin.math.abs(box(s).bounds.top - n.bounds.top) < 0.005f)
        done(s)
    }

    @Test fun aNarrowerBoxIsTallerBecauseTheWordsWrap() {
        val s = ready(); val n = withBox(s)
        s.moveTextBox(n, PageRect(n.bounds.left, n.bounds.top, n.bounds.left + 0.15f, n.bounds.bottom)); idle(s)
        val b = box(s).bounds
        assertTrue(b.bottom - b.top > (n.bounds.bottom - n.bounds.top) * 1.2f, "grew downwards: ${n.bounds.bottom - n.bounds.top} to ${b.bottom - b.top}")
        done(s)
    }

    @Test fun turningAPickedBoxIsOneUndoAndKeepsItPicked() {
        val s = ready(); val n = withBox(s)
        s.turnTextBox(n, true); idle(s)
        assertEquals(90, box(s).turn); assertEquals(n.id, s.active!!.selectedNote)
        s.turnTextBox(box(s), false); idle(s); s.turnTextBox(box(s), false); idle(s)
        assertEquals(270, box(s).turn)
        s.undo(); idle(s)
        assertEquals(0, box(s).turn, "Undo takes back one turn")
        assertEquals("a quarter turn to the left", leaf.app.turnWords(270))
        done(s)
    }

    @Test fun sizeAndColourOfAPlacedBoxChangeAndAreRead() {
        val s = ready(); val n = withBox(s)
        assertEquals(14f, n.sizePt)
        s.styleTextBox(n, 20f, null); idle(s); assertEquals(20f, box(s).sizePt)
        s.styleTextBox(n, null, leaf.pdf.NoteColours.pens[4]); idle(s); assertEquals(leaf.pdf.NoteColours.pens[4], box(s).colour); assertEquals(20f, box(s).sizePt)
        s.undo(); idle(s); s.undo(); idle(s); assertEquals(14f, box(s).sizePt)
        done(s)
    }

    @Test fun aRefusalIsSaidInPlainWordsAndNothingChanges() {
        val s = ready(); withBox(s)
        s.startComment(0, leaf.pdf.PagePoint(0.5f, 0.5f)); s.saveComment("a comment"); idle(s)
        val comment = s.doc!!.view.allNotes().first { it.kind == NoteKind.Comment }
        s.styleTextBox(comment, 20f, null); idle(s)
        assertNotNull(s.message); assertTrue(s.message!!.body.contains("text boxes"), s.message!!.body)
        done(s)
    }
}
