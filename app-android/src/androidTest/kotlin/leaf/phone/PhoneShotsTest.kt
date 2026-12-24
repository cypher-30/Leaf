package leaf.phone

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.app
    private val testCtx = InstrumentationRegistry.getInstrumentation().context

    /** Nothing remembered from the test before: Leaf opens a recent file on the page it was left on. */
    @org.junit.Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) } }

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
        val report = Uri.fromFile(File(testDir(rule.activity), "shots-report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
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
        val report = Uri.fromFile(File(testDir(rule.activity), "shots-report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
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

    /** Moving a picture, dark pages, and the newest choices in Convert, Merge, Split and Batch. */
    @Test fun movingAndNewToolsInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(testDir(rule.activity), "Report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        val form = Uri.fromFile(File(testDir(rule.activity), "Application.pdf").also { f -> testCtx.assets.open("leaf-test-2-form.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        val page = File(testDir(rule.activity), "Notes.html").also { it.writeText("<h1>Notes</h1><p>Some words</p>") }
        val png = java.io.ByteArrayOutputStream().also { o -> val b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.rgb(200, 120, 40)); b.compress(Bitmap.CompressFormat.PNG, 100, o) }.toByteArray()
        fun tap(t: String) { val n = rule.onNode(hasText(t) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
        fun see(t: String) { runCatching { rule.onNodeWithText(t).performScrollTo() }; rule.waitForIdle() }
        fun idle() { rule.waitUntil(20_000) { app.busy == null }; rule.waitForIdle() }
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.choosePages(leaf.pdf.PageLayout.Continuous); app.chooseDarkPages(true); app.open(report) }; rule.waitUntil(20_000) { app.file != null }; waitFor("of 11")
                rule.runOnUiThread { app.file!!.reader.goToPage(2, reduceMotion = true) }; rule.waitUntil(20_000) { app.file!!.reader.upToDate(2) }; shot("new-darkpage-$tag")
                rule.runOnUiThread { app.chooseDarkPages(false); app.edit("Adding", { it.addNotes(listOf(leaf.pdf.Note.Picture(2, leaf.pdf.PageRect(0.3f, 0.4f, 0.7f, 0.4f + 0.4f * 595f / 842f * 2f / 3f), png, "Picture"))) }) }; idle()
                rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick(); rule.waitUntil(20_000) { app.file!!.reader.upToDate(2) }
                rule.runOnUiThread { app.move!!.start(app.file!!.doc.view.notes(2).first { it.kind == leaf.pdf.NoteKind.Picture }) }; shot("new-move-$tag")
                rule.runOnUiThread { app.move!!.cancel() }; rule.waitForIdle(); rule.onNodeWithContentDescription("Done editing").performClick(); rule.waitForIdle(); rule.moreItem("Form fields"); tap("Add a field by hand")
                rule.onNode(hasContentDescription("Pinch to zoom", substring = true)).performTouchInput { click(app.file!!.reader.screenOf(2, 0.2f, 0.7f)) }; waitFor("Add a form field"); tap("Round buttons"); shot("new-field-$tag"); rule.tapInDialog("Cancel")
                rule.onNodeWithContentDescription("Done editing").performClick(); rule.waitForIdle(); rule.moreItem("Voice and speed"); Thread.sleep(1500); shot("new-voice-$tag"); tap("Done")
                rule.runOnUiThread { app.move!!.cancel(); app.closeToHome(discard = true); app.mergeState = null; app.splitState = null; app.openTool(Screen.Convert) }; rule.waitForIdle()
                tap("Text or web page to PDF"); rule.runOnUiThread { app.convertFrom = Uri.fromFile(page) }; waitFor("Notes.html"); see("US Letter"); shot("new-convert-$tag")
                rule.runOnUiThread { app.backFromTool(); app.openTool(Screen.Merge) }; rule.waitUntil(5_000) { app.mergeState != null }
                rule.runOnUiThread { app.mergeState!!.add(listOf(report, form), app.scope) }; rule.waitUntil(20_000) { app.mergeState!!.entries.size == 2 }; see("Make form answers part of the page"); shot("new-merge-$tag")
                rule.runOnUiThread { app.backFromTool(); app.openTool(Screen.Split) }; rule.waitUntil(5_000) { app.splitState != null }
                rule.runOnUiThread { app.splitState!!.input = "4"; app.splitState!!.choose(report) }; waitFor("11 pages"); tap("Use my own pattern"); see("Use my own pattern"); shot("new-split-$tag")
                rule.runOnUiThread { app.backFromTool(); app.openTool(Screen.Batch) }; rule.waitForIdle(); tap("Reference numbers"); shot("new-batch-$tag")
                rule.runOnUiThread { app.backFromTool(); app.screen = Screen.Home }; rule.waitForIdle()
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before); app.chooseDarkPages(false) } }
    }

    /** Several open files: the number by the name, the list, and Open now on Home. */
    @Test fun openFilesInLightAndDark() {
        val before = app.theme
        fun made(name: String, from: String) = Uri.fromFile(File(testDir(rule.activity), name).also { f -> testCtx.assets.open(from).use { i -> f.outputStream().use { i.copyTo(it) } } })
        val list = listOf(made("Letter scan.pdf", "leaf-test-3-scan.pdf") to "Letter scan.pdf", made("Application.pdf", "leaf-test-2-form.pdf") to "Application.pdf", made("Field guide.pdf", "leaf-test-1-report.pdf") to "Field guide.pdf")
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme) }
                for ((u, n) in list) {
                    rule.runOnUiThread { app.open(u) }; rule.waitUntil(20_000) { app.file?.name == n }; rule.waitForIdle()
                    if (n == "Application.pdf") { rule.runOnUiThread { app.edit("Turning", { it.rotatePage(1, 90) }) }; rule.waitUntil(20_000) { app.busy == null } }
                }
                rule.waitUntil(20_000) { app.file!!.reader.pageImage(0) != null }; shot("files-reader-$tag")
                rule.onNode(hasText("Field guide.pdf") and hasClickAction()).performClick(); waitFor("Each file keeps"); shot("files-list-$tag")
                rule.onNode(hasText("Close") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.runOnUiThread { app.closeToHome(discard = true) }; waitFor("Open now"); shot("files-home-$tag")
                while (app.parked.isNotEmpty()) { val p = app.parked.first(); rule.runOnUiThread { app.show(p) }; rule.waitUntil(20_000) { app.file === p }; rule.runOnUiThread { app.closeToHome(discard = true) }; rule.waitForIdle() }
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    /** How pages are shown: the choices, one at a time, side by side, a book and full screen. */
    @Test fun pageLayoutsInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(testDir(rule.activity), "Report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.open(report) }; waitFor("of 11")
                for ((l, name) in listOf(leaf.pdf.PageLayout.Single to "one", leaf.pdf.PageLayout.FacingContinuous to "two", leaf.pdf.PageLayout.Facing to "book")) {
                    rule.runOnUiThread { app.choosePages(l) }; rule.waitForIdle(); rule.runOnUiThread { app.file!!.reader.goToPage(2, reduceMotion = true) }
                    rule.waitUntil(20_000) { app.file!!.reader.let { r -> r.visible().all { r.pageImage(it) != null } } }; shot("layout-$name-$tag")
                }
                rule.moreItem("How pages are shown"); shot("layout-choices-$tag"); rule.onNode(hasText("Done") and hasClickAction()).performClick()
                rule.runOnUiThread { app.choosePages(leaf.pdf.PageLayout.Continuous); app.fullScreen = true }; Thread.sleep(800); shot("layout-full-$tag")
                rule.runOnUiThread { app.closeToHome(discard = true) }; rule.waitForIdle()
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    /** Press and hold: picked words with their bar, and the page's menu. */
    @Test fun pressAndHoldInLightAndDark() {
        val before = app.theme
        val form = Uri.fromFile(File(testDir(rule.activity), "Application.pdf").also { f -> testCtx.assets.open("leaf-test-2-form.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.open(form) }; waitFor("Page 1 of 2")
                val c = app.file!!.doc.view.chars(0); val b = c.boxes[String(CharArray(c.count) { c.codes[it].toChar() }).indexOf("Allotment") + 4]
                val at = app.file!!.reader.screenOf(0, (b.left + b.right) / 2, (b.top + b.bottom) / 2)
                rule.runOnUiThread { app.hold!!.hold(at) }; rule.waitUntil(10_000) { app.hold!!.active }; rule.runOnUiThread { app.hold!!.release() }
                shot("hold-words-$tag")
                rule.runOnUiThread { app.hold!!.clear(); app.hold!!.menu = PageSpot(0, 0.5f to 0.5f) }; waitFor("Comment here"); shot("hold-page-$tag")
                rule.runOnUiThread { app.hold!!.menu = null; app.closeToHome(discard = true) }; rule.waitForIdle()
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    /** Read words in an area: the tool, what a scan gave, and the languages. */
    @Test fun readWordsInLightAndDark() {
        val before = app.theme
        val scan = Uri.fromFile(File(testDir(rule.activity), "Letter scan.pdf").also { f -> testCtx.assets.open("leaf-test-3-scan.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.open(scan) }; waitFor("Page 1 of 6")
                rule.moreItem("Read words in an area"); shot("words-tool-$tag")
                rule.runOnUiThread { app.words!!.read(0, leaf.pdf.PageRect(0.05f, 0.05f, 0.95f, 0.35f)) }; waitFor("Language:", 60_000); shot("words-found-$tag")
                rule.onNode(hasText("Language:", substring = true) and hasClickAction()).performClick(); waitFor("English"); shot("words-language-$tag")
                rule.runOnUiThread { app.words!!.close(); app.closeToHome(discard = true) }; rule.waitForIdle()
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    /** Search for a tool: the Tools tab empty, with results and with none, and the More sheet with results. */
    @Test fun toolSearchInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(testDir(rule.activity), "shots-report.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
        fun type(q: String) { rule.onNode(hasContentDescription("What do you want to do?") and androidx.compose.ui.test.hasSetTextAction()).performTextInput(q); rule.waitForIdle() }
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme); app.screen = Screen.Home }; rule.waitForIdle()
                rule.goToTab("Tools"); shot("tools-$tag")
                type("sign"); shot("search-tools-$tag")
                rule.onNodeWithContentDescription("Empty the search").performClick(); type("zebra"); shot("search-none-$tag")
                rule.onNodeWithContentDescription("Empty the search").performClick()
                rule.runOnUiThread { app.open(report) }; waitFor("Page 1 of 11")
                rule.onNodeWithContentDescription("More").performClick(); type("page 7"); shot("search-page-$tag")
                rule.onNodeWithContentDescription("Empty the search").performClick(); type("pictures"); shot("search-more-$tag")
                rule.runOnUiThread { app.closeToHome(discard = true) }; rule.waitForIdle()
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    /** Check signatures (a signed file and one without), the message when a file will not open, and Repair chosen, done and unable. */
    @Test fun signaturesAndRepairInLightAndDark() {
        val before = app.theme
        fun made(name: String, change: (ByteArray) -> ByteArray = { it }, from: String = "leaf-test-1-report.pdf") =
            Uri.fromFile(File(testDir(rule.activity), name).also { f -> f.writeBytes(change(testCtx.assets.open(from).use { it.readBytes() })) })
        val signed = made("Agreement.pdf", from = "leaf-test-6-signed.pdf")
        val changed = made("Changed agreement.pdf", { b -> b.also { it[12] = (it[12] + 1).toByte() } }, "leaf-test-6-signed.pdf")
        val damaged = made("Damaged report.pdf", { b -> String(b, Charsets.ISO_8859_1).replace(Regex("startxref\\s+\\d+"), "startxref\n999999").toByteArray(Charsets.ISO_8859_1) })
        val junk = made("Broken.pdf", { "nothing to read here".toByteArray() })
        try {
            for (theme in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
                val tag = theme.name.lowercase()
                rule.runOnUiThread { app.chooseTheme(theme) }
                for ((uri, name) in listOf(signed to "signature-good", changed to "signature-bad")) {
                    rule.runOnUiThread { app.open(uri) }; waitFor("Page 1 of 11")
                    rule.moreItem("Check signatures"); waitFor(if (uri == signed) "matches the file" else "cannot be trusted")
                    shot("$name-$tag")
                    rule.runOnUiThread { app.closeToHome(discard = true) }; waitFor("Open a PDF")
                }
                rule.runOnUiThread { app.open(junk) }; waitFor("Try to repair it"); shot("will-not-open-$tag")
                rule.onNode(hasText("Try to repair it") and hasClickAction()).performClick(); waitFor("Broken.pdf")
                rule.onNode(hasText("Make a repaired copy") and hasClickAction()).performClick(); waitFor("Could not finish"); shot("repair-cannot-$tag")
                rule.runOnUiThread { app.repairState!!.job.reset(); app.repairState!!.choose(damaged) }; waitFor("Damaged report.pdf"); shot("repair-chosen-$tag")
                rule.onNode(hasText("Make a repaired copy") and hasClickAction()).performClick(); waitFor("Rebuilt"); shot("repair-done-$tag")
                rule.runOnUiThread { app.repairState!!.clear(); app.screen = Screen.Home }
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }

    /** The screens added after the design pass: Notes tab, Form answers, Accessibility, Form fields with its sheet, Measure, own stamp, Organise bars, Compare, workflow. */
    @Test fun newestScreensInLightAndDark() {
        val before = app.theme
        val report = Uri.fromFile(File(testDir(rule.activity), "shots-report2.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } })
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
                rule.runOnUiThread { app.organiseAdd = Uri.fromFile(File(testDir(rule.activity), "shots-report2.pdf")) }
                waitFor("Add pages from"); shot("organise-add-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.runOnUiThread { app.organiseReplacing = listOf(1); app.organiseAdd = Uri.fromFile(File(testDir(rule.activity), "shots-report2.pdf")) }
                waitFor("in where page 2 was"); shot("organise-replace-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick(); rule.waitForIdle()
                rule.runOnUiThread { app.closeToHome(discard = true); app.openTool(Screen.Compare) }
                waitFor("Page 1 is set against page 1"); shot("compare-$tag")
                rule.runOnUiThread { app.backFromTool(); app.openTool(Screen.Batch) }
                waitFor("Does one thing to many PDFs")
                rule.onNode(hasText("Make a workflow…") and hasClickAction()).performScrollTo().performClick(); waitFor("Steps, in order")
                rule.onNode(hasText("Make smaller") and hasClickAction()).performClick()
                rule.waitForIdle(); shot("workflow-$tag")
                rule.onNode(hasText("Cancel") and hasClickAction()).performClick()
                rule.runOnUiThread { app.backFromTool() }
            }
        } finally { rule.runOnUiThread { app.chooseTheme(before) } }
    }
}
