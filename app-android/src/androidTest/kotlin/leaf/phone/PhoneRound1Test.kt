package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.ui.theme.DarkColors
import leaf.ui.theme.LightColors
import leaf.ui.theme.ThemeChoice
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Phone round 1 on the phone itself: Home, opening, reading, finding, contents, password, recent files and the look setting. */
@RunWith(AndroidJUnit4::class)
class PhoneRound1Test {
    init { MainActivity.skipSplash = true } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val testCtx = InstrumentationRegistry.getInstrumentation().context
    private val app get() = rule.activity.app

    private fun file(name: String): Uri = Uri.fromFile(File(rule.activity.cacheDir, name).also { f ->
        testCtx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
    })

    private fun waitFor(text: String, timeoutMs: Long = 10_000) = rule.waitUntil(timeoutMs) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Before fun clean() {
        rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.theme = ThemeChoice.System; app.closeToHome() }
    }

    @Test fun homeStartsEmptyWithOneClearAction() {
        rule.onNodeWithText("Open a PDF").assertIsDisplayed()
        rule.onNodeWithText("Files you open appear here", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Leaf works offline", substring = true).assertIsDisplayed()
    }

    @Test fun openingAFileShowsItsPagesAndRemembersIt() {
        rule.runOnUiThread { app.open(file("leaf-test-1-report.pdf")) }
        waitFor("Page 1 of 11")
        rule.onNodeWithText("leaf-test-1-report.pdf").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close this file and go back to Home").performClick()
        waitFor("Recent files")
        rule.onNodeWithText("leaf-test-1-report.pdf").assertIsDisplayed()
        rule.onNodeWithText("page 1 of 11", substring = true).assertIsDisplayed()
        rule.onNode(hasContentDescription("Remove leaf-test-1-report.pdf", substring = true)).performClick()
        waitFor("Files you open appear here")
        assertTrue(app.prefs.recents().isEmpty())
    }

    @Test fun goToAPageByNumberAndExplainAWrongOne() {
        rule.runOnUiThread { app.open(file("leaf-test-1-report.pdf")) }
        waitFor("Page 1 of 11")
        rule.onNodeWithText("Page 1 of 11").performClick()
        rule.onNodeWithContentDescription("Page number, 1 to 11").performTextInput("40")
        rule.onNodeWithText("Go").performClick()
        waitFor("There is no page 40. This file has pages 1 to 11.")
        rule.onNodeWithContentDescription("Page number, 1 to 11").performTextReplacement("7")
        rule.onNodeWithText("Go").performClick()
        waitFor("Page 7 of 11")
    }

    @Test fun findCountsEveryMatchLikeWindows() {
        rule.runOnUiThread { app.open(file("leaf-test-1-report.pdf")) }
        waitFor("Page 1 of 11")
        rule.onNodeWithContentDescription("Find words in this file").performClick()
        rule.onNode(hasContentDescription("Find words in this file") and androidx.compose.ui.test.hasSetTextAction()).performTextInput("colony")
        waitFor("of 30")
        rule.waitUntil(15_000) { !app.file!!.reader.searching }
        rule.onNodeWithText("on ", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Next match").performClick()
        assertEquals(1, app.file!!.reader.current)
        rule.onNodeWithContentDescription("List of matches").performClick()
        waitFor("Matches for")
    }

    @Test fun aScanSaysItsPagesArePictures() {
        rule.runOnUiThread { app.open(file("leaf-test-3-scan.pdf")) }
        waitFor("Page 1 of 6")
        rule.onNodeWithContentDescription("Find words in this file").performClick()
        rule.onNode(hasContentDescription("Find words in this file") and androidx.compose.ui.test.hasSetTextAction()).performTextInput("Hosepipes")
        waitFor("No matches for", 15_000)
        waitFor("6 pages are pictures of text", 15_000)
    }

    @Test fun contentsListJumpsToItsPage() {
        rule.runOnUiThread { app.open(file("leaf-test-1-report.pdf")) }
        waitFor("Page 1 of 11")
        rule.onNodeWithContentDescription("Contents, pages and notes").performClick()
        val outline = app.file!!.doc.view.outline()
        val target = outline.last { it.pageIndex != null && it.pageIndex!! > 0 }
        waitFor(target.title)
        rule.onNodeWithText(target.title).performClick()
        waitFor("Page ${target.pageIndex!! + 1} of 11")
    }

    @Test fun aFormWithoutContentsSaysSoPlainly() {
        rule.runOnUiThread { app.open(file("leaf-test-2-form.pdf")) }
        waitFor("Page 1 of")
        rule.onNodeWithContentDescription("Contents, pages and notes").performClick()
        waitFor("This file has no contents list.")
        rule.onNodeWithText("Pages").performClick()
        rule.onNodeWithContentDescription("Page 2").performClick()
        waitFor("Page 2 of")
    }

    @Test fun aLockedFileAsksForItsPassword() {
        val uri = file("leaf-test-11-password.pdf")
        rule.runOnUiThread { app.open(uri) }
        waitFor("This PDF needs a password")
        rule.onNodeWithContentDescription("Password").performTextInput("wrong")
        rule.onNodeWithText("Open").performClick()
        waitFor("That password does not open this file", 10_000)
        rule.runOnUiThread { app.open(uri, "leaf-open") }
        waitFor("Page 1 of 11")
    }

    @Test fun aDamagedFileExplainsItself() {
        val bad = File(rule.activity.cacheDir, "not-a-pdf.pdf").apply { writeText("hello") }
        rule.runOnUiThread { app.open(Uri.fromFile(bad)) }
        waitFor("Could not open this file")
        rule.onNodeWithText("is not a PDF Leaf can read", substring = true).assertIsDisplayed()
    }

    @Test fun theLookIsChosenInSettingsAndKept() {
        rule.goToTab("Settings")
        waitFor("Follows your phone")
        rule.onNodeWithContentDescription("Dark").performClick()
        waitFor("Always dark")
        assertEquals(ThemeChoice.Dark, app.prefs.theme)
        rule.goToTab("Files")
        waitFor("Open a PDF")
    }

    @Test fun theWindowColourMatchesTheTokens() {
        val ctx = rule.activity
        fun windowColour(night: Boolean): Int {
            val cfg = android.content.res.Configuration(ctx.resources.configuration)
            val mode = if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
            cfg.uiMode = (cfg.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            return ctx.createConfigurationContext(cfg).resources.getColor(R.color.leaf_window, null)
        }
        assertEquals(LightColors.bg.toArgbInt(), windowColour(false), "values/colors.xml leaf_window must equal the bg token")
        val dark = windowColour(true)
        assertEquals(DarkColors.bg.toArgbInt(), dark, "values-night/colors.xml leaf_window must equal the dark bg token")
    }

    private fun androidx.compose.ui.graphics.Color.toArgbInt() = toArgb()
}
