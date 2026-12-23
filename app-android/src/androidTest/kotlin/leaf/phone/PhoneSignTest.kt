package leaf.phone

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Signing (F033): draw on the full-screen sheet, the signature settles on the page, move, resize, Done as one undo step, Cancel. */
@RunWith(AndroidJUnit4::class)
class PhoneSignTest {
    init { MainActivity.skipSplash = true } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!
    private val r get() = f.reader
    private val sheet get() = rule.onNode(hasContentDescription("Signing area", substring = true))
    private val pages get() = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
    private val signature get() = rule.onNode(hasContentDescription("Your signature on page", substring = true))
    private fun pictures(page: Int = 0) = f.doc.view.notes(page).filter { it.kind == NoteKind.Picture }
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(15_000) { shows(text) }
    private fun placed() { rule.waitUntil(15_000) { rule.onAllNodes(hasContentDescription("Your signature on page", substring = true)).fetchSemanticsNodes().isNotEmpty() }; rule.waitForIdle() }
    private fun saved() = PhoneSignatures(rule.activity)

    /** The waiting signature's own box on screen. The box a finger can grab has the same middle, but is never lower than a finger, so a thin signature is smaller than it. */
    private fun box(): Rect {
        val b = signature.fetchSemanticsNode().boundsInRoot
        val h = b.width / signState().aspect
        return Rect(b.left, b.center.y - h / 2, b.right, b.center.y + h / 2)
    }

    /** Where the waiting signature is on the page, from its box on screen. */
    private fun rectOnPage(): PageRect {
        val b = box()
        val (l, t) = r.pointOn(0, b.topLeft); val (x, y) = r.pointOn(0, b.bottomRight)
        return PageRect(l, t, x, y)
    }
    private fun same(a: PageRect, b: PageRect, slack: Float = 0.004f) =
        assertTrue(listOf(a.left - b.left, a.top - b.top, a.right - b.right, a.bottom - b.bottom).all { abs(it) < slack }, "(${a.left}, ${a.top}, ${a.right}, ${a.bottom}) is not (${b.left}, ${b.top}, ${b.right}, ${b.bottom})")

    @Before fun open() {
        rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) }
        saved().list().forEach { it.delete() }
        val name = "leaf-test-1-report.pdf"
        val copy = File(rule.activity.cacheDir, "sign-$name").also { o -> inst.context.assets.open(name).use { i -> o.outputStream().use { i.copyTo(it) } } }
        rule.runOnUiThread { app.open(Uri.fromFile(copy)) }
        waitFor("Page 1 of 11")
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        waitFor("Editing")
    }

    @After fun clean() { saved().list().forEach { it.delete() }; rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }

    private fun openSheet() { rule.useTool("Sign"); waitFor("Your signature"); rule.onNodeWithText("Draw").performClick(); waitFor("Sign on the line") }

    /** A wide zigzag along the sheet's long side, like a signature. */
    private fun scribble() {
        sheet.performTouchInput {
            val tall = height > width // the sheet is turned: its long side runs down the phone
            fun at(along: Float, down: Float) = if (tall) Offset(width * (1 - down), height * along) else Offset(width * along, height * down)
            for (k in 0 until 5) swipe(at(0.2f + k * 0.12f, 0.7f), at(0.26f + k * 0.12f, 0.35f), 120)
            swipe(at(0.2f, 0.72f), at(0.8f, 0.55f), 250)
        }
        rule.waitForIdle()
    }

    @Test fun aDrawnSignatureLandsMovesAndIsOneUndoStep() {
        openSheet(); scribble()
        rule.onNodeWithText("Confirm").performClick()
        placed()
        assertTrue(pictures().isEmpty(), "nothing is in the file before Done")
        assertEquals(1, saved().list().size, "kept on this phone")
        val landed = rectOnPage()
        assertTrue(landed.right - landed.left > (landed.bottom - landed.top) * r.heights[0] / r.pageW, "it lies upright, wider than tall")
        // the middle of the part of the page between the bars
        val mid = signature.fetchSemanticsNode().boundsInRoot.center
        assertTrue(abs(mid.x - r.viewportW / 2f) < 3f, "in the middle across: $mid")
        signature.performTouchInput { swipe(center, center + Offset(60f, 220f), 300) }
        rule.waitForIdle()
        val moved = rectOnPage()
        assertTrue(moved.top > landed.top + 0.03f, "dragging moves it")
        rule.onNode(hasContentDescription("Corner of your signature", substring = true)).performTouchInput { swipe(center, center + Offset(120f, 40f), 300) }
        rule.waitForIdle()
        val bigger = rectOnPage()
        assertTrue(bigger.right - bigger.left > moved.right - moved.left + 0.03f, "dragging the corner makes it bigger")
        assertEquals(moved.left, bigger.left, 0.004f, "its other corner stays put")
        val b = box(); val before = shot()
        rule.onNodeWithText("Done").performClick()
        rule.waitUntil(15_000) { !shows("Place your signature") }
        same(bigger, pictures().single().bounds)
        sameInk(before, b)
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.waitUntil(15_000) { app.busy == null && pictures().isEmpty() }
        assertTrue(!f.canUndo, "it was one step")
    }

    @Test fun itLandsOnTheTappedSpot() {
        pages.performTouchInput { click(r.screenOf(0, 0.6f, 0.62f)) }
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        openSheet(); scribble()
        rule.onNodeWithText("Confirm").performClick()
        placed()
        val q = rectOnPage()
        assertEquals(0.6f, (q.left + q.right) / 2, 0.01f); assertEquals(0.62f, (q.top + q.bottom) / 2, 0.01f)
    }

    @Test fun whenZoomedInItLandsWhereItIsWrittenAndFitsTheScreen() {
        rule.runOnUiThread { r.zoomBy(3f, r.viewportW * 0.7f, r.viewportH * 0.5f) }
        openSheet(); scribble()
        rule.onNodeWithText("Confirm").performClick()
        placed()
        val b = box()
        assertTrue(b.left >= 0 && b.right <= r.viewportW, "all of it is on screen: $b")
        val shown = rectOnPage()
        val before = shot()
        rule.onNodeWithText("Done").performClick()
        rule.waitUntil(15_000) { !shows("Place your signature") }
        same(shown, pictures().single().bounds, 0.002f)
        sameInk(before, b)
    }

    /** The ink of the page's own picture is where the waiting signature's was, to a pixel or two. */
    private fun sameInk(before: Bitmap, b: Rect) {
        rule.waitUntil(5_000) { r.upToDate(0) }
        val now = shot()
        val inkA = assertNotNull(ink(before, b)); val inkB = assertNotNull(ink(now, b))
        for (k in 0 until 4) assertTrue(abs(inkA[k] - inkB[k]) <= 3, "ink moved: ${inkA.toList()} to ${inkB.toList()}")
    }

    private fun shot(): Bitmap { rule.waitForIdle(); return inst.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false) }

    /** The box around the pen-blue pixels inside [b] (away from its frame). */
    private fun ink(s: Bitmap, b: Rect): IntArray? {
        val o = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
        for (y in b.top.toInt() + 5 until b.bottom.toInt() - 5) for (x in b.left.toInt() + 5 until b.right.toInt() - 5) {
            val p = s.getPixel(x, y); val red = p shr 16 and 255; val blue = p and 255
            if (blue - red > 80 && red < 90) { o[0] = minOf(o[0], x); o[1] = minOf(o[1], y); o[2] = maxOf(o[2], x); o[3] = maxOf(o[3], y) }
        }
        return o.takeIf { it[2] >= 0 }
    }

    @Test fun cancelAddsNothingAndKeepsTheSignatureForNextTime() {
        openSheet(); scribble()
        rule.onNodeWithText("Confirm").performClick()
        placed()
        rule.onNodeWithText("Cancel").performClick()
        waitFor("Not added")
        assertTrue(pictures().isEmpty()); assertTrue(!f.dirty && !f.canUndo)
        // the saved one settles on the page the same way
        rule.useTool("Sign")
        rule.onNodeWithContentDescription("A saved signature").performClick()
        placed()
        rule.onNodeWithText("Done").performClick()
        rule.waitUntil(15_000) { pictures().size == 1 && app.busy == null }
        assertEquals(1, saved().list().size, "using it again keeps no second copy")
    }

    @Test fun backAsksBeforeThrowingTheDrawingAway() {
        openSheet(); scribble()
        val n = lines()
        assertTrue(n >= 6)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Throw away this drawing?")
        rule.onNodeWithText("Keep drawing").performClick()
        rule.waitForIdle()
        assertEquals(n, lines(), "the drawing is still there")
        rule.onNodeWithText("Cancel").performClick()
        waitFor("Throw away this drawing?")
        rule.onNodeWithText("Throw away").performClick()
        rule.waitUntil(5_000) { !shows("Sign on the line") && !shows("Throw away") }
        assertTrue(saved().list().isEmpty()); assertTrue(pictures().isEmpty())
        // an empty sheet closes without a question; Clear empties it
        openSheet(); scribble()
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitUntil(5_000) { !shows("Sign on the line") }
        assertTrue(!shows("Throw away"))
    }

    private fun lines() = signState().lines.size
    private fun signState(): SignState = assertNotNull(SignState.shown)

    @Test fun turningThePhoneKeepsTheDrawing() {
        openSheet(); scribble()
        val n = lines(); val wide = extent()
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(15_000) { r.viewportW > r.viewportH }
        rule.waitForIdle()
        assertEquals(n, lines())
        assertEquals(wide, extent(), 2f, "the drawing keeps its size, turned with the phone")
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        rule.waitUntil(15_000) { r.viewportW < r.viewportH }
        rule.waitForIdle()
        assertEquals(wide, extent(), 2f, "and turned back")
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(15_000) { r.viewportW > r.viewportH }
        rule.waitForIdle()
        rule.onNodeWithText("Confirm").performClick()
        placed()
        assertNull(pictures().firstOrNull())
        rule.onNodeWithText("Done").performClick()
        rule.waitUntil(15_000) { pictures().isNotEmpty() || pictures(1).isNotEmpty() }
    }
    private fun extent() = signState().lines.flatMap { l -> l.points.map { it.x } }.let { it.max() - it.min() }

    @Test fun aTypedSignatureSettlesOnThePage() {
        rule.useTool("Sign")
        rule.onNodeWithText("Type").performClick()
        rule.onNode(hasContentDescription("Type your name") and hasSetTextAction()).performTextInput("Wanjiru Kamau")
        rule.onNodeWithText("Use").performClick()
        placed()
        val (x, y) = r.pointOn(0, signature.fetchSemanticsNode().boundsInRoot.center)
        rule.onNodeWithText("Done").performClick()
        rule.waitUntil(15_000) { pictures().size == 1 && app.busy == null }
        val q = pictures()[0].bounds
        assertEquals(x, (q.left + q.right) / 2, 0.004f); assertEquals(y, (q.top + q.bottom) / 2, 0.004f)
    }
}
