package leaf.phone

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.Note
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Moving, resizing and turning pictures and text boxes already on a page (F020). */
@RunWith(AndroidJUnit4::class)
class PhoneMoveTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!
    private val m get() = app.move!!
    private val pages get() = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
    private val corner get() = rule.onNode(hasContentDescription("Corner of the", substring = true))
    private val body get() = rule.onNode(hasContentDescription("Drag to move it", substring = true))
    private fun one(): NoteInfo = f.doc.view.notes(0).single()
    private fun near(a: Float, b: Float, by: Float = 0.01f) = assertTrue(abs(a - b) < by, "$a, expected $b")
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun idle() { rule.waitUntil(20_000) { app.busy == null && app.move?.keeping != true }; rule.waitForIdle() }
    private fun tap(text: String) { rule.onNode(hasText(text) and hasClickAction()).performClick(); rule.waitForIdle() }
    private fun icon(what: String) { rule.onNode(hasContentDescription(what)).performClick(); idle() }
    private fun tapNote() { val b = one().bounds; val at = f.reader.screenOf(0, (b.left + b.right) / 2, (b.top + b.bottom) / 2); pages.performTouchInput { click(at) } }

    private fun picture(): ByteArray { val b = android.graphics.Bitmap.createBitmap(200, 100, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.RED); return ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
    private fun put(n: Note) { rule.runOnUiThread { app.edit("Adding", { it.addNotes(listOf(n)) }) }; idle(); rule.waitUntil(20_000) { f.reader.upToDate(0) } }

    @Before fun open() {
        rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) }
        val x = File(testDir(rule.activity), "move.pdf").also { it.delete(); leaf.pdf.jvm.PdfBoxTools.blankPdf(leaf.pdf.BlankPaper.A4, 2, it) }
        rule.runOnUiThread { app.open(Uri.fromFile(x)) }; rule.waitUntil(20_000) { app.file != null && app.opening == null }; rule.waitForIdle()
        rule.onNode(hasContentDescription("Mark up, sign and edit this file")).performClick(); rule.waitForIdle()
    }

    // on A4 a picture twice as wide as tall: 0.3 of the width is 0.3 * 595 / 842 / 2 of the height
    private val start = PageRect(0.2f, 0.3f, 0.5f, 0.3f + 0.3f * 595f / 842f / 2f)

    @Test fun aPictureIsDraggedAndMadeBiggerAndDoneIsOneUndoStep() {
        put(Note.Picture(0, start, picture(), "Picture")); tapNote(); rule.waitUntil(5_000) { m.active }; assertTrue(m.image != null, "the person sees it move")
        val w = f.reader.widths[0]; val h = f.reader.heights[0]; val scroll = f.reader.scrollY
        body.performTouchInput { swipe(center, center + Offset(w * 0.2f, h * 0.15f), 400) }; rule.waitForIdle()
        near(m.rect!!.left, 0.4f, 0.03f); near(m.rect!!.top, 0.45f, 0.03f); assertEquals(scroll, f.reader.scrollY, "the page stays still"); near(one().bounds.left, 0.2f)
        corner.performTouchInput { swipe(center, center + Offset(w * 0.1f, w * 0.05f), 400) }; rule.waitForIdle()
        val q = m.rect!!; assertTrue(q.right - q.left > 0.36f); near((q.right - q.left) * w / ((q.bottom - q.top) * h), 2f, 0.05f)
        tap("Done"); idle(); assertFalse(m.active); val b = one().bounds; near(b.left, q.left); near(b.top, q.top); near(b.right, q.right); near(b.bottom, q.bottom)
        rule.runOnUiThread { app.undo() }; idle(); near(one().bounds.left, 0.2f); near(one().bounds.right, 0.5f)
    }

    @Test fun cancelAndBackChangeNothingAndItStaysOnThePage() {
        put(Note.Picture(0, start, picture(), "Picture")); val rev = f.doc.revision
        tapNote(); rule.waitUntil(5_000) { m.active }; rule.runOnUiThread { m.moveBy(-9999f, -9999f) }; assertEquals(0f, m.rect!!.left); assertEquals(0f, m.rect!!.top)
        rule.runOnUiThread { m.resize(99999f, 99999f, 40f) }; assertTrue(m.rect!!.right <= 1.0001f && m.rect!!.bottom <= 1.0001f); tap("Cancel"); assertFalse(m.active)
        tapNote(); rule.waitUntil(5_000) { m.active }; rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); assertFalse(m.active); assertTrue(app.file != null)
        tapNote(); rule.waitUntil(5_000) { m.active }; tap("Done"); assertEquals(rev, f.doc.revision, "Done without a move writes nothing")
    }

    @Test fun turningKeepsAMoveAndThePictureStaysChosen() {
        put(Note.Picture(0, start, picture(), "Picture")); tapNote(); rule.waitUntil(5_000) { m.active }
        rule.runOnUiThread { m.moveBy(f.reader.widths[0] * 0.2f, f.reader.heights[0] * 0.2f) }; icon("Turn right"); assertTrue(m.active)
        val b = one().bounds; near((b.left + b.right) / 2, 0.55f, 0.02f); assertTrue((b.right - b.left) * 595 < (b.bottom - b.top) * 842, "now taller than wide"); near(m.rect!!.left, b.left)
        icon("Turn left"); one().bounds.let { near(it.right - it.left, 0.3f, 0.02f) }
        icon("Delete the picture"); assertFalse(m.active); assertTrue(f.doc.view.notes(0).isEmpty()); rule.runOnUiThread { app.undo() }; idle(); assertEquals(NoteKind.Picture, one().kind)
    }

    @Test fun aTextBoxMovesAndWrapsAgainWhenMadeNarrower() {
        put(Note.TextBox(0, 0, PageRect(0.2f, 0.3f, 0.7f, 0.35f), "Several words that fit on one long line", 14f)); tapNote(); rule.waitUntil(5_000) { shows("Move or resize") }; tap("Move or resize"); assertTrue(m.active)
        val before = one().bounds; val w = f.reader.widths[0]
        rule.runOnUiThread { m.moveBy(0f, f.reader.heights[0] * 0.2f); m.resize(-w * 0.3f, 0f, 40f) }; tap("Done"); idle()
        val b = one(); assertEquals("Several words that fit on one long line", b.text.trim()); near(b.bounds.top, before.top + 0.2f, 0.02f); assertTrue(b.bounds.right - b.bounds.left < 0.25f); assertTrue(b.bounds.bottom - b.bounds.top > before.bottom - before.top)
    }

    @Test fun aTextBoxCanChangeItsSizeAndColour() {
        put(Note.TextBox(0, 0, PageRect(0.2f, 0.3f, 0.7f, 0.35f), "Words", 14f)); tapNote(); rule.waitUntil(5_000) { shows("Move or resize") }; tap("Large"); idle(); assertEquals(20f, one().sizePt)
        rule.waitUntil(20_000) { f.reader.upToDate(0) }; tapNote(); rule.waitUntil(5_000) { shows("Move or resize") }; rule.onNode(hasContentDescription("Purple") and hasClickAction()).performClick(); idle()
        assertTrue(one().colour != 0); assertEquals(20f, one().sizePt); assertEquals("Words", one().text.trim())
    }

    @Test fun roundButtonsAndListsAreAddedAndAFieldIsMoved() {
        fun fields() = f.doc.view.formFields()
        fun add(y: Float, kind: String, name: String) {
            rule.runOnUiThread { app.toast = null; }; val at = f.reader.screenOf(0, 0.3f, y); pages.performTouchInput { click(at) }; rule.waitUntil(10_000) { shows("Add a form field") }; tap(kind)
            rule.onNode(hasContentDescription("Name of the field") and androidx.compose.ui.test.hasSetTextAction()).performTextInput(name)
            rule.onNode(hasContentDescription("Choices, one per line") and androidx.compose.ui.test.hasSetTextAction()).performScrollTo().performTextInput("Red\nGreen\nBlue"); rule.tapInDialog("Add"); idle(); rule.waitUntil(20_000) { f.reader.upToDate(0) }
        }
        rule.onNode(hasContentDescription("Done editing")).performClick(); rule.waitForIdle(); rule.moreItem("Form fields"); tap("Add a field by hand"); add(0.2f, "Round buttons", "Colour"); val g = fields().single(); assertEquals(leaf.pdf.FieldKind.Radio, g.kind); assertEquals(listOf("Red", "Green", "Blue"), g.spots.map { it.choice })
        add(0.6f, "Open list", "Shades"); assertEquals(listOf("Red", "Green", "Blue"), fields().first { it.name == "Shades" }.options)
        val b = g.spots[1].bounds; val at = f.reader.screenOf(0, (b.left + b.right) / 2, (b.top + b.bottom) / 2); pages.performTouchInput { click(at) }; rule.waitUntil(10_000) { m.active }; assertTrue(m.isField)
        rule.runOnUiThread { m.moveBy(f.reader.widths[0] * 0.3f, 0f) }; tap("Done"); idle()
        val now = fields().first { it.name == "Colour" }.spots; near(now[1].bounds.left, b.left + 0.3f, 0.02f); near(now[0].bounds.left, g.spots[0].bounds.left); near(now[1].bounds.right - now[1].bounds.left, b.right - b.left)
        rule.runOnUiThread { app.undo() }; idle(); near(fields().first { it.name == "Colour" }.spots[1].bounds.left, b.left)
    }

    @Test fun whileReadingATapOnAPictureMovesNothing() {
        put(Note.Picture(0, start, picture(), "Picture")); rule.onNode(hasContentDescription("Done editing")).performClick(); rule.waitForIdle()
        tapNote(); rule.waitUntil(10_000) { shows("tap the pencil first") }; assertFalse(m.active)
    }
}
