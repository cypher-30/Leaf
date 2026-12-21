package leaf.phone

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.ui.theme.ThemeChoice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Light and dark pictures of the round-3 states inside the reader, which `am start` cannot reach: the Black out controls, its question,
 * the longer More menu, the read-aloud bar and the New blank PDF dialog. Saved in Leaf's files under `shots/` and pulled with
 * `adb shell run-as dev.leaf.app`; checked by eye for the system bars (no grey band) and readable text.
 */
@RunWith(AndroidJUnit4::class)
class PhoneShotsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.app
    private val testCtx = InstrumentationRegistry.getInstrumentation().context

    private fun waitFor(text: String, timeoutMs: Long = 20_000) = rule.waitUntil(timeoutMs) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    /** Saves the screen into Downloads/LeafShots (kept after the test app is removed; pulled with adb from /sdcard/Download/LeafShots). */
    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(600)
        val b: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val cr = rule.activity.contentResolver
        val uri = cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "$name.png")
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/LeafShots")
        }) ?: return
        cr.openOutputStream(uri)!!.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun roundThreeStatesInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(rule.activity.cacheDir, "shots-report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.open(report) }
                waitFor("Page 1 of 11")
                rule.onNodeWithContentDescription("More").performClick()
                shot("more-menu-$tag")
                rule.onNodeWithText("Read aloud from this page").performClick()
                rule.waitUntil(20_000) { rule.onAllNodes(hasText("aloud", substring = true)).fetchSemanticsNodes().isNotEmpty() }
                shot("read-aloud-$tag")
                runCatching { rule.onNodeWithContentDescription("Stop reading aloud").performClick() }
                runCatching { rule.onNode(hasContentDescription("Close") and hasClickAction()).performClick() }

                rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
                waitFor("Editing")
                rule.onNode(hasText("Black out") and hasClickAction()).performScrollTo().performClick()
                waitFor("No areas chosen yet")
                val f = app.file!!
                val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
                pages.performTouchInput { swipe(f.reader.screenOf(0, 0.2f, 0.3f), f.reader.screenOf(0, 0.8f, 0.36f), 500) }
                waitFor("1 area chosen")
                shot("black-out-chosen-$tag")
                rule.onNode(hasText("Black out…") and hasClickAction()).performClick()
                waitFor("Black out 1 area?")
                shot("black-out-question-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick()
                rule.onNode(hasText("Take the last back") and hasClickAction()).performClick()
                rule.runOnUiThread { app.closeToHome(discard = true) }
                waitFor("Tools: merge, split and more")
                rule.onNodeWithText("Tools: merge, split and more").performClick()
                rule.onNodeWithText("New blank PDF").performScrollTo().performClick()
                waitFor("US Letter")
                shot("blank-pdf-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick()
                rule.runOnUiThread { app.screen = Screen.Home }
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    @Test fun fileToolPagesInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(rule.activity.cacheDir, "shots-report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        val pages = listOf("Edit the contents list" to "contents-edit", "Links in this file" to "links", "Pictures on this page" to "pictures",
            "Change colours" to "colours", "Pages per sheet and booklets" to "sheets", "Put another PDF on the pages" to "overlay", "Files inside this PDF" to "files-inside")
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.open(report) }
                rule.waitUntil(20_000) { app.file?.reader != null && rule.onAllNodes(hasContentDescription("More")).fetchSemanticsNodes().isNotEmpty() } // reopening keeps the page it was on
                rule.runOnUiThread { app.file!!.reader.goToPage(2, reduceMotion = true) } // page 3 has a picture
                waitFor("Page 3 of 11")
                for ((item, name) in pages) {
                    rule.onNodeWithContentDescription("More").performClick()
                    val n = rule.onNodeWithText(item); runCatching { n.performScrollTo() }; n.performClick()
                    rule.waitUntil(20_000) { rule.onAllNodes(hasText("Looking for", substring = true) or hasText("Reading the", substring = true)).fetchSemanticsNodes().isEmpty() }
                    if (name == "pictures") rule.waitUntil(20_000) { rule.onAllNodes(hasContentDescription("Picture 1")).fetchSemanticsNodes().isNotEmpty() } // its small picture
                    shot("$name-$tag")
                    rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
                    rule.waitForIdle()
                }
                rule.runOnUiThread { app.closeToHome(discard = true) }
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }
}
