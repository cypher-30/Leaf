package leaf.phone

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import leaf.pdf.PageMarkKind
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Phone round 3: the Tools list, Merge, Split, Make smaller, Scan to text, Organise pages and the file tools in the reader's More menu.
 * Android's own file screens (picker, Save as, folder) cannot be driven from a test: files are handed in by address, and results are
 * written to a Downloads entry the test makes, as a file chosen with "Save as" would be.
 */
@RunWith(AndroidJUnit4::class)
class PhoneRound3Test {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val testCtx = InstrumentationRegistry.getInstrumentation().context
    private val app get() = rule.activity.app
    private val made = ArrayList<Uri>()

    private fun file(name: String): Uri = Uri.fromFile(File(testDir(rule.activity), "r3-$name").also { f ->
        testCtx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
    })

    /** A new empty entry in Downloads, like the address "Save as" hands back. */
    private fun newDownload(name: String): Uri {
        val cr = rule.activity.contentResolver
        return cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "leaf-r3-${System.currentTimeMillis()}-$name")
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/LeafTest")
        })!!.also { made += it }
    }

    private fun pagesAt(uri: Uri): Int = rule.activity.contentResolver.openInputStream(uri)!!.use { PDDocument.load(it).use { d -> d.numberOfPages } }

    private fun waitFor(text: String, timeoutMs: Long = 20_000) = rule.waitUntil(timeoutMs) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun idle() { rule.waitUntil(20_000) { app.busy == null }; rule.waitForIdle() }
    /** Taps the item with exactly [text] (for example in the More menu, which scrolls once it is long). */
    private fun pick(text: String) { val n = rule.onNodeWithText(text); runCatching { n.performScrollTo() }; n.performClick() }

    /** Taps the button with [text], scrolling to it first when it sits in a scrolling part of the screen. */
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick() }

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true); app.mergeState = null; app.splitState = null } }
    @After fun removeMade() { made.forEach { runCatching { rule.activity.contentResolver.delete(it, null, null) } } }

    private fun openReport() {
        rule.runOnUiThread { app.open(file("leaf-test-1-report.pdf")) }
        waitFor("Page 1 of 11")
    }

    @Test fun homeOpensToolsWithEveryWholeFileTool() {
        rule.goToTab("Tools")
        for (t in listOf("Merge files", "Split a file", "Make a file smaller", "Scan to text", "Convert", "Passwords", "Batch")) rule.onNodeWithText(t).performScrollTo()
        tap("Split a file")
        waitFor("Makes several smaller PDFs from one")
        rule.onNodeWithContentDescription("Back").performClick()
        waitFor("Each tool makes a new file")
    }

    @Test fun mergeJoinsTwoFilesInTheChosenOrder() {
        rule.runOnUiThread { app.openTool(Screen.Merge) }
        waitFor("Joins PDFs into one new file")
        val s = app.mergeState!!
        rule.runOnUiThread { s.add(listOf(file("leaf-test-2-form.pdf"), file("leaf-test-1-report.pdf")), app.scope) }
        rule.waitUntil(20_000) { s.entries.size == 2 && s.adding == 0 }
        rule.runOnUiThread { s.entries[1].range = "1-3" }
        waitFor("3 of 11 pages")
        rule.runOnUiThread { s.entries[1].range = "40" }
        waitFor("Check the pages of the file marked in red")
        rule.runOnUiThread { s.entries[1].range = "1-3" }
        val target = newDownload("merged.pdf")
        rule.runOnUiThread { s.merge(target) }
        waitFor("Merged 2 files")
        assertEquals(2 + 3, pagesAt(target), "both pages of the form, then pages 1-3 of the report")
    }

    @Test fun splitShowsWhatItWillMakeBeforeAnythingIsWritten() {
        rule.runOnUiThread { app.openTool(Screen.Split) }
        val s = app.splitState ?: run { rule.waitUntil(5_000) { app.splitState != null }; app.splitState!! }
        rule.runOnUiThread { s.choose(file("leaf-test-1-report.pdf")) }
        waitFor("11 pages")
        rule.onNode(hasText("Every few pages") and hasClickAction()).performClick()
        rule.onNode(hasContentDescription("Pages in each file, for example 5")).performTextReplacement("4")
        waitFor("What Leaf will make: 3 files")
        tap("At bookmarks")
        waitFor("What Leaf will make:")
        tap("By file size")
        rule.onNode(hasText("Split and choose a folder…") and isEnabled()).assertExists()
    }

    @Test fun makeSmallerRedrawsTheScanAndOffersToSaveIt() {
        rule.runOnUiThread { app.open(file("leaf-test-3-scan.pdf")) }
        waitFor("Page 1 of 6")
        rule.runOnUiThread { app.openTool(Screen.Compress) }
        tap("Use r3-leaf-test-3-scan.pdf")
        waitFor("pictures take")
        tap("Strong")
        tap("Make it smaller")
        waitFor("% smaller)", 60_000)
        rule.onNode(hasText("Save it…") and hasClickAction()).assertExists()
    }

    @Test fun organiseTurnsAndDeletesPagesAndUndoBringsThemBack() {
        openReport()
        rule.onNodeWithContentDescription("More").performClick()
        pick("Organise pages")
        waitFor("Tap pages to choose them")
        rule.onNodeWithContentDescription("Page 2").performClick()
        waitFor("1 of 11 pages chosen")
        val before = app.file!!.doc.view.pageSize(1)
        tap("Turn right")
        idle()
        val after = app.file!!.doc.view.pageSize(1)
        assertEquals(before.widthPt, after.heightPt, 1f, "page 2 is turned on its side")
        tap("Delete")
        rule.onNode(hasText("Delete") and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        idle()
        assertEquals(10, app.file!!.doc.view.pageCount)
        waitFor("Tap pages to choose them. 10 pages")
        rule.onNodeWithContentDescription("Undo").performClick()
        idle()
        assertEquals(11, app.file!!.doc.view.pageCount)
        rule.onNodeWithContentDescription("Back to reading").performClick()
        waitFor("Page")
        assertEquals(11, app.file!!.reader.pageCount, "the reader lays out the pages again after Organise")
    }

    @Test fun aWatermarkAndPageNumbersGoOnTheOpenFileAndComeOff() {
        openReport()
        rule.onNodeWithContentDescription("More").performClick()
        pick("Watermark, header and page numbers")
        waitFor("Across the page at a slant")
        tap("Put it on the pages")
        idle()
        assertTrue(app.file!!.doc.pageMarks().count(PageMarkKind.Watermark) > 0, "the watermark is on")
        rule.onNode(hasText("Page numbers") and hasClickAction()).performClick()
        tap("Put it on the pages")
        idle()
        assertTrue(app.file!!.doc.pageMarks().count(PageMarkKind.Numbers) > 0, "the numbers are on")
        rule.onNode(hasText("Take marks off") and hasClickAction()).performClick()
        tap("Take Leaf's marks off")
        idle()
        assertEquals(0, app.file!!.doc.pageMarks().count(PageMarkKind.Watermark))
    }

    @Test fun documentDetailsAreChangedAsOneStep() {
        openReport()
        rule.onNodeWithContentDescription("More").performClick()
        pick("Document details")
        waitFor("About the file")
        rule.onNode(hasContentDescription("Title")).performTextReplacement("Changed on the phone")
        tap("Change the details")
        idle()
        assertEquals("Changed on the phone", app.file!!.doc.properties().title)
        assertTrue(app.file!!.dirty)
    }

    @Test fun hiddenDetailsAreFoundAndTakenOut() {
        rule.runOnUiThread { app.open(file("leaf-test-4-hidden.pdf")) }
        waitFor("Page 1 of")
        rule.onNodeWithContentDescription("More").performClick()
        pick("Remove hidden details")
        waitFor("Scripts that run by themselves")
        tap("Remove what is ticked")
        idle()
        val left = app.file!!.doc.sanitiseSurvey()
        assertEquals(0, left.count(leaf.pdf.SanitiseItem.Scripts), "scripts gone")
        assertEquals(0, left.count(leaf.pdf.SanitiseItem.Attachments), "attached file gone")
    }

    @Test fun blackOutMakesACopyWhereTheWordsAreGone() {
        openReport()
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        waitFor("Editing")
        rule.useTool("Black out")
        waitFor("No areas chosen yet")
        val f = app.file!!
        val run = f.doc.view.textRuns(0).first { it.text.length > 4 }
        val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
        pages.performTouchInput { swipe(f.reader.screenOf(0, run.rect.left - 0.01f, run.rect.top - 0.005f), f.reader.screenOf(0, run.rect.right + 0.01f, run.rect.bottom + 0.005f), 500) }
        waitFor("1 area chosen")
        tap("Black out…")
        waitFor("Black out 1 area?")
        rule.onNode(hasText("Keep the rest of those pages searchable") and hasClickAction()).performClick() // off: faster here
        rule.onNode(hasText("Black out") and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        waitFor("Blacked out 1 area on 1 page", 60_000)
        rule.onNode(hasText("Save it…") and hasClickAction()).assertExists()
        assertTrue(f.doc.view.text(0).contains(run.text), "the open file still shows everything")
    }

    @Test fun readAloudStartsOnThisPageAndStops() {
        openReport()
        rule.onNodeWithContentDescription("More").performClick()
        pick("Read aloud from this page")
        rule.waitUntil(20_000) {
            rule.onAllNodes(hasText("Reading page 1 aloud")).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodes(hasText("Could not read aloud")).fetchSemanticsNodes().isNotEmpty()
        }
        if (rule.onAllNodes(hasText("Reading page 1 aloud")).fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithContentDescription("Stop reading aloud").performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("Reading page 1 aloud")).fetchSemanticsNodes().isEmpty() }
        } // a phone without a voice says so plainly instead (checked by the text above)
    }

    @Test fun aDraggedAreaBecomesALinkToAPageAndCanBeDeleted() {
        openReport()
        val f = app.file!!
        val before = f.doc.linkSpots().size
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        waitFor("Editing")
        rule.useTool("Link")
        val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
        pages.performTouchInput { swipe(f.reader.screenOf(0, 0.3f, 0.6f), f.reader.screenOf(0, 0.7f, 0.65f), 500) }
        waitFor("Make a link")
        tap("A page in this file")
        rule.onNode(hasText("Page, 1 to 11") and androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("11")
        tap("Make the link")
        rule.waitUntil(15_000) { f.doc.linkSpots().size == before + 1 }
        val made = f.doc.linkSpots().first { it.page == 0 && it.destPage == 10 }
        assertTrue(made.rect.left in 0.28f..0.32f, "the link covers the dragged area")
        rule.onNodeWithContentDescription("Done editing").performClick()
        rule.onNodeWithContentDescription("More").performClick()
        pick("Links in this file")
        waitFor("On page 1")
        rule.onNodeWithContentDescription("Delete the link on page 1 that goes to page 11").performScrollTo().performClick()
        rule.onNode(hasText("Delete") and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        rule.waitUntil(15_000) { f.doc.linkSpots().size == before }
    }

    @Test fun anEntryIsAddedToTheContentsListAndPutInTheFile() {
        openReport()
        val f = app.file!!
        val before = leaf.pdf.OutlineEdit.count(f.doc.view.outline())
        rule.onNodeWithContentDescription("More").performClick()
        pick("Edit the contents list")
        waitFor("Add page 1")
        tap("Add page 1")
        waitFor("Add an entry")
        rule.onNode(hasText("Name, for example Chapter 2") and androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("Cover page")
        rule.onNode(hasText("Add") and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        waitFor("Cover page")
        tap("Put it in the file")
        rule.waitUntil(15_000) { leaf.pdf.OutlineEdit.count(f.doc.view.outline()) == before + 1 }
        // the file is marked unsaved on the main thread just after the edit lands
        assertTrue(runCatching { rule.waitUntil(5_000) { f.dirty } }.isSuccess, "the change waits for Save")
        rule.runOnUiThread { app.undo() }
        rule.waitUntil(15_000) { leaf.pdf.OutlineEdit.count(f.doc.view.outline()) == before }
    }

    @Test fun eraseTakesWordsOutOfThePageAndUndoBringsThemBack() {
        openReport()
        val f = app.file!!
        val run = f.doc.view.textRuns(0).first { it.text.contains("Honey") }
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        waitFor("Editing")
        rule.useTool("Erase")
        waitFor("Take the words out")
        val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
        pages.performTouchInput { swipe(f.reader.screenOf(0, run.rect.left - 0.01f, run.rect.top - 0.005f), f.reader.screenOf(0, run.rect.right + 0.01f, run.rect.bottom + 0.005f), 500) }
        rule.waitUntil(15_000) { !f.doc.view.text(0).contains("Honey") }
        rule.runOnUiThread { app.undo() }
        rule.waitUntil(15_000) { f.doc.view.text(0).contains("Honey") }
    }

    @Test fun batesNumbersRunAcrossTheChosenPages() {
        openReport()
        val f = app.file!!
        rule.onNodeWithContentDescription("More").performClick()
        pick("Watermark, header and page numbers")
        tap("Bates numbers")
        rule.onNode(hasText("Words before the number, for example CASE-") and androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("CASE-")
        waitFor("The first page gets CASE-000001")
        tap("Put it on the pages")
        rule.waitUntil(20_000) { f.doc.view.text(0).contains("CASE-000001") }
        assertTrue(f.doc.view.text(10).contains("CASE-000011"), "the last page has the eleventh number")
    }

    @Test fun aPictureOnThePageIsShownAndTakenOffAndUndoPutsItBack() {
        openReport()
        val f = app.file!!
        val page = (0 until 11).first { f.doc.pageImages(it).isNotEmpty() }
        val before = f.doc.pageImages(page).size
        rule.runOnUiThread { f.reader.goToPage(page, reduceMotion = true) }
        waitFor("Page ${page + 1} of 11")
        rule.onNodeWithContentDescription("More").performClick()
        pick("Pictures on this page")
        waitFor("Picture 1")
        waitFor("pixels")
        rule.onAllNodes(hasText("Take off") and hasClickAction())[0].performScrollTo().performClick()
        waitFor("Take this picture off?")
        rule.onNode(hasText("Take it off") and hasClickAction()).performClick()
        rule.waitUntil(15_000) { f.doc.pageImages(page).size == before - 1 }
        rule.runOnUiThread { app.undo() }
        rule.waitUntil(15_000) { f.doc.pageImages(page).size == before }
    }

    @Test fun colourChangeIsAddedAndTakenOff() {
        openReport()
        val f = app.file!!
        rule.onNodeWithContentDescription("More").performClick()
        pick("Change colours")
        tap("Change the colours")
        rule.waitUntil(20_000) { f.doc.pageMarks().count(PageMarkKind.Colour) > 0 }
        tap("Take the colour change off")
        tap("Put the colours back")
        rule.waitUntil(20_000) { f.doc.pageMarks().count(PageMarkKind.Colour) == 0 }
    }

    @Test fun twoPagesGoOnEachSheetAndUndoBringsThePagesBack() {
        openReport()
        val f = app.file!!
        rule.onNodeWithContentDescription("More").performClick()
        pick("Pages per sheet and booklets")
        tap("Arrange the pages")
        rule.waitUntil(30_000) { f.doc.view.pageCount == 6 }
        waitFor("of 6")
        rule.runOnUiThread { app.undo() }
        rule.waitUntil(30_000) { f.doc.view.pageCount == 11 }
    }

    @Test fun anotherPdfIsPutOnThePages() {
        openReport()
        val f = app.file!!
        fun bees() = Regex("Honey Bee").findAll(f.doc.view.text(0)).count()
        val before = bees()
        rule.onNodeWithContentDescription("More").performClick()
        pick("Put another PDF on the pages")
        tap("Use r3-leaf-test-1-report.pdf")
        waitFor("11 pages")
        tap("Put it on the pages")
        rule.waitUntil(30_000) { bees() > before }
    }

    @Test fun aFileInsideThePdfIsListedAndTakenOut() {
        openReport()
        val f = app.file!!
        rule.runOnUiThread { app.edit("Adding", { it.addAttachment("notes.txt", "hello".toByteArray()) }) }
        rule.waitUntil(15_000) { f.doc.attachments().any { it.name == "notes.txt" } }
        rule.onNodeWithContentDescription("More").performClick()
        pick("Files inside this PDF")
        waitFor("notes.txt")
        tap("Take it out")
        waitFor("Take notes.txt out of the PDF?")
        rule.onNode(hasText("Take it out") and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        rule.waitUntil(15_000) { f.doc.attachments().none { it.name == "notes.txt" } }
    }

    @Test fun theWordsInAScannedPictureAreReadOnThePhone() {
        rule.runOnUiThread { app.open(file("leaf-test-3-scan.pdf")) }
        waitFor("Page 1 of")
        rule.onNodeWithContentDescription("More").performClick()
        pick("Pictures on this page")
        waitFor("Picture 1")
        tap("Read its words")
        waitFor("Words in the picture", 90_000)
        assertTrue(rule.onAllNodes(hasText("Greenway", substring = true) or hasText("beetroot", substring = true) or hasText("Hosepipes", substring = true)).fetchSemanticsNodes().isNotEmpty(), "words from the scan were read")
    }

    @Test fun theNotesTabListsCommentsAndFiltersThem() {
        openReport()
        rule.runOnUiThread { app.edit("Adding", { it.addNotes(listOf(leaf.pdf.Note.Comment(2, 0x1E6BB8, leaf.pdf.PagePoint(0.5f, 0.5f), "Check the hive numbers"))) }) }
        rule.waitUntil(15_000) { app.file!!.doc.view.allNotes().any { it.text == "Check the hive numbers" } }
        rule.onNodeWithContentDescription("Contents, pages and notes").performClick()
        tap("Notes")
        waitFor("Check the hive numbers")
        waitFor("Page 3")
        tap("Drawings")
        waitFor("No drawings in this file")
        tap("Comments")
        waitFor("Check the hive numbers")
        rule.onNode(hasText("Share…") and hasClickAction()).assertExists()
    }

    @Test fun formAnswersOffersSaveAndFillForAFormAndSaysPlainlyWhenThereIsNone() {
        openReport()
        rule.moreItem("Form answers")
        waitFor("This file has no form to fill in")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnUiThread { app.closeToHome(discard = true); app.open(file("leaf-test-2-form.pdf")) }
        waitFor("Page 1 of 2")
        rule.moreItem("Form answers")
        waitFor("Save the answers…")
        rule.onNode(hasText("Choose an answers file…") and hasClickAction()).assertExists()
    }

    @Test fun organiseShowsAddToolsWithNothingChosenAndPageToolsWithPagesChosen() {
        openReport()
        rule.moreItem("Organise pages")
        waitFor("Tap pages to choose them")
        rule.onNode(hasText("Add a PDF") and hasClickAction()).assertExists()
        rule.onNode(hasText("Reverse") and hasClickAction()).assertExists()
        rule.onNodeWithContentDescription("Page 3").performClick()
        waitFor("1 of 11 pages chosen")
        rule.onNode(hasText("Turn left") and hasClickAction()).assertExists()
        rule.onAllNodes(hasText("Add a PDF")).assertCountEquals(0)
        tap("More")
        waitFor("Save them as a new PDF")
        waitFor("Crop or size them")
        rule.tapInDialog("Close")
    }

    @Test fun compareFindsAPageOnlyTheFirstFileHas() {
        openReport()
        rule.runOnUiThread { app.openTool(Screen.Compare) }
        waitFor("Compare two files")
        val use = "Use ${app.file!!.name}"
        rule.onAllNodes(hasText(use) and hasClickAction())[0].performClick()
        waitFor("11 pages")
        rule.runOnUiThread { app.edit("Taking a page out", { it.arrange(leaf.pdf.Arrange.delete(11, setOf(10))!!.specs) }) }
        rule.waitUntil(15_000) { app.file!!.doc.view.pageCount == 10 }
        rule.onNode(hasText(use) and hasClickAction()).performClick()
        rule.waitUntil(15_000) { rule.onAllNodes(hasText("Compare") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Compare") and hasClickAction()).performClick()
        waitFor("Page 11: only in the first file", 60_000)
        waitFor("1 of 11 pages differs")
    }

    @Test fun theAccessibilityCheckListsWhatItFoundAndSetsTheLanguage() {
        openReport()
        rule.moreItem("Accessibility check")
        waitFor("checks.", 30_000) // "No problems found in the N things Leaf checks." or "... out of N checks."
        val langMissing = app.file!!.doc.checkAccessibility().first { it.id == "lang" }.status != leaf.pdf.AccessStatus.Pass
        if (langMissing) {
            val n = rule.onNode(hasText("Set the language") and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick()
            idle()
            assertEquals(leaf.pdf.AccessStatus.Pass, app.file!!.doc.checkAccessibility().first { it.id == "lang" }.status, "the language is set")
            waitFor("Done. Undo puts it back")
        }
    }

    @Test fun aFormIsBuiltOnThePhoneByFindingFieldsAndByHand() {
        rule.runOnUiThread { app.open(file("leaf-test-7-flatform.pdf")) }
        rule.waitUntil(20_000) { app.file != null }
        val f = app.file!!
        assertEquals(0, f.doc.view.formFields().size, "the flat form starts with no fields")
        rule.moreItem("Form fields")
        waitFor("No fields yet.")
        tap("Find fields to add")
        val addFound = androidx.compose.ui.test.SemanticsMatcher("Add N fields") { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.any { Regex("Add \\d+ fields?").matches(it.text) } == true }
        rule.waitUntil(60_000) { rule.onAllNodes(addFound).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodes(hasText("Leaf found nothing new", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val foundSome = rule.onAllNodes(hasText("Leaf found nothing new", substring = true)).fetchSemanticsNodes().isEmpty()
        assertTrue(foundSome, "the flat form's lines and boxes are found")
        run {
            val add = rule.onNode(addFound and hasClickAction()); runCatching { add.performScrollTo() }; add.performClick()
            idle()
            assertTrue(f.doc.view.formFields().isNotEmpty(), "the found fields are in the file")
        }
        val before = f.doc.view.formFields().size
        tap("Add a field by hand")
        waitFor("Tap the page where the new field goes")
        val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
        pages.performTouchInput { click(f.reader.screenOf(0, 0.5f, 0.9f)) }
        waitFor("Add a form field")
        rule.onNode(hasContentDescription("Name of the field") and hasSetTextAction()).performTextInput("PhoneSurname")
        rule.tapInDialog("Add")
        idle()
        assertEquals(before + 1, f.doc.view.formFields().size, "sheet still open: ${rule.onAllNodes(hasText("Add a form field")).fetchSemanticsNodes().size}, toast ${app.toast}, problem ${app.problem?.body}")
        assertTrue(f.doc.view.formFields().any { it.name == "PhoneSurname" })
        rule.onNodeWithContentDescription("Done editing").performClick()
        rule.moreItem("Form fields")
        waitFor("PhoneSurname")
        rule.waitUntil(10_000) { app.toast == null } // the "added" message lies over the end of the list for a moment
        val del = rule.onNodeWithContentDescription("Delete the field PhoneSurname"); runCatching { del.performScrollTo() }; del.performClick()
        idle()
        assertTrue(f.doc.view.formFields().none { it.name == "PhoneSurname" }, "delete takes the field out")
    }

    @Test fun measuringADragGivesItsLengthOnPaperAndChangesNothing() {
        openReport()
        val f = app.file!!
        val rev = f.doc.revision
        rule.moreItem("Measure distance and area")
        waitFor("Drag across the page to measure")
        tap("pt")
        val pages = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))
        pages.performTouchInput { swipe(f.reader.screenOf(0, 0.1f, 0.5f), f.reader.screenOf(0, 0.9f, 0.5f), 600) }
        rule.waitForIdle()
        val expected = leaf.pdf.MeasureUnit.Points.length(0.8 * f.doc.view.pageSize(0).widthPt)
        val shown = rule.onAllNodes(hasText("Distance: ", substring = true)).fetchSemanticsNodes()
        assertTrue(shown.isNotEmpty(), "a distance is shown")
        val text = shown[0].config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }
        val got = Regex("([0-9.]+) pt").find(text)!!.groupValues[1].toDouble()
        val want = Regex("([0-9.]+) pt").find(expected)!!.groupValues[1].toDouble()
        assertEquals(want, got, want * 0.03, "the distance is 80% of the page width, give or take the finger's first step")
        tap("Box and area")
        waitFor("area ")
        assertEquals(rev, f.doc.revision, "measuring changes nothing in the file")
    }

    @Test fun aWorkflowIsMadeInBatchCheckedForOrderKeptAndDeleted() {
        java.io.File(rule.activity.filesDir, "workflows").deleteRecursively()
        rule.runOnUiThread { app.openTool(Screen.Batch) }
        waitFor("Does one thing to many PDFs")
        tap("Make a workflow…")
        waitFor("Steps, in order")
        rule.onNode(hasContentDescription("Name of the workflow") and hasSetTextAction()).performTextInput("Scans for email")
        // on a real phone the keyboard is up and the sheet is shorter: scroll each step into view before tapping, as a person would
        rule.waitForIdle()
        for (step in listOf("Pages to pictures", "Make smaller")) rule.onNode(hasText(step) and hasClickAction()).also { runCatching { it.performScrollTo() } }.performClick()
        try { waitFor("has to be the last step") } catch (e: Throwable) { rule.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().printToLog("WFDEBUG", 200); throw e }
        rule.onNodeWithContentDescription("Take step 1 out").also { runCatching { it.performScrollTo() } }.performClick()
        val ocr = rule.onNode(hasText("Scan to text") and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())); runCatching { ocr.performScrollTo() }; ocr.performClick()
        rule.tapInDialog("Save")
        waitFor("Workflow: Scans for email")
        waitFor("Make smaller, then scan to text.")
        val saved = java.io.File(rule.activity.filesDir, "workflows/Scans for email.workflow").readText()
        assertEquals("name=Scans for email\nstep=Compress:Balanced\nstep=ScanToText:Standard", saved, "saved as Windows writes it")
        tap("Delete this workflow")
        rule.waitForIdle()
        rule.onAllNodes(hasText("Workflow: Scans for email")).assertCountEquals(0)
    }

    @Test fun organiseAddsChosenPagesOfAnotherPdfAfterEveryFewPages() {
        openReport()
        rule.moreItem("Organise pages")
        waitFor("Tap pages to choose them")
        rule.runOnUiThread { app.organiseAdd = file("leaf-test-2-form.pdf") }
        waitFor("Add pages from")
        rule.onNode(hasContentDescription("Pages to add") and hasSetTextAction()).performTextInput("1")
        rule.tapInDialog("After every few pages")
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Pages between each copy") and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Pages between each copy") and hasSetTextAction()).performTextReplacement("5")
        rule.tapInDialog("Add")
        idle()
        assertEquals(13, app.file!!.doc.view.pageCount, "page 1 of the form goes in after page 5 and after page 10")
        waitFor("Added 1 page 2 times")
    }

    /** F038: More > Replace takes the chosen pages out and puts the other file's pages where the first was, in one undoable step. */
    @Test fun organiseReplacesChosenPagesWithPagesOfAnotherPdf() {
        openReport()
        val orig = (0 until 11).map { app.file!!.doc.view.text(it).trim().take(40) }
        rule.moreItem("Organise pages")
        waitFor("Tap pages to choose them")
        rule.onNodeWithContentDescription("Page 3").performClick()
        rule.onNodeWithContentDescription("Page 4").performClick()
        waitFor("More")
        rule.runOnUiThread { app.organiseReplacing = listOf(2, 3); app.organiseAdd = file("leaf-test-2-form.pdf") } // what More > Replace and the picker hand over
        waitFor("Replace pages")
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Pages from", substring = true) and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Pages from", substring = true) and hasSetTextAction()).performTextInput("2")
        waitFor("Pages 3-4 of this file come out, and 1 page goes in where page 3 was. This file becomes 10 pages.")
        rule.tapInDialog("Replace")
        idle()
        val doc = app.file!!.doc
        assertEquals(10, doc.view.pageCount)
        assertEquals(orig.subList(0, 2) + orig.subList(4, 11), (0 until 10).filter { it != 2 }.map { doc.view.text(it).trim().take(40) })
        waitFor("Replaced 2 pages")
        rule.runOnUiThread { doc.undo() }
        assertEquals(orig, (0 until 11).map { doc.view.text(it).trim().take(40) })
    }

    @Test fun batchMarksEveryPageAndReferenceNumbersCarryOnFromFileToFile() {
        fun src(a: String) = File(testDir(rule.activity), "marks-$a").also { f -> testCtx.assets.open(a).use { i -> f.outputStream().use { i.copyTo(it) } } }
        fun run(a: BatchAction, f: File, m: BatchMarks) = runChain(listOf(a), f, File(testDir(rule.activity), "marks-" + System.nanoTime()).apply { mkdirs() }, "x", "", { false }, m).first.single()
        fun words(f: File, p: Int) = leaf.pdf.jvm.Pdf.open(f).use { it.view.text(p) }
        val report = src("leaf-test-1-report.pdf"); val form = src("leaf-test-2-form.pdf"); val before = report.readBytes()
        val m = BatchMarks("CASE-", 5); run(BatchAction.Bates, report, m).let { assertTrue("CASE-000005" in words(it, 0) && "CASE-000015" in words(it, 10)) }
        assertTrue("CASE-000016" in words(run(BatchAction.Bates, form, m), 0)); assertEquals(18, m.next)
        assertTrue("DRAFT" in words(run(BatchAction.Watermark, form, BatchMarks("DRAFT")), 1)); assertTrue("Top words" in words(run(BatchAction.Header, form, BatchMarks("Top words")), 1))
        assertTrue("2 of 2" in words(run(BatchAction.Numbers, form, BatchMarks()), 1)); assertTrue(before.contentEquals(report.readBytes()))
    }

    @Test fun batchStepsRunOneAfterAnotherAndPasswordStepsKeepTheirPlace() {
        val src = File(testDir(rule.activity), "chain-in.pdf").also { f -> testCtx.assets.open("leaf-test-1-report.pdf").use { i -> f.outputStream().use { i.copyTo(it) } } }
        fun run(vararg steps: BatchAction): Pair<List<File>, List<String>> {
            val dir = File(testDir(rule.activity), "chain-" + System.nanoTime()).apply { mkdirs() }
            return runChain(steps.toList(), src, dir, "report", "leaf-pw-1", { false })
        }
        val (one, _) = run(BatchAction.AddPassword)
        assertEquals(leaf.pdf.Protection.NeedsPassword, leaf.pdf.jvm.PdfBoxTools.protection(one.single()))
        val (two, said) = run(BatchAction.Smaller, BatchAction.AddPassword)
        assertEquals(2, said.size, "both steps ran")
        assertEquals(leaf.pdf.Protection.NeedsPassword, leaf.pdf.jvm.PdfBoxTools.protection(two.single()), "the last step's file is the result")
        val (pics, _) = run(BatchAction.Pictures)
        assertEquals(11, pics.size, "one picture per page")
        assertTrue(Workflow("x", listOf(BatchAction.AddPassword, BatchAction.Smaller)).problem()!!.contains("last step"))
        assertTrue(Workflow("x", listOf(BatchAction.Smaller, BatchAction.RemovePassword)).problem()!!.contains("first step"))
        assertEquals(null, Workflow("x", listOf(BatchAction.RemovePassword, BatchAction.Smaller, BatchAction.Pictures)).problem())
    }
}
