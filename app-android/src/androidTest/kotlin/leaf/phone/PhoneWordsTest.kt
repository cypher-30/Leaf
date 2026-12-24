package leaf.phone

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Read words in an area (F063). */
@RunWith(AndroidJUnit4::class)
class PhoneWordsTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!
    private val words get() = f.let { app.words!! }
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(40_000) { shows(text) }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun open(name: String) {
        val x = File(testDir(rule.activity), "words-$name").also { o -> inst.context.assets.open(name).use { i -> o.outputStream().use { i.copyTo(it) } } }
        rule.runOnUiThread { app.open(Uri.fromFile(x)) }; rule.waitUntil(20_000) { app.file != null && app.opening == null }; rule.waitForIdle()
        rule.moreItem("Read words in an area"); assertTrue(shows("Drag a box over the words"))
    }
    private fun at(x: Float, y: Float): Offset = f.reader.screenOf(0, x, y)
    private fun drag(l: Float, t: Float, r: Float, b: Float) {
        val from = at(l, t); val to = at(r, b)
        rule.onNode(hasContentDescription("Pinch to zoom", substring = true)).performTouchInput { swipe(from, to, 400) }
        rule.waitUntil(40_000) { words.open && !words.reading }; rule.waitForIdle()
    }

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) } }

    @Test fun aPageWithWordsGivesThemWithoutReadingAPicture() {
        open("leaf-test-2-form.pdf"); drag(0.03f, 0.02f, 0.97f, 0.16f)
        val w = words.found!!; assertFalse(w.fromPicture); assertTrue("Greenway Allotment Society" in w.words, w.words); assertFalse(shows("Language:"))
        tap("Copy"); waitFor("Copied"); assertFalse(words.open); assertFalse(f.dirty)
    }

    @Test fun aScanIsReadAndTheLanguageIsKept() {
        open("leaf-test-3-scan.pdf"); drag(0.05f, 0.05f, 0.95f, 0.5f)
        val w = words.found!!; assertTrue(w.fromPicture); assertTrue(w.words.length > 40, w.words); assertTrue("Millbrook" in w.words, w.words)
        assertTrue(shows("some letters can be wrong")); tap("Language: English")
        val other = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size; assertTrue(other > 3)
        rule.runOnUiThread { words.again("fra") }; rule.waitUntil(40_000) { !words.reading }
        assertEquals("fra", app.prefs.ocrLanguage); assertTrue("Millbrook" in words.found!!.words, words.found!!.words)
    }

    @Test fun anEmptyAreaAndAFileThatMayNotBeCopiedSaySo() {
        open("leaf-test-3-scan.pdf"); drag(0.02f, 0.93f, 0.2f, 0.97f); assertTrue(shows("found no words there"))
        rule.runOnUiThread { words.close(); app.closeToHome(discard = true) }; rule.waitForIdle()
        open("leaf-test-5-limited.pdf"); drag(0.05f, 0.05f, 0.95f, 0.4f)
        assertTrue(shows("turned off copying")); assertEquals(null, words.found)
    }
}
