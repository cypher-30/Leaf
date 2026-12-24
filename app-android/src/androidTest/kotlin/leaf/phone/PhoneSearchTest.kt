package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Search for a tool (F074): on the Tools tab and in an open file's More sheet. */
@RunWith(AndroidJUnit4::class)
class PhoneSearchTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }
    private fun type(q: String) { rule.onNode(hasContentDescription("What do you want to do?") and hasSetTextAction()).performTextReplacement(q); rule.waitForIdle() }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private val report by lazy { Uri.fromFile(File(testDir(rule.activity), "find-report.pdf").also { o -> inst.context.assets.open("leaf-test-1-report.pdf").use { i -> o.outputStream().use { i.copyTo(it) } } }) }
    private fun openReport() { rule.runOnUiThread { app.open(report) }; waitFor("Page 1 of 11") }
    private fun more() { rule.onNode(hasContentDescription("More") and hasClickAction()).performClick(); rule.waitForIdle() }

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) } }

    @Test fun theToolsTabFindsAToolByWhatPeopleCallIt() {
        rule.goToTab("Tools")
        type("combine"); assertTrue(shows("Merge files")); assertTrue(!shows("Split a file"))
        type("zzz"); assertTrue(shows("Leaf has nothing called"))
        rule.onNode(hasContentDescription("Empty the search")).performClick(); rule.waitForIdle(); assertTrue(shows("Split a file"))
        type("shrink"); tap("Make a file smaller"); waitFor("Makes a smaller copy")
    }

    @Test fun somethingInsideAFileAsksForTheFileThenStarts() {
        rule.goToTab("Tools"); type("redact")
        assertTrue(shows("You choose the PDF first"))
        rule.runOnUiThread { app.openFor("Black out", report) } // as the file picker does once a file is chosen
        waitFor("No areas chosen yet"); assertEquals(null, app.wanted)
    }

    @Test fun theMoreSheetFindsEditingToolsPagesAndWholeFileTools() {
        openReport()
        more(); type("autograph"); tap("Sign"); waitFor("Draw"); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.runOnUiThread { app.closeToHome(discard = true) }; rule.waitForIdle(); openReport()
        more(); type("page 7"); tap("Go to page 7"); waitFor("Page 7 of 11")
        more(); type("page 70"); assertTrue(!shows("Go to page 70"))
        type("combine"); tap("Merge files"); waitFor("Joins PDFs into one new file")
    }

    @Test fun everythingTheSearchListsCanBeStarted() {
        openReport()
        val can = app.readerActions!!()
        assertEquals(emptyList(), fileThings.map { it.label }.filter { it !in can.map { x -> x.label } } - "Share this file") // a file with a plain address cannot be shared
        // and everything in the reader can be found, except what is only there at times or is already found another way
        assertEquals(emptyList(), can.map { it.label }.filter { l -> fileThings.none { it.label == l } } - setOf("Settings", "Save", "Stop reading aloud"))
    }
}
