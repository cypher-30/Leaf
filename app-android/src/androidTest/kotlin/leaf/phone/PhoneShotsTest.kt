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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.click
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
    init { MainActivity.skipSplash = true } // before the rule starts Leaf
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
                rule.useTool("Black out")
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
                waitFor("Open a PDF")
                rule.goToTab("Tools")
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

    /** The screens added after the design pass: Notes tab, Form answers, Accessibility, Form fields with its sheet, Measure, own stamp, Organise bars, Compare, workflow. */
    @Test fun newestScreensInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(rule.activity.cacheDir, "shots-report2.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        fun more(item: String) { rule.onNodeWithContentDescription("More").performClick(); val n = rule.onNodeWithText(item); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.open(report) }
                rule.waitUntil(20_000) { app.file?.reader != null && rule.onAllNodes(hasContentDescription("More")).fetchSemanticsNodes().isNotEmpty() }
                rule.runOnUiThread { app.edit("Adding", { it.addNotes(listOf(leaf.pdf.Note.Comment(0, 0x1E6BB8, leaf.pdf.PagePoint(0.5f, 0.5f), "Check the hive numbers"))) }) }
                rule.waitUntil(15_000) { app.busy == null }
                rule.onNodeWithContentDescription("Contents, pages and notes").performClick()
                rule.onNode(hasText("Notes") and hasClickAction()).performClick()
                waitFor("Check the hive numbers"); shot("notes-tab-$tag"); back()
                more("Form answers"); waitFor("no form to fill in"); shot("form-answers-none-$tag"); back()
                more("Accessibility check"); waitFor("checks.", 30_000); shot("access-check-$tag"); back()
                more("Form fields"); waitFor("Find fields to add"); shot("form-fields-$tag")
                rule.onNode(hasText("Add a field by hand") and hasClickAction()).performClick()
                waitFor("Tap the page where the new field goes"); shot("field-tool-$tag")
                val f = app.file!!
                val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
                rule.runOnUiThread { app.file!!.reader.goToPage(0, reduceMotion = true) }
                rule.waitForIdle()
                pages.performTouchInput { click(f.reader.screenOf(0, 0.5f, 0.85f)) }
                waitFor("Add a form field"); shot("field-sheet-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick()
                rule.onNodeWithContentDescription("Done editing").performClick(); rule.waitForIdle()
                more("Measure distance and area"); waitFor("Drag across the page to measure")
                pages.performTouchInput { swipe(f.reader.screenOf(0, 0.15f, 0.4f), f.reader.screenOf(0, 0.85f, 0.55f), 500) }
                rule.waitForIdle(); shot("measure-$tag")
                rule.useTool("Stamp"); waitFor("Choose a stamp"); shot("stamps-$tag")
                rule.onNode(hasText("Make your own…") and hasClickAction()).performClick(); waitFor("Make your own stamp")
                rule.onNode(hasContentDescription("Words on the stamp") and androidx.compose.ui.test.hasSetTextAction()).performTextInput("Checked by HR")
                rule.waitForIdle(); shot("stamp-maker-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.onNodeWithContentDescription("Done editing").performClick(); rule.waitForIdle()
                more("Organise pages"); waitFor("Tap pages to choose them"); shot("organise-none-$tag")
                rule.onNodeWithContentDescription("Page 2").performClick(); waitFor("1 of 11 pages chosen"); shot("organise-chosen-$tag")
                rule.onNode(hasText("More") and hasClickAction()).performClick(); waitFor("Save them as a new PDF"); shot("organise-more-$tag")
                rule.onNode(hasText("Close") and hasClickAction()).performClick()
                rule.runOnUiThread { app.organiseAdd = Uri.fromFile(File(rule.activity.cacheDir, "shots-report2.pdf")) }
                waitFor("Add pages from"); shot("organise-add-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.runOnUiThread { app.organiseReplacing = listOf(1); app.organiseAdd = Uri.fromFile(File(rule.activity.cacheDir, "shots-report2.pdf")) }
                waitFor("in where page 2 was"); shot("organise-replace-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.runOnUiThread { app.closeToHome(discard = true); app.openTool(Screen.Compare) }
                waitFor("Page 1 is set against page 1"); shot("compare-$tag")
                rule.runOnUiThread { app.backFromTool(); app.openTool(Screen.Batch) }
                waitFor("Does one thing to many PDFs")
                rule.onNode(hasText("Make a workflow…") and hasClickAction()).performClick(); waitFor("Steps, in order")
                rule.onNode(hasText("Make smaller") and hasClickAction()).performClick()
                rule.waitForIdle(); shot("workflow-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick()
                rule.runOnUiThread { app.backFromTool() }
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }
}
