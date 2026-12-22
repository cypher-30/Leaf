package leaf.phone

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.runBlocking
import leaf.pdf.FieldKind
import leaf.pdf.NoteKind
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Phone round 2 on the phone itself: marking up, drawing, comments, text boxes, stamps, filling forms, editing the page's words, Undo,
 * and saving back to the file (through a real content address, as files from Android's file picker are).
 */
@RunWith(AndroidJUnit4::class)
class PhoneRound2Test {
    init { MainActivity.skipSplash = true } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val testCtx = InstrumentationRegistry.getInstrumentation().context
    private val app get() = rule.activity.app
    private val made = ArrayList<Uri>()

    private fun file(name: String): Uri = Uri.fromFile(File(rule.activity.cacheDir, "r2-$name").also { f ->
        testCtx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
    })

    private fun waitFor(text: String, timeoutMs: Long = 15_000) = rule.waitUntil(timeoutMs) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitUntil(timeoutMs: Long = 15_000, ok: () -> Boolean) = rule.waitUntil(timeoutMs) { rule.runOnUiThread { }; ok() }
    private fun idle() { rule.waitUntil(15_000) { app.busy == null } ; rule.waitForIdle() }

    private val f get() = app.file!!
    private fun notes(page: Int) = f.doc.view.notes(page)

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) } }

    @After fun removeMade() { made.forEach { runCatching { rule.activity.contentResolver.delete(it, null, null) } } }

    private fun openAndEdit(name: String, pages: Int) {
        rule.runOnUiThread { app.open(file(name)) }
        waitFor("Page 1 of $pages")
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        waitFor("Editing")
    }

    /** Chooses a tool in the bottom row, scrolling the row to it first (the later tools are off screen on a phone). */
    private fun choose(tool: String) {
        rule.useTool(tool)
    }

    /** The canvas the pages are drawn on: gestures go here, in screen pixels. */
    private val pages get() = rule.onNode(hasContentDescription("Pinch to zoom", substring = true))

    /** Middle of the first and last letters of the first line of words on page [page], on screen. */
    private fun firstLine(page: Int): Pair<Offset, Offset> {
        val c = runBlocking { f.reader.chars(page) }!!
        val line = c.lines.first { it >= 0 }
        val idx = (0 until c.count).filter { c.lines[it] == line && c.boxes[it].right > c.boxes[it].left }
        fun mid(i: Int) = c.boxes[i].let { f.reader.screenOf(page, (it.left + it.right) / 2, (it.top + it.bottom) / 2) }
        return mid(idx.first()) to mid(idx.last())
    }

    @Test fun dragAcrossWordsHighlightsThemAndUndoTakesItBack() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Highlight")
        val (a, b) = firstLine(0)
        pages.performTouchInput { swipe(a, b, 600) }
        idle()
        val h = notes(0).filter { it.kind == NoteKind.Highlight }
        assertEquals(1, h.size, "one highlight from one drag")
        assertTrue(h[0].text.isNotBlank(), "it lists the words it covers")
        waitFor("Changes not saved yet")
        rule.onNodeWithContentDescription("Undo").performClick()
        idle()
        assertTrue(notes(0).none { it.kind == NoteKind.Highlight }, "Undo takes the highlight off")
    }

    @Test fun drawnLinesAreKeptAfterAPauseAsOneDrawing() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Draw")
        val s = f.reader.screenOf(0, 0.3f, 0.5f); val e = f.reader.screenOf(0, 0.6f, 0.55f)
        pages.performTouchInput { swipe(s, e, 400) }
        pages.performTouchInput { swipe(e, s + Offset(0f, 80f), 400) }
        waitUntil(10_000) { notes(0).any { it.kind == NoteKind.Drawing } }
        assertEquals(1, notes(0).count { it.kind == NoteKind.Drawing }, "two lines drawn together are one drawing")
    }

    @Test fun aShapeIsDrawnByDragging() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Shapes")
        rule.onNodeWithText("Oval").performClick()
        pages.performTouchInput { swipe(f.reader.screenOf(0, 0.2f, 0.6f), f.reader.screenOf(0, 0.5f, 0.7f), 400) }
        idle()
        assertEquals(1, notes(0).count { it.kind == NoteKind.Ellipse })
    }

    @Test fun aCommentAndATextBoxArePlacedWithATapAndTheirWords() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Comment")
        pages.performTouchInput { click(f.reader.screenOf(0, 0.8f, 0.3f)) }
        waitFor("Add a comment")
        rule.onNode(hasContentDescription("Your comment") and hasSetTextAction()).performTextInput("Check this figure")
        rule.tapInDialog("Add")
        idle()
        assertEquals(listOf("Check this figure"), notes(0).filter { it.kind == NoteKind.Comment }.map { it.text })
        choose("Text box")
        pages.performTouchInput { click(f.reader.screenOf(0, 0.1f, 0.85f)) }
        waitFor("Add a text box")
        rule.onNode(hasContentDescription("Words to show on the page") and hasSetTextAction()).performTextInput("Seen on the phone")
        rule.onNodeWithText("Large").performClick()
        rule.tapInDialog("Add")
        idle()
        val box = notes(0).single { it.kind == NoteKind.Text }
        assertEquals("Seen on the phone", box.text)
        assertEquals(20f, box.sizePt, 0.5f)
    }

    @Test fun aStampIsChosenThenPlacedWithATap() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Stamp")
        waitFor("Choose a stamp")
        rule.onNodeWithContentDescription("APPROVED").performClick()
        pages.performTouchInput { click(f.reader.screenOf(0, 0.5f, 0.5f)) }
        waitUntil { notes(0).any { it.kind == NoteKind.Picture } } // a single tap counts once the double-tap time has passed
        idle()
        assertEquals(1, notes(0).count { it.kind == NoteKind.Picture })
        waitFor("Stamp added")
    }

    @Test fun aStampOfYourOwnIsMadeKeptPlacedAndDeleted() {
        java.io.File(rule.activity.filesDir, "stamps").deleteRecursively()
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Stamp")
        waitFor("Choose a stamp")
        rule.tapInDialog("Make your own…")
        waitFor("Make your own stamp")
        rule.onNode(hasContentDescription("Words on the stamp") and hasSetTextAction()).performTextInput("Checked by HR")
        rule.tapInDialog("Save and use")
        pages.performTouchInput { click(f.reader.screenOf(0, 0.5f, 0.6f)) }
        waitUntil { notes(0).any { it.kind == NoteKind.Picture } }
        idle()
        assertEquals(1, PhoneStamps(rule.activity).list().size, "the stamp is kept on the phone")
        choose("Stamp")
        waitFor("Your stamps")
        rule.onNodeWithContentDescription("CHECKED BY HR").assertExists()
        rule.onNodeWithContentDescription("Delete your stamp Checked by HR").performClick()
        rule.waitForIdle()
        assertEquals(0, PhoneStamps(rule.activity).list().size, "delete takes it off the phone")
    }

    @Test fun aTypedSignatureIsKeptAndPlaced() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Sign")
        waitFor("Your signature")
        rule.onNodeWithText("Type").performClick()
        rule.onNode(hasContentDescription("Type your name") and hasSetTextAction()).performTextInput("Wanjiru Kamau")
        rule.onNodeWithText("Use").performClick()
        // it settles on the page by itself; Done writes it (moving and Cancel: PhoneSignTest)
        waitUntil { rule.onAllNodes(hasText("Done") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Done").performClick()
        waitUntil { notes(0).any { it.kind == NoteKind.Picture } }
        idle()
        assertEquals(1, notes(0).count { it.kind == NoteKind.Picture })
        assertTrue(PhoneSignatures(rule.activity).list().isNotEmpty(), "the signature is kept on the phone for next time")
        PhoneSignatures(rule.activity).list().forEach { it.delete() }
    }

    @Test fun aFormFieldIsFilledByTappingIt() {
        rule.runOnUiThread { app.open(file("leaf-test-2-form.pdf")) }
        waitFor("Page 1 of")
        val field = f.doc.view.formFields().first { it.kind == FieldKind.Text && !it.readOnly && !it.multiline }
        val spot = field.spots.first()
        rule.runOnUiThread { f.reader.goToPage(spot.page, frac = spot.bounds.top, reduceMotion = true) }
        rule.waitForIdle()
        pages.performTouchInput { click(f.reader.screenOf(spot.page, (spot.bounds.left + spot.bounds.right) / 2, (spot.bounds.top + spot.bounds.bottom) / 2)) }
        waitFor(field.label.ifBlank { field.name })
        rule.onNode(hasContentDescription("Type here") and hasSetTextAction()).performTextReplacement("Filled on the phone")
        rule.onNodeWithText("Done").performClick()
        idle()
        assertEquals(listOf("Filled on the phone"), f.doc.view.formFields().first { it.name == field.name }.values)
    }

    @Test fun aLineOfThePagesOwnWordsCanBeChanged() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Edit text")
        val run = f.doc.view.textRuns(0).first { it.editable && it.text.length > 4 }
        pages.performTouchInput { click(f.reader.screenOf(0, (run.rect.left + run.rect.right) / 2, (run.rect.top + run.rect.bottom) / 2)) }
        waitUntil { rule.onAllNodes(hasContentDescription("The words on the page") and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("The words on the page") and hasSetTextAction()).performTextReplacement(run.text + " A")
        waitUntil { rule.onAllNodes(hasText("Change") and androidx.compose.ui.test.isEnabled() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).fetchSemanticsNodes().isNotEmpty() }
        rule.tapInDialog("Change")
        idle()
        assertTrue(f.doc.view.text(0).contains(run.text + " A"), "the page now says the new words")
    }

    @Test fun saveWritesTheChangesBackThroughAContentAddress() {
        // a real content address, like a file from Android's file picker: Leaf's own entry in Downloads
        val cr = rule.activity.contentResolver
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "leaf-round2-${System.currentTimeMillis()}.pdf")
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/LeafTest")
        })!!
        made += uri
        cr.openOutputStream(uri)!!.use { o -> testCtx.assets.open("leaf-test-1-report.pdf").use { it.copyTo(o) } }
        rule.runOnUiThread { app.open(uri) }
        waitFor("Page 1 of 11")
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        choose("Highlight")
        val (a, b) = firstLine(0)
        pages.performTouchInput { swipe(a, b, 600) }
        idle()
        rule.onNodeWithText("Save").performClick()
        waitFor("Saved")
        idle()
        assertTrue(!f.dirty, "nothing left unsaved")
        val highlights = cr.openInputStream(uri)!!.use { PDDocument.load(it).use { d -> d.getPage(0).annotations.count { a -> a.subtype == "Highlight" } } }
        assertEquals(1, highlights, "the file at its own address has the highlight")
    }

    @Test fun leavingWithUnsavedChangesAsksFirst() {
        openAndEdit("leaf-test-1-report.pdf", 11)
        choose("Highlight")
        val (a, b) = firstLine(0)
        pages.performTouchInput { swipe(a, b, 600) }
        idle()
        rule.onNodeWithContentDescription("Done editing").performClick()
        rule.onNodeWithContentDescription("Close this file and go back to Home").performClick()
        waitFor("Save your changes to")
        rule.onNodeWithText("Cancel").performClick()
        assertTrue(app.file != null, "Cancel stays in the file")
        rule.onNodeWithContentDescription("Close this file and go back to Home").performClick()
        rule.onNodeWithText("Don't save").performClick()
        waitFor("Open a PDF")
    }

    @Test fun aCertificateCanBeMadeOnThePhoneAndAWrongPasswordIsExplained() {
        rule.runOnUiThread { app.open(file("leaf-test-1-report.pdf")) }
        waitFor("Page 1 of 11")
        File(rule.activity.filesDir, "certificates").deleteRecursively()
        rule.moreItem("Sign with a certificate")
        waitFor("Choose your certificate file")
        rule.onNodeWithText("Make one").performClick()
        rule.onNode(hasContentDescription("Your name") and hasSetTextAction()).performTextInput("Wanjiru Kamau")
        rule.onNode(hasContentDescription("Choose a password") and hasSetTextAction()).performTextInput("leaf-cert-1")
        rule.onNodeWithText("Make").performClick()
        waitFor("Belongs to Wanjiru Kamau", 30_000)
        rule.onNode(hasContentDescription("Certificate password") and hasSetTextAction()).performTextReplacement("wrong")
        rule.onNodeWithText("Sign").performClick()
        // the plain refusal names the password (the masked box itself shows no words once something is typed)
        waitFor("the password is right", 30_000)
        File(rule.activity.filesDir, "certificates").deleteRecursively()
    }

    @Test fun aFileOpenedWithAPasswordIsSavedAsACopy() {
        rule.runOnUiThread { app.open(file("leaf-test-11-password.pdf")) }
        waitFor("password", 10_000)
        rule.onNode(hasSetTextAction()).performTextInput("leaf-open")
        rule.onNodeWithText("Open").performClick()
        waitFor("Page 1 of")
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        choose("Comment")
        pages.performTouchInput { click(f.reader.screenOf(0, 0.5f, 0.5f)) }
        waitFor("Add a comment") // a single tap counts once the double-tap time has passed
        rule.onNode(hasContentDescription("Your comment") and hasSetTextAction()).performTextInput("Note")
        rule.tapInDialog("Add")
        idle()
        rule.onNodeWithText("Save a copy").performClick()
        waitFor("opened with a password")
        rule.onNodeWithText("Cancel").performClick()
    }
}
