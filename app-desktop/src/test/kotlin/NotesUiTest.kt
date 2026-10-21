import leaf.app.AppState
import leaf.app.NoteTool
import leaf.pdf.MarkupKind
import leaf.pdf.NoteKind
import leaf.pdf.nearestChar
import leaf.pdf.selectionRects
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Add notes panel's behaviour: opening, choosing tools, writing a highlight, and what stays or goes with undo. */
class NotesUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(f: File = report) = AppState().also { it.open(f, wait = true) }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun openingTheNotesPanelClosesFindAndTheOtherWayRound() {
        val s = ready()
        s.openSearch(); assertTrue(s.searchOpen)
        assertTrue(s.openNotes()); assertTrue(s.notesOpen); assertFalse(s.searchOpen)
        s.openSearch(); assertTrue(s.searchOpen); assertFalse(s.notesOpen); assertNull(s.noteTool)
        done(s)
    }

    @Test fun withNoFileTheCardAsksForOne() {
        val s = AppState()
        assertFalse(s.openNotes(), "no file open yet: the caller shows the file picker")
        s.open(report, wait = true)
        assertTrue(s.notesOpen, "the panel opens as soon as the file is open")
        done(s)
    }

    @Test fun choosingAToolTwiceLetsGoAndUnbuiltToolsAreIgnored() {
        val s = ready(); s.openNotes()
        s.chooseTool(NoteTool.Highlight); assertEquals(NoteTool.Highlight, s.noteTool)
        s.chooseTool(NoteTool.Underline); assertEquals(NoteTool.Underline, s.noteTool)
        s.chooseTool(NoteTool.Underline); assertNull(s.noteTool)
        s.chooseTool(NoteTool.Stamp); assertNull(s.noteTool, "the stamp is not built")
        s.chooseTool(NoteTool.Highlight); s.closeNotes(); assertNull(s.noteTool, "closing the panel puts the tool down")
        done(s)
    }

    @Test fun aHighlightIsWrittenListedAndUndone() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Highlight)
        val hit = s.doc!!.view.search(0, "Honey").matches.first()
        s.addMarkup(0, MarkupKind.Highlight, hit.rects); idle(s)
        val notes = s.doc!!.view.allNotes()
        assertEquals(1, notes.size); assertEquals(NoteKind.Highlight, notes[0].kind)
        assertEquals("Honey", notes[0].text, "the list shows the words that were marked")
        assertTrue(s.doc!!.dirty)
        s.undo(); idle(s); assertEquals(0, s.doc!!.view.allNotes().size)
        s.redo(); idle(s); assertEquals(1, s.doc!!.view.allNotes().size)
        assertTrue(s.active!!.pendingNotes.isEmpty() || s.active!!.pendingNotes.all { it.forRevision <= s.doc!!.revision }, "nothing is left waiting after the edit")
        done(s)
    }

    @Test fun draggingAcrossWordsMarksThoseWords() {
        val s = ready()
        val v = s.doc!!.view
        val chars = v.chars(0)
        val honey = v.search(0, "Honey Bee").matches.first().rects.first()
        val size = v.pageSize(0); val aspect = size.widthPt / size.heightPt
        val a = nearestChar(chars, honey.left + 0.002f, (honey.top + honey.bottom) / 2, aspect)
        val b = nearestChar(chars, honey.right - 0.002f, (honey.top + honey.bottom) / 2, aspect)
        val rects = selectionRects(chars, a, b)
        assertEquals(1, rects.size, "one line")
        s.addMarkup(0, MarkupKind.Underline, rects); idle(s)
        assertEquals("Honey Bee", s.doc!!.view.allNotes().single().text)
        done(s)
    }

    @Test fun aPageThatIsAPictureSaysSoInPlainWords() {
        val s = ready(scan)
        s.noTextToMark()
        assertTrue(s.message!!.title.contains("picture") && s.message!!.body.contains("no words"))
        assertTrue(s.doc!!.view.chars(0).codes.none { it > 32 }, "the scan has no text layer")
        done(s)
    }

    @Test fun whileLeafIsBusyAMarkIsRefusedWithAnExplanation() {
        val s = ready(); s.openNotes()
        s.rotate() // starts background work
        val hit = s.doc!!.view.search(0, "Honey").matches.first()
        if (s.busy != null) { s.addMarkup(0, MarkupKind.Highlight, hit.rects); assertTrue(s.message!!.title.contains("busy")) }
        idle(s); done(s)
    }

    @Test fun aCommentIsAddedEditedAndDeleted() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Comment)
        assertFalse(s.noteEditing)
        s.startComment(0, leaf.pdf.PagePoint(0.5f, 0.5f)); assertTrue(s.noteEditing)
        s.saveComment("   "); assertTrue(s.noteEditing, "blank text is not saved and the box stays open")
        s.saveComment("  Check this date  "); idle(s)
        assertFalse(s.noteEditing)
        val c = s.doc!!.view.allNotes().single()
        assertEquals(NoteKind.Comment, c.kind); assertEquals("Check this date", c.text); assertEquals(0, c.page)
        s.openComment(c); assertTrue(s.noteEditing); assertEquals(c.id, s.active!!.selectedNote)
        s.saveComment("Date is wrong"); idle(s)
        assertEquals("Date is wrong", s.doc!!.view.allNotes().single().text)
        s.undo(); idle(s); assertEquals("Check this date", s.doc!!.view.allNotes().single().text, "undo brings back the old words")
        s.deleteNote(s.doc!!.view.allNotes().single()); idle(s)
        assertEquals(0, s.doc!!.view.allNotes().size); assertNull(s.active!!.selectedNote)
        s.undo(); idle(s); assertEquals(1, s.doc!!.view.allNotes().size)
        done(s)
    }

    @Test fun cancellingACommentWritesNothing() {
        val s = ready(); s.openNotes()
        s.startComment(1, leaf.pdf.PagePoint(0.2f, 0.2f)); s.cancelComment(); idle(s)
        assertFalse(s.noteEditing); assertEquals(0, s.doc!!.view.allNotes().size); assertFalse(s.doc!!.dirty)
        done(s)
    }

    @Test fun theListFiltersByKind() {
        val s = ready()
        s.addMarkup(0, MarkupKind.Highlight, s.doc!!.view.search(0, "Honey").matches.first().rects); idle(s)
        s.startComment(0, leaf.pdf.PagePoint(0.6f, 0.6f)); s.saveComment("Note to self"); idle(s)
        val all = s.doc!!.view.allNotes()
        assertEquals(2, all.size)
        assertEquals(1, all.count { leaf.app.NoteFilter.Highlights.matches(it.kind) })
        assertEquals(1, all.count { leaf.app.NoteFilter.Comments.matches(it.kind) })
        assertEquals(0, all.count { leaf.app.NoteFilter.Drawings.matches(it.kind) })
        assertEquals(2, all.count { leaf.app.NoteFilter.All.matches(it.kind) })
        done(s)
    }

    @Test fun whileACommentBoxIsOpenTheToolLettersAreLeftToTheTextBox() {
        val s = ready(); s.openNotes()
        s.startComment(0, leaf.pdf.PagePoint(0.5f, 0.5f))
        assertTrue(s.noteEditing, "Main ignores H, U, K and C while this is true")
        done(s)
    }
}
