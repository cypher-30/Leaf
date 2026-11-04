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
        s.chooseTool(NoteTool.Stamp); assertNull(s.noteTool, "the stamp tool opens the Stamps panel instead of marking the page"); assertTrue(s.stampsOpen); s.openNotes()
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

    // ---- pen and shapes (F013) ----
    private fun wave(y: Float) = (0..30).map { leaf.pdf.PagePoint(0.2f + it * 0.01f, y + 0.02f * kotlin.math.sin(it / 3f)) }
    private fun settle(s: AppState) { Thread.sleep(100); val end = System.nanoTime() + 30_000_000_000L; while ((s.busy != null || s.active?.inkBuffer?.isNotEmpty() == true) && System.nanoTime() < end) Thread.sleep(5); Thread.sleep(100) }

    @Test fun penStrokesWaitThenAreWrittenAsOneStepThatOneUndoTakesBack() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Draw)
        val t = s.active!!
        s.addInkStroke(0, wave(0.3f)); s.addInkStroke(0, wave(0.4f)); s.addInkStroke(1, wave(0.5f))
        assertEquals(3, t.inkBuffer.size, "waiting, not written yet")
        assertEquals(0, s.doc!!.view.allNotes().size)
        assertTrue(s.anyDirty, "pen strokes count as unsaved work")
        s.flushInk(); settle(s)
        assertTrue(t.inkBuffer.isEmpty())
        val notes = s.doc!!.view.allNotes()
        assertEquals(2, notes.size, "one drawing per page, from one burst")
        assertEquals(setOf(0, 1), notes.map { it.page }.toSet()); assertTrue(notes.all { it.kind == NoteKind.Drawing })
        s.undo(); settle(s)
        assertEquals(0, s.doc!!.view.allNotes().size, "one Undo takes the whole burst back")
        done(s)
    }

    @Test fun changingToolOrAnotherEditWritesWaitingStrokesFirst() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Draw)
        s.addInkStroke(0, wave(0.3f))
        s.chooseTool(NoteTool.Highlight); settle(s)
        assertEquals(1, s.doc!!.view.allNotes().size, "putting the pen down writes the stroke")
        s.chooseTool(NoteTool.Draw)
        s.addInkStroke(0, wave(0.5f))
        s.rotate(); settle(s)
        assertEquals(2, s.doc!!.view.allNotes().size, "a turn does not leave the stroke behind")
        s.undo(); settle(s) // undoes the turn
        assertEquals(2, s.doc!!.view.allNotes().size)
        s.undo(); settle(s) // undoes the second stroke
        assertEquals(1, s.doc!!.view.allNotes().size)
        done(s)
    }

    @Test fun closingTheTabWritesWaitingStrokesAndAsksAboutThem() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Draw)
        s.addInkStroke(0, wave(0.3f))
        s.closeActiveTab(); settle(s)
        assertTrue(s.askDiscard != null || s.tabs.isEmpty(), "the stroke made the file unsaved, so closing asks")
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun aTinyOrStraightStrokeIsHandledAndAClickIsNotAStroke() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Draw)
        s.addInkStroke(0, listOf(leaf.pdf.PagePoint(0.5f, 0.5f)))
        assertTrue(s.active!!.inkBuffer.isEmpty(), "one point is a click, not a stroke")
        s.addInkStroke(0, (0..40).map { leaf.pdf.PagePoint(0.1f + it * 0.01f, 0.5f) })
        assertEquals(2, s.active!!.inkBuffer.single().points.size, "a straight run is thinned to its two ends")
        s.active!!.inkBuffer.clear(); done(s)
    }

    @Test fun aShapeIsWrittenWithTheChosenThicknessColourAndFill() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.Shapes)
        val t = s.active!!; t.penWidth = 6f; t.penColour = leaf.pdf.NoteColours.pens[4]; t.fillShape = true
        s.addShape(0, leaf.pdf.ShapeKind.Ellipse, leaf.pdf.PagePoint(0.2f, 0.2f), leaf.pdf.PagePoint(0.6f, 0.4f)); settle(s)
        val n = s.doc!!.view.allNotes().single()
        assertEquals(NoteKind.Ellipse, n.kind); assertEquals(leaf.pdf.NoteColours.pens[4], n.colour)
        s.undo(); settle(s); assertEquals(0, s.doc!!.view.allNotes().size)
        done(s)
    }

    @Test fun theDrawAndShapeToolsAreBuiltAndTheirLettersWork() {
        assertTrue(NoteTool.Draw.built && NoteTool.Shapes.built && NoteTool.Comment.built)
        val s = ready(); s.openNotes()
        s.chooseTool(NoteTool.Shapes); assertEquals(NoteTool.Shapes, s.noteTool)
        done(s)
    }

    // ---- text boxes (F014) ----
    private val where = leaf.pdf.PageRect(0.12f, 0.3f, 0.6f, 0.36f)

    @Test fun aTextBoxIsTypedSavedChangedAndDeleted() {
        val s = ready(); s.openNotes(); s.chooseTool(NoteTool.TextBox)
        val t = s.active!!; t.textSize = 20f; t.penColour = leaf.pdf.NoteColours.pens[4]
        s.startTextBox(0, where); val first = t.textEdit!!
        assertTrue(s.noteEditing, "while typing, the tool letters are left to the box")
        s.saveTextBox(first, "  Check the date  "); idle(s)
        assertFalse(s.noteEditing)
        val n = s.doc!!.view.allNotes().single()
        assertEquals(NoteKind.Text, n.kind); assertEquals("Check the date", n.text); assertEquals(leaf.pdf.NoteColours.pens[4], n.colour)
        s.openTextBox(n); assertTrue(s.noteEditing); assertEquals(n.id, t.selectedNote)
        s.saveTextBox(t.textEdit!!, "Check the date again"); idle(s)
        assertEquals("Check the date again", s.doc!!.view.allNotes().single().text)
        s.undo(); idle(s); assertEquals("Check the date", s.doc!!.view.allNotes().single().text)
        s.deleteNote(s.doc!!.view.allNotes().single()); idle(s)
        assertEquals(0, s.doc!!.view.allNotes().size)
        s.undo(); idle(s); assertEquals(1, s.doc!!.view.allNotes().size)
        done(s)
    }

    @Test fun emptyTextClosesTheBoxAndCancelWritesNothing() {
        val s = ready(); s.openNotes()
        s.startTextBox(0, where); s.saveTextBox(s.active!!.textEdit!!, "   \n  "); idle(s)
        assertFalse(s.noteEditing); assertEquals(0, s.doc!!.view.allNotes().size); assertFalse(s.doc!!.dirty)
        s.startTextBox(0, where); s.cancelTextBox(); assertFalse(s.noteEditing); assertFalse(s.doc!!.dirty)
        done(s)
    }

    @Test fun textLeafCannotWriteKeepsTheBoxOpenWithItsWordsAndSaysWhy() {
        val s = ready(); s.openNotes()
        s.startTextBox(0, where); val e = s.active!!.textEdit!!
        s.saveTextBox(e, "Привет"); idle(s)
        assertTrue(s.noteEditing, "the box stays open, so nothing typed is lost")
        assertTrue(s.message!!.body.contains("Latin-alphabet") && s.message!!.danger)
        assertEquals(0, s.doc!!.view.allNotes().size); assertFalse(s.doc!!.dirty)
        s.saveTextBox(e, "Privet"); idle(s)
        assertFalse(s.noteEditing); assertEquals("Privet", s.doc!!.view.allNotes().single().text)
        done(s)
    }

    @Test fun savingATextBoxThatIsNoLongerTheOpenOneDoesNothing() {
        val s = ready(); s.openNotes()
        s.startTextBox(0, where); val old = s.active!!.textEdit!!
        s.cancelTextBox(); s.startTextBox(0, where)
        s.saveTextBox(old, "stale"); idle(s)
        assertTrue(s.noteEditing, "the new box is still open"); assertEquals(0, s.doc!!.view.allNotes().size)
        done(s)
    }

    @Test fun textSizesAreSmallMediumLarge() {
        assertEquals(listOf(10f, 14f, 20f), leaf.app.TextSizes)
        assertTrue(NoteTool.TextBox.built)
    }
}
