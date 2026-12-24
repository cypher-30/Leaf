package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.jvm.Pdf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Several files open at once (F004). */
@RunWith(AndroidJUnit4::class)
class PhoneFilesTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!
    private val kept get() = File(inst.targetContext.filesDir, PhoneApp.RECOVERY_DIR).listFiles().orEmpty().count { it.name.endsWith(".pdf") }
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun idle() { rule.waitUntil(20_000) { app.busy == null }; rule.waitForIdle(); PhoneRecovery.settle() }
    private fun copy(asset: String, name: String) = File(testDir(rule.activity), name).also { o -> inst.context.assets.open(asset).use { i -> o.outputStream().use { i.copyTo(it) } } }
    private fun open(x: File) { rule.runOnUiThread { app.open(Uri.fromFile(x)) }; rule.waitUntil(20_000) { app.file?.name == x.name && app.opening == null }; rule.waitForIdle() }
    private fun list() { rule.onNode(hasText(f.name) and hasClickAction()).performClick(); waitFor("Each file keeps its page") }
    private lateinit var report: File
    private lateinit var form: File

    @Before fun clean() {
        rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) }
        report = copy("leaf-test-1-report.pdf", "Report.pdf"); form = copy("leaf-test-2-form.pdf", "Form.pdf")
    }

    @Test fun aSecondFileOpensBesideTheFirstAndBothKeepTheirPlaceAndChanges() {
        open(report); rule.runOnUiThread { f.reader.goToPage(4, reduceMotion = true); app.edit("Deleting", { it.deletePage(0) }) }; idle()
        val page = f.reader.currentPage; assertTrue(f.dirty)
        open(form); assertFalse(shows("Save your changes")); assertEquals(1, app.parked.size); rule.onNode(hasContentDescription("2 files open")).assertExists()
        assertEquals(1, kept, "the change in the file put aside is kept safe")
        list(); assertTrue(shows("changes not saved")); tap("Report.pdf"); rule.waitUntil(10_000) { app.file?.name == "Report.pdf" }; rule.waitForIdle()
        assertEquals(10, f.doc.view.pageCount); assertEquals(page, f.reader.currentPage); rule.waitUntil(10_000) { f.reader.pageImage(page) != null }
        rule.runOnUiThread { app.undo() }; idle(); assertEquals(11, f.doc.view.pageCount); assertFalse(f.dirty)
    }

    @Test fun closingOneShowsTheOthersOnHomeAndAsksOnlyAboutChanges() {
        open(report); open(form); rule.runOnUiThread { app.edit("Turning", { it.rotatePage(0, 90) }) }; idle()
        open(copy("leaf-test-3-scan.pdf", "Scan.pdf")); assertEquals(listOf("Form.pdf", "Report.pdf"), app.parked.map { it.name })
        rule.runOnUiThread { app.closeToHome() }; waitFor("Open now"); assertTrue(shows("changes not saved"))
        rule.onAllNodes(hasContentDescription("Close Report.pdf")).fetchSemanticsNodes().size.let { assertEquals(1, it) }
        rule.onNode(hasContentDescription("Close Report.pdf")).performClick(); rule.waitForIdle(); assertEquals(listOf("Form.pdf"), app.parked.map { it.name })
        rule.onNode(hasContentDescription("Close Form.pdf")).performClick(); waitFor("Save your changes to Form.pdf?"); tap("Don't save"); idle()
        assertTrue(app.file == null && app.parked.isEmpty()); assertFalse(shows("Open now")); assertEquals(0, kept)
    }

    @Test fun openingAFileThatIsOpenGoesToItInsteadOfOpeningItTwice() {
        open(report); val first = f; rule.runOnUiThread { app.edit("Deleting", { it.deletePage(0) }) }; idle()
        open(form); rule.runOnUiThread { app.open(Uri.fromFile(report)) }; rule.waitUntil(10_000) { app.file === first }; assertTrue(first.dirty); assertEquals(1, app.parked.size)
        rule.runOnUiThread { app.open(Uri.fromFile(report)) }; rule.waitForIdle(); assertTrue(app.file === first && app.parked.size == 1)
    }

    @Test fun aChangeStillBeingMadeFinishesInItsOwnFile() {
        open(report); val first = f
        rule.runOnUiThread { app.edit("Slow", { Thread.sleep(1500); it.deletePage(0) }); app.open(Uri.fromFile(form)) }
        rule.waitUntil(20_000) { app.file?.name == "Form.pdf" }; idle()
        assertEquals(10, first.doc.view.pageCount); assertTrue(first.dirty); assertEquals(2, f.doc.view.pageCount); assertFalse(f.dirty)
    }

    @Test fun aRefusedSaveIsNeverAnsweredForAnotherFile() {
        val signed = copy("leaf-test-6-signed.pdf", "Signed.pdf"); open(signed); rule.waitUntil(20_000) { f.signed }; val first = f
        rule.runOnUiThread { app.edit("Deleting", { it.deletePage(1) }) }; idle(); val left = f.doc.view.pageCount
        rule.runOnUiThread { app.save() }; waitFor("Save a copy instead?")
        rule.runOnUiThread { app.copyFor = first; app.open(Uri.fromFile(form)) }; rule.waitUntil(20_000) { app.file?.name == "Form.pdf" }; idle()
        assertFalse(shows("Save a copy instead?")); waitFor("Signed.pdf is not saved yet")
        // Android's "Save as" screen was already open for the first file: its answer still belongs to that file
        val out = File(testDir(rule.activity), "files-copy.pdf"); rule.runOnUiThread { app.saveCopy(Uri.fromFile(out)) }; idle()
        Pdf.open(out).use { assertEquals(left, it.view.pageCount) }; assertFalse(first.dirty)
    }

    @Test fun theQuestionAboutChangesGoesAwayWhenAnotherFileOpens() {
        open(report); val first = f; rule.runOnUiThread { app.edit("Deleting", { it.deletePage(0) }) }; idle()
        rule.runOnUiThread { app.closeToHome() }; waitFor("Save your changes to Report.pdf?"); open(form)
        assertFalse(app.askLeave); assertFalse(shows("Save your changes")); assertTrue(first.dirty && first in app.parked)
    }

    @Test fun anUnchangedFileIsReadAgainAndKeepsItsPage() {
        val x = copy("leaf-test-1-report.pdf", "Synced.pdf"); open(x); val first = f; rule.runOnUiThread { f.reader.goToPage(1, reduceMotion = true) }; rule.waitForIdle()
        open(form); copy("leaf-test-2-form.pdf", "Synced.pdf") // another app wrote a new version
        open(x); assertTrue(first.closed); assertEquals(2, f.doc.view.pageCount); assertEquals(1, f.reader.currentPage); assertEquals(listOf("Form.pdf"), app.parked.map { it.name })
    }

    @Test fun bringingBackAFileThatIsOpenWithOtherChangesKeepsThemApart() {
        open(report); val first = f; rule.runOnUiThread { app.edit("Deleting", { it.deletePage(0) }) }; idle(); assertEquals(1, kept)
        // an older safety copy of the same file, offered while the file is open with changes
        val copy = File(testDir(rule.activity), "kept-copy.pdf"); File(inst.targetContext.filesDir, PhoneApp.RECOVERY_DIR).listFiles()!!.first { it.name.endsWith(".pdf") }.copyTo(copy, overwrite = true)
        val u = Unsaved("older", Uri.fromFile(report).toString(), "Report.pdf", 0, 0L, PhoneRecovery.fingerprint(report), false, copy)
        rule.runOnUiThread { app.bringBack(u) }; waitFor("is also open with other changes"); assertTrue(f.separate && f !== first); assertTrue(first in app.parked && first.dirty)
        val before = report.readBytes(); rule.runOnUiThread { app.problem = null; app.save() }; waitFor("Save a copy instead?"); assertTrue(before.contentEquals(report.readBytes()))
    }

    @Test fun tooManyFilesCloseTheOldestWithoutChanges() {
        open(report); rule.runOnUiThread { app.edit("Deleting", { it.deletePage(0) }) }; idle()
        for (i in 1..PhoneApp.MAX_OPEN) open(copy("leaf-test-2-form.pdf", "Form $i.pdf"))
        assertEquals(PhoneApp.MAX_OPEN, app.parked.size + 1); assertTrue(app.parked.any { it.name == "Report.pdf" }, "the one with changes stays"); assertFalse(app.parked.any { it.name == "Form 1.pdf" })
    }

    @Test fun switchingWithTheMostFilesOpenClosesNothing() {
        for (i in 1..PhoneApp.MAX_OPEN) open(copy("leaf-test-2-form.pdf", "Form $i.pdf"))
        val all = (app.parked + f).toSet(); assertEquals(PhoneApp.MAX_OPEN, all.size)
        repeat(3) { // the one not looked at for longest, each time
            val oldest = app.parked.last(); rule.runOnUiThread { app.show(oldest) }; rule.waitUntil(20_000) { app.file === oldest }; rule.waitForIdle()
            rule.waitUntil(20_000) { oldest.reader.pageImage(0) != null }
            assertFalse(oldest.closed); assertEquals(all, (app.parked + f).toSet()); assertTrue(all.none { it.closed })
        }
    }

    @Test fun openingAnUnchangedFileAgainWithTheMostFilesOpenClosesNoOther() {
        for (i in 1..PhoneApp.MAX_OPEN) open(copy("leaf-test-2-form.pdf", "Form $i.pdf"))
        rule.runOnUiThread { app.open(Uri.fromFile(File(testDir(rule.activity), "Form 1.pdf"))) }; rule.waitUntil(20_000) { app.file?.name == "Form 1.pdf" && app.opening == null }; rule.waitForIdle()
        assertEquals((1..PhoneApp.MAX_OPEN).map { "Form $it.pdf" }.toSet(), (app.parked + f).map { it.name }.toSet()); assertEquals(PhoneApp.MAX_OPEN, app.parked.size + 1)
        InstrumentationRegistry.getArguments().getString("hold")?.let { Thread.sleep(it.toLong()) } // -e hold 20000: time to measure memory with every file open
    }

    @Test fun nothingIsLostWhenAndroidEmptiesTheCache() {
        fun wipe() { rule.activity.cacheDir.walkBottomUp().filter { it != rule.activity.cacheDir }.forEach { it.delete() } }
        open(report); rule.runOnUiThread { app.edit("Deleting", { it.deletePage(0) }) }; idle(); wipe() // as Android does on a nearly full phone
        rule.runOnUiThread { app.edit("Turning", { it.rotatePage(0, 90) }) }; idle(); assertEquals(null, app.problem); assertEquals(10, f.doc.view.pageCount); wipe()
        rule.runOnUiThread { app.undo() }; idle(); wipe(); rule.runOnUiThread { app.undo() }; idle(); assertEquals(11, f.doc.view.pageCount)
        rule.runOnUiThread { app.redo() }; idle(); wipe(); rule.runOnUiThread { app.save() }; idle(); assertEquals(null, app.problem); assertFalse(f.dirty); assertEquals(10, Pdf.open(report).use { it.view.pageCount })
        wipe(); rule.runOnUiThread { app.closeToHome() }; rule.waitForIdle(); PhoneRecovery.settle(); Thread.sleep(500)
        val left = File(rule.activity.filesDir, "working").walk().filter { it.isFile }.map { it.name }.toList(); assertTrue(left.isEmpty(), "Leaf tidies up after itself: $left")
    }

    @Test fun afterACrashEveryChangedFileIsOffered() {
        open(report); rule.runOnUiThread { app.edit("Deleting", { it.deletePage(0) }) }; idle()
        open(form); rule.runOnUiThread { app.edit("Turning", { it.rotatePage(0, 90) }) }; idle(); assertEquals(2, kept)
        rule.activityRule.scenario.recreate(); rule.waitUntil(20_000) { app.unsaved.size + (if (app.file != null) 1 else 0) == 2 }
        if (app.file == null) rule.waitUntil(20_000) { app.file != null }
        assertEquals("Form.pdf", f.name, "the file that was being shown comes back"); assertTrue(f.dirty); assertEquals(listOf("Report.pdf"), app.unsaved.map { it.name })
    }
}
