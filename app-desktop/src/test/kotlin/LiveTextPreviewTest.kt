import kotlinx.coroutines.runBlocking
import leaf.app.AppState
import leaf.pdf.TextEditKind
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live preview of Edit text: the page shows the new words while they are typed, each preview replaces the one before, and
 * keeping it is one undo step. Previews run on the worker without the busy banner, so these tests wait for what they expect.
 */
class LiveTextPreviewTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun until(what: String, f: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000L; while (!f() && System.nanoTime() < end) Thread.sleep(10); assertTrue(f(), "timed out waiting for $what") }
    private fun copyOf(f: File = report) = File(Files.createTempDirectory("leaf-live").toFile().also { it.deleteOnExit() }, f.name).also { f.copyTo(it) }
    private fun ready(file: File = copyOf()): AppState = AppState().also { it.open(file, wait = true); it.openEditText() }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun linesOf(s: AppState, page: Int = 0): List<String> {
        val t = s.active!!
        return t.doc.view.textRuns(page).map { it.text }
    }
    private fun pick(s: AppState, text: String = "The Honey Bee"): leaf.pdf.TextRun {
        val t = s.active!!
        runBlocking { s.loadRuns(t, 0) }
        return t.textRuns[0]!!.first { it.text == text }.also { s.pickRun(it) }
    }

    @Test fun thePageShowsTheNewWordsBeforeAnyButtonAndOneUndoTakesBackEveryKeystroke() {
        val s = ready(); val t = s.active!!
        pick(s)
        for (w in listOf("The", "The Bee", "The Bee Honey")) s.typeEditedText(w)
        until("the preview") { t.draftShows == "The Bee Honey" && t.editCheckFor == "The Bee Honey" }
        assertTrue(t.draftOn); assertTrue(t.doc.dirty)
        assertTrue("The Bee Honey" in linesOf(s)); assertFalse("The Honey Bee" in linesOf(s))
        assertEquals(TextEditKind.SameFont, t.editCheck!!.kind); assertTrue(s.canApplyTextEdit)
        s.applyTextEdit(); until("kept") { t.editNote != null }
        assertFalse(t.draftOn); assertNull(t.pickedRun)
        s.undo(); until("undone") { "The Honey Bee" in linesOf(s) }
        assertFalse(t.doc.canUndo, "one Undo went back past every keystroke")
        done(s)
    }

    @Test fun cancelTakesThePreviewAwayAndLeavesTheFileUntouched() {
        val s = ready(); val t = s.active!!
        val run = pick(s)
        s.typeEditedText("The Bee")
        until("the preview") { t.draftOn }
        s.pickRun(null)
        until("cancelled") { !t.draftOn && "The Honey Bee" in linesOf(s) }
        assertFalse(t.doc.dirty); assertFalse(t.doc.canUndo); assertFalse(t.doc.canRedo, "Redo must not offer a half-typed preview"); assertNull(t.pickedRun)
        assertEquals("The Honey Bee", run.text)
        done(s)
    }

    @Test fun typingTheOldWordsBackDropsThePreview() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee"); until("the preview") { t.draftOn }
        s.typeEditedText("The Honey Bee")
        until("dropped") { !t.draftOn && "The Honey Bee" in linesOf(s) }
        assertFalse(t.doc.dirty)
        done(s)
    }

    @Test fun undoWhileTypingTakesAwayThePreviewOnlyAndTheBoxShowsTheLineAgain() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee"); until("the preview") { t.draftOn }
        s.undo()
        until("dropped") { !t.draftOn && "The Honey Bee" in linesOf(s) }
        assertEquals("The Honey Bee", t.editedText); assertNotNull(t.pickedRun, "the line stays picked")
        assertFalse(t.doc.dirty); assertFalse(t.doc.canRedo)
        done(s)
    }

    @Test fun savingWhileAPreviewShowsSavesWhatThePageShows() {
        val file = copyOf(); val s = ready(file); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee Honey"); until("the preview") { t.draftOn }
        s.save()
        until("saved") { !t.doc.dirty && !t.draftOn }
        leaf.pdf.jvm.Pdf.open(file).use { d -> assertTrue("The Bee Honey" in d.view.textRuns(0).map { it.text }, "the file has the words the page showed") }
        done(s)
    }

    @Test fun aChangeThatNeedsTheLineDrawnAgainIsNotShownUntilTheUserAgrees() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Honey Bee Café")
        until("the check") { t.editCheck != null && t.editCheckFor == "The Honey Bee Café" }
        assertEquals(TextEditKind.Redraw, t.editCheck!!.kind)
        assertFalse(t.draftOn, "no preview of a redraw"); assertFalse(t.doc.dirty); assertTrue("The Honey Bee" in linesOf(s))
        assertTrue(s.canApplyTextEdit)
        s.applyTextEdit(); until("drawn again") { t.editNote != null }
        assertTrue(t.editNote!!.contains("drawn again")); assertTrue("The Honey Bee Café" in linesOf(s)); assertTrue(t.doc.canUndo)
        done(s)
    }

    @Test fun aChangeThatOnlyARedrawCanMakeTakesThePreviewOffThePageButStaysAvailableByTheButton() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee"); until("the preview") { t.draftOn && t.editCheckFor == "The Bee" }
        s.typeEditedText("The Bee Café"); until("redraw found") { t.editCheckFor == "The Bee Café" }
        assertFalse(t.draftOn, "the preview goes away when only a redraw could make the change"); assertTrue("The Honey Bee" in linesOf(s))
        assertEquals(TextEditKind.Redraw, t.editCheck!!.kind); assertTrue(s.canApplyTextEdit, "the redraw button is still there, for the user to agree to")
        done(s)
    }

    @Test fun pickingAnotherLineKeepsWhatWasTypedAndPicksTheRightLine() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee Honey"); until("the preview") { t.draftOn }
        val other = t.textRuns[0]?.firstOrNull { it.text.startsWith("a field guide") } ?: t.doc.view.textRuns(0).first { it.text.startsWith("a field guide") }
        s.pickRun(other)
        until("kept") { !t.draftOn && t.pickedRun != null }
        assertEquals(other.text, t.pickedRun!!.text, "the line picked is the one clicked, found again after the preview was kept")
        assertTrue("The Bee Honey" in linesOf(s)); assertTrue(t.doc.canUndo)
        done(s)
    }

    @Test fun textTypedJustBeforeAnotherPickIsStillKept() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee Honey") // no waiting: the pick comes before the pause that would show it
        val other = t.doc.view.textRuns(0).first { it.text.startsWith("a field guide") }
        s.pickRun(other)
        until("kept") { "The Bee Honey" in linesOf(s) && !t.draftOn }
        assertEquals(other.text, t.pickedRun?.text)
        done(s)
    }

    @Test fun closingThePanelKeepsThePreviewAndClosingTheTabAsksAboutTheUnsavedChange() {
        val s = ready(); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee"); until("the preview") { t.draftOn }
        s.closeEditText()
        until("kept") { !t.draftOn && t.doc.dirty }
        assertTrue("The Bee" in linesOf(s))
        s.closeTab(t); until("the question") { s.askDiscard != null }
        done(s)
    }

    @Test fun cancellingWhileThePreviewIsBeingMadeLeavesNothingBehind() {
        // Cancel at many moments around the pause and the rewrite, so some land while the first preview is half-made.
        for (delay in listOf(140L, 160L, 185L, 210L, 235L, 260L, 285L, 310L, 340L, 380L)) {
            val s = ready(); val t = s.active!!
            pick(s)
            s.typeEditedText("The Bee Honey")
            Thread.sleep(delay)
            s.pickRun(null)
            Thread.sleep(900)
            assertFalse(t.draftOn, "after $delay ms"); assertFalse(t.doc.dirty, "a cancelled preview must not be left in the file ($delay ms)"); assertFalse(t.doc.canUndo)
            assertTrue("The Honey Bee" in linesOf(s))
            s.save() // nothing to save and nothing changes
            Thread.sleep(200)
            assertTrue("The Honey Bee" in linesOf(s), "still the old words after a later Save ($delay ms)")
            done(s)
        }
    }

    @Test fun typingMoreAfterASaveWorksOnTheSavedLineAndOneUndoBringsBackTheSavedWords() {
        val file = copyOf(); val s = ready(file); val t = s.active!!
        pick(s)
        s.typeEditedText("The Bee Honey"); until("the preview") { t.draftOn }
        s.save()
        until("saved") { !t.doc.dirty && !t.draftOn && t.pickedRun?.text == "The Bee Honey" }
        s.typeEditedText("The Bee Honey Co"); until("a second preview") { t.draftOn && t.editCheckFor == "The Bee Honey Co" }
        assertEquals(TextEditKind.SameFont, t.editCheck!!.kind)
        assertTrue("The Bee Honey Co" in linesOf(s))
        s.applyTextEdit(); until("kept") { t.editNote != null }
        s.undo(); until("undone") { "The Bee Honey" in linesOf(s) }
        assertFalse("The Bee Honey Co" in linesOf(s)); assertFalse(t.doc.dirty, "back to exactly the saved file")
        done(s)
    }

    @Test fun theFirstPreviewIsQuickEnoughToFollowTyping() {
        val file = copyOf(File("../spikes/testdata/text300-objstm.pdf")); val s = ready(file); val t = s.active!!
        runBlocking { s.loadRuns(t, 0) }
        val run = t.textRuns[0]!!.first { it.editable && it.text.length > 12 }
        s.pickRun(run)
        val times = ArrayList<Long>()
        var text = run.text
        repeat(6) { i ->
            text = text.dropLast(1)
            val start = System.nanoTime()
            s.typeEditedText(text)
            until("preview $i") { t.editCheckFor == text }
            times += (System.nanoTime() - start) / 1_000_000
        }
        println("live preview on text300, ms from key to page (includes the 150 ms wait): $times")
        assertTrue(times.drop(1).all { it < 1500 }, "after the first, each preview is under 1.5 s: $times")
        done(s)
    }
}
