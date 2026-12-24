package leaf.phone

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.PageLayout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How pages are shown (F002): one under another, one at a time, two side by side, like a book, and full screen. */
@RunWith(AndroidJUnit4::class)
class PhoneLayoutTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val r get() = app.file!!.reader
    private val pages get() = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun flick(left: Boolean) { val w = r.viewportW.toFloat(); val y = r.viewportH / 2f; pages.performTouchInput { swipe(Offset(if (left) w * 0.8f else w * 0.2f, y), Offset(if (left) w * 0.2f else w * 0.8f, y), 200) }; rule.waitForIdle() }

    @Before fun open() {
        rule.runOnUiThread { app.prefs.clear(); app.choosePages(PageLayout.Continuous, true); app.recents = emptyList(); app.closeToHome(discard = true) }
        val x = File(testDir(rule.activity), "layout-report.pdf").also { o -> inst.context.assets.open("leaf-test-1-report.pdf").use { i -> o.outputStream().use { i.copyTo(it) } } }
        rule.runOnUiThread { app.open(Uri.fromFile(x)) }; waitFor("Page 1 of 11")
    }

    private fun choose(name: String) { rule.moreItem("How pages are shown"); tap(name); tap("Done") }

    @Test fun oneAtATimeFitsThePageAndSwipesSideways() {
        choose("One at a time"); assertEquals(PageLayout.Single, app.prefs.pageLayout)
        assertTrue(r.yOf(0) >= r.top && r.yOf(0) + r.heights[0] <= r.viewportH, "the whole page shows"); assertEquals(0..0, r.visible())
        flick(left = false); waitFor("Page 1 of 11") // nothing before the first page
        flick(left = true); waitFor("Page 2 of 11"); flick(left = true); waitFor("Page 3 of 11"); flick(left = false); waitFor("Page 2 of 11"); rule.waitUntil(5_000) { r.turnX == 0f }
        // a short, slow drag goes back
        val w = r.viewportW.toFloat(); val y = r.viewportH / 2f
        pages.performTouchInput { down(Offset(w * 0.6f, y)); repeat(10) { advanceEventTime(60); moveBy(Offset(-w * 0.012f, 0f)) }; advanceEventTime(400); up() }; rule.waitForIdle()
        rule.waitUntil(5_000) { r.turnX == 0f }; assertTrue(shows("Page 2 of 11"))
        // zoomed in, a drag moves the page and does not turn it
        rule.runOnUiThread { r.zoomBy(2f, w / 2, y) }; rule.waitForIdle(); val x0 = r.scrollX; flick(left = true); assertTrue(shows("Page 2 of 11")); assertTrue(r.scrollX > x0)
    }

    @Test fun likeABookPairsThePagesAndKeepsTheOneYouWentTo() {
        choose("Like an open book"); waitFor("Page 1 of 11"); flick(left = true); waitFor("Pages 2 and 3 of 11")
        assertTrue(r.xOf(2) > r.xOf(1) + r.widths[1]); assertTrue(abs(r.yOf(1) - r.yOf(2)) < 1f)
        rule.runOnUiThread { r.goToPage(4, reduceMotion = true) }; waitFor("Pages 4 and 5 of 11"); assertEquals(4, r.currentPage, "the page asked for, though it is the right one")
        val at = r.screenOf(3, 0.02f, 0.5f); pages.performTouchInput { click(at) }; rule.waitUntil(5_000) { r.currentPage == 3 }
        // fingers land on the right page and spot
        val (p, fx, fy) = r.pageAt(r.screenOf(4, 0.3f, 0.7f))!!; assertEquals(4, p); assertTrue(abs(fx - 0.3f) < 0.01f && abs(fy - 0.7f) < 0.01f)
    }

    @Test fun twoSideBySideScrollsAndTheFirstPageCanJoinIn() {
        choose("Two side by side"); rule.runOnUiThread { r.goToPage(5, reduceMotion = true) }; rule.waitForIdle(); waitFor("Pages")
        assertEquals(5, r.currentPage); assertTrue(r.tops[5] == r.tops[6] && r.tops[7] > r.tops[5] + r.heights[5])
        rule.moreItem("How pages are shown"); tap("First page on its own"); tap("Done"); assertFalse(app.prefs.coverAlone)
        assertTrue(r.tops[0] == r.tops[1] && r.tops[4] == r.tops[5]); rule.waitUntil(20_000) { r.visible().all { r.pageImage(it) != null } }
    }

    @Test fun fullScreenHidesTheBarsAndKeepsTheLine() {
        rule.runOnUiThread { r.goToPage(3, frac = 0.5f, reduceMotion = true) }; rule.waitForIdle()
        val line = ((r.scrollY + r.top) / r.zoom - r.tops[3]) / r.heights[3]
        fun bars(): Boolean { var v = true; rule.runOnUiThread { v = ViewCompat.getRootWindowInsets(rule.activity.window.decorView)!!.isVisible(WindowInsetsCompat.Type.statusBars()) }; return v }
        assertTrue(bars()); rule.moreItem("Full screen"); rule.waitUntil(5_000) { !bars() }; assertFalse(shows("layout-report.pdf"))
        assertTrue(abs(((r.scrollY + r.top) / r.zoom - r.tops[3]) / r.heights[3] - line) < 0.02f, "the same line is at the top")
        rule.runOnUiThread { app.toast = null }; pages.performTouchInput { click(Offset(width / 2f, height / 2f)) }; rule.waitUntil(5_000) { bars() }; waitFor("layout-report.pdf")
        rule.moreItem("Full screen"); rule.waitUntil(5_000) { !bars() }; rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitUntil(5_000) { bars() }; assertTrue(app.file != null)
    }

    @Test fun darkPagesAreOnlyForReadingAndTheChoiceIsKept() {
        fun paper(): Int { val b = pages.captureToImage().toPixelMap(); val at = r.screenOf(0, 0.02f, 0.3f); val c = b[at.x.toInt(), at.y.toInt()]; return ((c.red + c.green + c.blue) / 3 * 255).toInt() }
        rule.waitUntil(20_000) { r.pageImage(0) != null }; rule.waitForIdle(); assertTrue(paper() > 240, "white paper: ${paper()}")
        rule.moreItem("How pages are shown"); tap("Dark pages"); tap("Done"); assertTrue(app.prefs.darkPages); assertTrue(paper() < 70, "dark paper: ${paper()}")
        rule.onNode(hasContentDescription("Mark up, sign and edit this file")).performClick(); rule.waitForIdle(); assertTrue(paper() > 240, "true colours while editing: ${paper()}")
        assertFalse(app.file!!.dirty); rule.runOnUiThread { app.chooseDarkPages(false) }
    }

    @Test fun theVoiceAndItsSpeedAreChosenAndKept() {
        rule.moreItem("Voice and speed"); rule.waitUntil(20_000) { shows("work without the internet") || shows("works without the internet") }; tap("Fast"); assertEquals(1.25f, app.prefs.voiceSpeed); tap("Done"); assertFalse(shows("Speed"))
        rule.moreItem("Voice and speed"); rule.runOnUiThread { app.prefs.voiceSpeed = 1f }; tap("Done")
    }

    @Test fun sizeOnPaperAndFitTheScreen() {
        rule.moreItem("How pages are shown"); tap("Size on paper"); val dpi = rule.activity.resources.displayMetrics.xdpi
        val inches = r.widths[0] * r.zoom / dpi; val real = app.file!!.doc.view.pageSize(0).widthPt / 72f
        assertTrue(abs(inches - real) < 0.05f || r.zoom == ReaderState.MAX_ZOOM, "$inches in, the paper is $real in"); assertTrue(r.zoom > 1f)
        rule.moreItem("How pages are shown"); tap("Fit the screen"); assertEquals(1f, r.zoom)
    }

    @Test fun findAndPickingWordsWorkInABook() {
        rule.runOnUiThread { app.choosePages(PageLayout.Facing) }; rule.waitForIdle()
        rule.runOnUiThread { r.search("the", true) }; rule.waitUntil(20_000) { !r.searching }; val hit = r.hits.last { it.page == 10 }
        rule.runOnUiThread { r.goToHit(r.hits.indexOf(hit), true) }; rule.waitForIdle(); assertEquals(10, r.currentPage); assertTrue(10 in r.visible())
        val b = hit.match.rects.first(); val at = r.screenOf(10, (b.left + b.right) / 2, (b.top + b.bottom) / 2)
        rule.runOnUiThread { r.endSearch() }; rule.waitForIdle()
        rule.runOnUiThread { app.hold!!.hold(at) }; rule.waitUntil(10_000) { app.hold!!.active }; assertEquals("the", app.hold!!.words.lowercase()); assertEquals(10, app.hold!!.page)
    }
}
