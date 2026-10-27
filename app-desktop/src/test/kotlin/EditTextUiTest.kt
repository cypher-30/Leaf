import kotlinx.coroutines.runBlocking
import leaf.app.AppState
import leaf.app.ToolPanel
import leaf.pdf.TextEditKind
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Edit text panel's behaviour (F019): picking a line, finding out how a change would be made, and applying it as one undo step. */
class EditTextUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun until(what: String, f: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000L; while (!f() && System.nanoTime() < end) Thread.sleep(10); assertTrue(f(), "timed out waiting for $what") }
    private fun ready(f: File = report): AppState {
        val copy = File(Files.createTempDirectory("leaf-edittext").toFile().also { it.deleteOnExit() }, f.name).also { f.copyTo(it) }
        return AppState().also { it.open(copy, wait = true) }
    }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    private fun pickTitle(s: AppState): leaf.pdf.TextRun {
        val t = s.active!!
        runBlocking { s.loadRuns(t, 0) }
        val run = t.textRuns[0]!!.first { it.text == "The Honey Bee" }
        s.pickRun(run); return run
    }

    @Test fun openingThePanelClosesTheOthersAndEscStepsBackOutOfIt() {
        val s = ready()
        s.openNotes(); assertTrue(s.openEditText()); assertEquals(ToolPanel.EditText, s.active!!.panel); assertFalse(s.notesOpen)
        val run = pickTitle(s); assertEquals(run.id, s.active!!.pickedRun?.id)
        assertTrue(s.escapePanel()); assertNull(s.active!!.pickedRun, "the first Esc lets go of the line"); assertTrue(s.editTextOpen)
        assertTrue(s.escapePanel()); assertFalse(s.editTextOpen, "the second Esc closes the panel")
        done(s)
    }

    @Test fun withNoFileTheCardAsksForOneAndThePanelOpensWhenItIsOpen() {
        val s = AppState()
        assertFalse(s.openEditText())
        s.open(report, wait = true); assertTrue(s.editTextOpen)
        done(s)
    }

    @Test fun theLinesOfAPageAreReadAndTheCacheIsDroppedAfterAChange() {
        val s = ready(); s.openEditText()
        val t = s.active!!
        runBlocking { s.loadRuns(t, 0) }
        assertTrue(t.textRuns[0]!!.size >= 4)
        s.rotate(); idle(s)
        runBlocking { s.loadRuns(t, 0) }
        assertEquals(1, t.textRuns.size, "only the page just read is kept after the document changed")
        done(s)
    }

    @Test fun typingChecksTheChangeAndApplyingItIsOneUndoStep() {
        val s = ready(); s.openEditText()
        val run = pickTitle(s); val t = s.active!!
        assertFalse(s.canApplyTextEdit, "nothing typed yet")
        s.typeEditedText("The Bee Honey")
        assertFalse(s.canApplyTextEdit, "not until Leaf has checked")
        until("the check") { t.editCheck != null }
        assertEquals(TextEditKind.SameFont, t.editCheck!!.kind); assertTrue(s.canApplyTextEdit)
        s.applyTextEdit(); until("the change is kept") { t.editNote != null }
        assertNull(t.pickedRun, "the line is let go after the change"); assertTrue(t.editNote!!.contains("Undo")); assertFalse(t.draftOn)
        runBlocking { s.loadRuns(t, 0) }
        assertTrue(t.textRuns[0]!!.any { it.text == "The Bee Honey" }); assertFalse(t.textRuns[0]!!.any { it.text == run.text })
        s.undo(); idle(s)
        runBlocking { s.loadRuns(t, 0) }
        assertTrue(t.textRuns[0]!!.any { it.text == "The Honey Bee" }, "one Undo brings the old line back")
        done(s)
    }

    @Test fun aRedrawNeedsTheRedrawButtonAndSaysWhichFontItWillUse() {
        val s = ready(); s.openEditText()
        pickTitle(s); val t = s.active!!
        s.typeEditedText("The Honey Bee Caf\u00e9")
        until("the check") { t.editCheck != null }
        assertEquals(TextEditKind.Redraw, t.editCheck!!.kind); assertNotNull(t.editCheck!!.replacementFont)
        assertTrue(s.canApplyTextEdit)
        val font = t.editCheck!!.replacementFont!!
        s.applyTextEdit(); idle(s)
        assertTrue(t.editNote!!.contains("drawn again in $font"), t.editNote)
        done(s)
    }

    @Test fun textThatCannotBeChangedOrIsUnchangedCannotBeApplied() {
        val s = ready(); s.openEditText()
        val run = pickTitle(s); val t = s.active!!
        s.typeEditedText(run.text); assertFalse(s.canApplyTextEdit, "the same words are no change")
        s.typeEditedText("\u871c\u8702")
        until("the check") { t.editCheck != null }
        assertEquals(TextEditKind.Impossible, t.editCheck!!.kind); assertFalse(s.canApplyTextEdit)
        s.applyTextEdit(); idle(s); assertFalse(s.canUndoDoc(), "nothing was written")
        done(s)
    }

    @Test fun aScanHasNoLinesToPickAndSaysSo() {
        val s = ready(scan); s.openEditText()
        val t = s.active!!
        runBlocking { s.loadRuns(t, 0) }
        assertEquals(emptyList(), t.textRuns[0], "a picture of a page has no text to change")
        done(s)
    }

    private fun AppState.canUndoDoc() = doc?.canUndo ?: false
}
