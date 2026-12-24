package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.jvm.Pdf
import org.json.JSONObject
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Unsaved work is never lost (F078): Android closing Leaf, a crash, a file that changed meanwhile, and nothing left over after Save or Don't save. */
@RunWith(AndroidJUnit4::class)
class PhoneRecoveryTest {
    init { startFresh() }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!
    private val dir get() = File(inst.targetContext.filesDir, PhoneApp.RECOVERY_DIR)
    private lateinit var file: File

    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(15_000) { shows(text) }
    private fun idle() { rule.waitUntil(15_000) { app.busy == null }; rule.waitForIdle(); PhoneRecovery.settle(); rule.waitForIdle() }
    private fun kept() = dir.listFiles().orEmpty().map { it.name }.sorted()
    private fun pagesOf(x: File) = Pdf.open(x).use { it.view.pageCount }

    @Before fun open() {
        rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) }
        file = asset("leaf-test-1-report.pdf")
        openFile()
    }

    private fun asset(name: String) = File(rule.activity.cacheDir, "rec-$name").also { o -> inst.context.assets.open(name).use { i -> o.outputStream().use { i.copyTo(it) } } }
    private fun openFile() { rule.runOnUiThread { app.open(Uri.fromFile(file)) }; rule.waitUntil(15_000) { app.file != null && app.opening == null }; rule.waitForIdle() }
    private fun deletePage(i: Int = 0) { rule.runOnUiThread { app.edit("Deleting", { it.deletePage(i) }) }; idle() }

    /** What a crash leaves: the safety copy, and a Leaf that starts again on Home knowing nothing else. */
    private fun crash() {
        idle()
        val left = dir.listFiles()!!.map { it.name to it.readBytes() }
        rule.runOnUiThread { app.closeToHome(discard = true) }; idle()
        left.forEach { (n, b) -> File(dir, n).writeBytes(b) }
        rule.activityRule.scenario.recreate()
        rule.waitUntil(15_000) { app.unsaved.isNotEmpty() }; rule.waitForIdle()
    }

    @Test fun afterAndroidClosesLeafTheFileComesBackWithItsChangesAndSaves() {
        deletePage(); deletePage()
        rule.runOnUiThread { f.reader.goToPage(4, reduceMotion = true) }; rule.waitForIdle()
        val page = f.reader.currentPage; val old = app
        rule.activityRule.scenario.recreate()
        rule.waitUntil(15_000) { app !== old && app.file != null }; idle()
        assertEquals(9, f.doc.view.pageCount); assertTrue(f.dirty && !f.separate); assertEquals(page, f.reader.currentPage, "on the page they were on")
        assertEquals(11, pagesOf(file), "nothing is written before Save")
        assertEquals(2, kept().size, "the safety copy stays until Save")
        rule.runOnUiThread { app.save() }; idle()
        assertEquals(9, pagesOf(file)); assertTrue(!f.dirty); assertEquals(emptyList(), kept())
        // changing it again after a save still matches the file
        deletePage()
        val second = app
        rule.activityRule.scenario.recreate()
        rule.waitUntil(15_000) { app !== second && app.file != null }; idle()
        assertTrue(!f.separate, "the file is as Leaf saved it"); assertEquals(8, f.doc.view.pageCount)
    }

    @Test fun afterACrashHomeOffersTheChangesAndUndoGoesBackToTheFile() {
        deletePage()
        crash()
        assertEquals(null, app.file, "it asks first")
        waitFor("You have changes that were not saved")
        rule.onNodeWithText("Get my changes back").performClick()
        rule.waitUntil(15_000) { app.file != null }; idle()
        assertEquals(10, f.doc.view.pageCount); assertTrue(f.dirty)
        rule.runOnUiThread { app.undo() }; idle()
        assertEquals(11, f.doc.view.pageCount); assertTrue(!f.dirty); assertEquals(emptyList(), kept(), "nothing unsaved, nothing kept")
        rule.runOnUiThread { app.redo() }; idle()
        assertEquals(2, kept().size)
    }

    @Test fun throwingAwayAsksFirstAndLeavesNothing() {
        deletePage(); crash()
        rule.onNodeWithText("Throw away…").performClick()
        waitFor("Throw away these changes?")
        rule.onNodeWithText("Keep them").performClick(); idle()
        assertEquals(2, kept().size)
        rule.onNodeWithText("Throw away…").performClick()
        rule.onNodeWithText("Throw away").performClick(); idle()
        assertEquals(emptyList(), kept()); assertTrue(!shows("You have changes that were not saved")); assertEquals(11, pagesOf(file))
    }

    @Test fun aFileThatChangedMeanwhileIsNeverWrittenOver() {
        deletePage(); crash()
        asset("leaf-test-2-form.pdf").copyTo(file, overwrite = true)
        val theirs = file.readBytes()
        separateCopy()
        assertTrue(theirs.contentEquals(file.readBytes()), "the other version is untouched")
    }

    @Test fun aFileThatIsGoneStillGivesTheChangesBack() {
        deletePage(); crash()
        file.delete()
        separateCopy()
        assertTrue(!file.exists())
    }

    /** Brings the changes back as a separate copy, which counts as unsaved until Save a copy. */
    private fun separateCopy() {
        rule.onNodeWithText("Get my changes back").performClick()
        waitFor("in a separate copy")
        rule.onNodeWithText("OK").performClick(); idle()
        assertTrue(f.separate && f.dirty); assertEquals(10, f.doc.view.pageCount); assertEquals(2, kept().size)
        rule.runOnUiThread { app.closeToHome() }
        waitFor("Save your changes to")
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.runOnUiThread { app.save() }
        waitFor("Save a copy instead?")
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        // closed by Android once more, before it was saved: still a separate copy
        val old = app
        rule.activityRule.scenario.recreate()
        rule.waitUntil(15_000) { app !== old && app.file != null }; idle()
        assertTrue(f.separate && f.dirty)
        val out = File(rule.activity.cacheDir, "rec-copy.pdf").also { it.delete() }
        rule.runOnUiThread { app.problem = null; app.saveCopy(Uri.fromFile(out)) }; idle()
        assertEquals(10, pagesOf(out)); assertTrue(!f.dirty); assertEquals(emptyList(), kept())
    }

    @Test fun saveAndDontSaveLeaveNothingBehind() {
        deletePage(); assertEquals(2, kept().size)
        rule.runOnUiThread { app.closeToHome() }
        waitFor("Save your changes to")
        rule.onNodeWithText("Don't save").performClick(); idle()
        assertEquals(emptyList(), kept()); assertEquals(11, pagesOf(file))
        openFile(); deletePage()
        rule.runOnUiThread { app.closeToHome() }
        waitFor("Save your changes to")
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(15_000) { app.file == null }; idle()
        assertEquals(emptyList(), kept()); assertEquals(10, pagesOf(file))
    }

    @Test fun linesJustDrawnAreKeptWhenLeafGoesToTheBackground() {
        rule.onNodeWithContentDescription("Mark up, sign and edit this file").performClick()
        rule.useTool("Draw")
        rule.onNode(hasContentDescription("Pinch to zoom", substring = true)).performTouchInput { swipe(center, center + Offset(200f, 120f), 200) }
        assertTrue(!f.dirty, "the line is not a note yet")
        val old = app
        rule.runOnUiThread { app.goingAway() }; idle()
        assertTrue(old.file!!.dirty); assertEquals(2, kept().size)
        val copy = dir.listFiles()!!.first { it.name.endsWith(".pdf") }
        assertEquals(1, Pdf.open(copy).use { it.view.notes(0).size })
    }

    @Test fun aFileOpenedWithAPasswordIsNeverLeftWithoutIt() {
        rule.runOnUiThread { app.closeToHome(discard = true) }
        file = asset("leaf-test-11-password.pdf")
        rule.runOnUiThread { app.open(Uri.fromFile(file), password = "leaf-open") }
        rule.waitUntil(15_000) { app.file != null }; idle()
        rule.runOnUiThread { app.edit("Turning", { it.rotatePage(0, 90) }); }; idle()
        rule.runOnUiThread { app.goingAway() }; idle()
        assertTrue(f.dirty && f.locked); assertEquals(emptyList(), kept())
    }

    @Test fun aCopyThatStoppedLeafOnceWaitsForThePerson() {
        deletePage(); crash()
        val u = assertNotNull(app.unsaved.singleOrNull())
        PhoneRecovery(dir).markTried(u)
        rule.activityRule.scenario.recreate()
        rule.waitUntil(15_000) { app.unsaved.singleOrNull()?.tried == true }
        rule.runOnUiThread { app.carryOn(u.id) }; idle()
        assertEquals(null, app.file); waitFor("Get my changes back")
    }

    @Test fun changesAlreadyInTheFileAreNotOfferedAsUnsaved() {
        deletePage(); crash()
        app.unsaved.single().copy.copyTo(file, overwrite = true) // Leaf was closed right after the save was written
        rule.onNodeWithText("Get my changes back").performClick()
        rule.waitUntil(15_000) { app.file != null }; idle()
        assertTrue(!f.dirty && !f.separate); assertEquals(10, f.doc.view.pageCount); assertEquals(emptyList(), kept())
    }

    @Test fun halfWrittenLeftoversAreCleanedUp() {
        dir.mkdirs(); File(dir, "1.pdf").writeText("x"); File(dir, "2.json").writeText("{"); File(dir, "3.json").writeText(JSONObject().put("uri", "a").put("name", "b").put("at", System.currentTimeMillis()).toString())
        assertEquals(0, PhoneRecovery(dir).find().size); assertEquals(emptyList(), kept())
    }
}
