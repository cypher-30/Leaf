package leaf.phone

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.NoteKind
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Press and hold on the pages (F041): picking words, and a page's menu. */
@RunWith(AndroidJUnit4::class)
class PhoneHoldTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!
    private val h get() = app.hold!!
    private val pages get() = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }
    private fun idle() { rule.waitUntil(20_000) { app.busy == null }; rule.waitForIdle() }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    /** The middle of the [nth] letter run of [word] on page [page], on the screen. */
    private fun spotOf(word: String, page: Int = 0): Offset {
        val c = f.doc.view.chars(page)
        val text = String(CharArray(c.count) { c.codes[it].toChar() })
        val at = text.indexOf(word); assertTrue(at >= 0, "$word in $text")
        val b = c.boxes[at + word.length / 2]
        return f.reader.screenOf(page, (b.left + b.right) / 2, (b.top + b.bottom) / 2)
    }
    private fun clip(): String { var s = ""; rule.runOnUiThread { s = rule.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }; return s }

    @Before fun open() {
        rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) }
        val x = File(rule.activity.cacheDir, "hold-form.pdf").also { o -> inst.context.assets.open("leaf-test-2-form.pdf").use { i -> o.outputStream().use { i.copyTo(it) } } }
        rule.runOnUiThread { app.open(Uri.fromFile(x)) }; waitFor("Page 1 of 2")
    }

    @Test fun holdingAWordPicksItAndDraggingPicksMore() {
        val scroll = f.reader.scrollY
        val a = spotOf("Allotment"); pages.performTouchInput { longClick(a) }
        rule.waitUntil(10_000) { h.active }; assertEquals("Allotment", h.words); waitFor("“Allotment”")
        // holding again and dragging on without lifting
        val g = spotOf("Greenway"); val s = spotOf("Society")
        pages.performTouchInput { down(g); advanceEventTime(700) }; rule.waitUntil(10_000) { h.words == "Greenway" }
        pages.performTouchInput { moveTo(Offset((g.x + s.x) / 2, g.y)); moveTo(s); up() }; rule.waitForIdle()
        assertEquals("Greenway Allotment Soci", h.words) // up to the letter under the finger
        assertEquals(scroll, f.reader.scrollY, "the page stayed still")
        // dragging the last handle back
        val end = h.handles()!!.second; val back = spotOf("Allotment")
        pages.performTouchInput { down(end); moveTo(Offset(back.x + 60, back.y)); moveTo(back); up() }; rule.waitForIdle()
        assertTrue(h.words.startsWith("Greenway Allo") && "Soci" !in h.words, h.words)
        tap("Copy"); waitFor("Copied"); assertFalse(h.active); assertTrue(clip().startsWith("Greenway Allo"), clip()); assertFalse(f.dirty)
    }

    @Test fun pickedWordsCanBeHighlightedAndATapPutsThemDown() {
        val a = spotOf("Allotment")
        pages.performTouchInput { longClick(a) }; rule.waitUntil(10_000) { h.active }
        pages.performTouchInput { click(Offset(a.x, a.y + 500)) }; rule.waitUntil(5_000) { !h.active }
        pages.performTouchInput { longClick(a) }; rule.waitUntil(10_000) { h.active }
        tap("Highlight"); idle(); waitFor("Highlighted."); assertTrue(f.dirty); assertTrue(shows("Editing"), "Save and Undo are at hand")
        val n = f.doc.view.notes(0).single(); assertEquals(NoteKind.Highlight, n.kind); assertEquals("Allotment", f.doc.view.allNotes().single().text)
    }

    @Test fun anEmptyPartOpensThePagesMenu() {
        val side = f.reader.screenOf(0, 0.02f, 0.4f)
        pages.performTouchInput { longClick(side) }; waitFor("Comment here"); assertFalse(h.active)
        tap("Turn right"); idle(); val s = f.doc.view.pageSize(0); assertTrue(s.widthPt > s.heightPt); assertTrue(f.dirty)
        rule.waitUntil(10_000) { f.reader.pageImage(0) != null } // the turned page is laid out and drawn, not a blank screen
        rule.runOnUiThread { app.undo() }; idle()
        rule.waitUntil(10_000) { f.reader.viewportW > 0 } // the pages are laid out again after a turn
        assertEquals(0, f.reader.mostShown, "still on the page that was turned")
        val again = f.reader.screenOf(0, 0.02f, 0.4f)
        pages.performTouchInput { longClick(again) }
        waitFor("Comment here")
        tap("Comment here"); waitFor("Add a comment"); tap("Cancel")
    }

    @Test fun theSmallPicturesHaveTheSameMenu() {
        rule.onNode(hasContentDescription("Contents, pages and notes")).performClick(); rule.waitForIdle(); tap("Pages")
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Page 2")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Page 2")).performTouchInput { longClick() }; waitFor("Delete this page…"); assertFalse(shows("Comment here"))
        tap("Delete this page…"); waitFor("Delete page 2?"); tap("Delete"); idle(); assertEquals(1, f.doc.view.pageCount)
    }

    @Test fun holdingAPageInOrganiseChoosesItAndShowsWhatToDo() {
        rule.runOnUiThread { app.openTool(Screen.Organise) }; waitFor("Tap pages to choose them")
        rule.onNode(hasContentDescription("Page 2")).performTouchInput { longClick() }; waitFor("Save them as a new PDF"); assertTrue(shows("1 of 2 pages chosen"))
    }

    @Test fun aFileThatMayNotBeCopiedSaysSo() {
        rule.runOnUiThread { app.closeToHome(discard = true) }; rule.waitForIdle()
        val x = File(rule.activity.cacheDir, "hold-limited.pdf").also { o -> inst.context.assets.open("leaf-test-5-limited.pdf").use { i -> o.outputStream().use { i.copyTo(it) } } }
        rule.runOnUiThread { app.open(Uri.fromFile(x)) }; rule.waitUntil(20_000) { app.file != null && app.opening == null }; rule.waitForIdle()
        rule.runOnUiThread { h.copyPage(rule.activity, 0) }; waitFor("turned off copying")
    }
}
