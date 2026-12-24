package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.RepairResult
import leaf.pdf.jvm.Pdf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Repair a damaged PDF (F060): from the Tools list, and from the message when a file will not open. */
@RunWith(AndroidJUnit4::class)
class PhoneRepairTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(30_000) { shows(text) }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun report() = inst.context.assets.open("leaf-test-1-report.pdf").use { it.readBytes() }
    private fun made(name: String, bytes: ByteArray) = File(rule.activity.cacheDir, name).also { it.writeBytes(bytes) }

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true); app.repairState = null } }

    @Test fun aFileWithABrokenIndexIsRebuiltSavedAndOpened() {
        val bad = String(report(), Charsets.ISO_8859_1).replace(Regex("startxref\\s+\\d+"), "startxref\n999999").toByteArray(Charsets.ISO_8859_1)
        val x = made("broken index.pdf", bad)
        rule.goToTab("Tools"); tap("Repair a damaged PDF"); waitFor("Choose the damaged PDF")
        rule.runOnUiThread { app.repairState!!.choose(Uri.fromFile(x)) }; waitFor("broken index.pdf")
        tap("Make a repaired copy"); waitFor("Rebuilt: 11 of 11 pages kept")
        val out = File(rule.activity.cacheDir, "kept.pdf")
        rule.runOnUiThread { app.repairState!!.job.keep(app.files, Uri.fromFile(out)) }; waitFor("Saved.")
        assertEquals(11, Pdf.open(out).use { it.view.pageCount }); assertTrue(bad.contentEquals(x.readBytes()), "the damaged file is unchanged")
        tap("Open it"); waitFor("Page 1 of 11")
    }

    @Test fun aFileThatWillNotOpenOffersRepairWhichSaysWhenItCannotHelp() {
        rule.runOnUiThread { app.open(Uri.fromFile(made("junk.pdf", "this is only some text".toByteArray()))) }
        waitFor("Could not open this file"); tap("Try to repair it")
        waitFor("junk.pdf"); tap("Make a repaired copy"); waitFor("Could not finish"); assertTrue(shows("too damaged"))
        tap("OK"); assertTrue(shows("Make a repaired copy"))
    }

    @Test fun aFileThatIsNotAPdfByNameIsNotOfferedRepair() {
        rule.runOnUiThread { app.open(Uri.fromFile(made("notes.txt", "hello".toByteArray()))) }
        waitFor("Could not open this file"); assertTrue(!shows("Try to repair it"))
    }

    @Test fun theDoneMessageNamesWhatIsMissing() {
        val r = RepairResult(5, 3, listOf(1, 3), 1)
        assertEquals("Rebuilt: 3 of 5 pages kept", repairTitle(r))
        assertTrue(repairDetail(r).startsWith("Left out because Leaf could not read them: pages 2, 4. 1 damaged picture was taken off"))
    }
}
