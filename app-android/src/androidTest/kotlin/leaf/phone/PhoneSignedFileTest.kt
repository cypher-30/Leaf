package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.jvm.PdfBoxTools
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Files with a certificate signature: never written over (F034), and what Check signatures says about them (F035). */
@RunWith(AndroidJUnit4::class)
class PhoneSignedFileTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val f get() = app.file!!

    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }
    private fun asset(name: String) = File(testDir(rule.activity), "sig-$name").also { o -> inst.context.assets.open(name).use { i -> o.outputStream().use { i.copyTo(it) } } }
    private fun open(x: File, password: String? = null) { rule.runOnUiThread { app.open(Uri.fromFile(x), password) }; rule.waitUntil(20_000) { app.file != null && app.opening == null }; rule.waitForIdle() }
    private fun deletePage() { rule.runOnUiThread { app.edit("Deleting", { it.deletePage(1) }) }; rule.waitUntil(20_000) { app.busy == null }; rule.waitForIdle() }

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true) } }
    @After fun close() { rule.runOnUiThread { app.closeToHome(discard = true) }; PhoneRecovery.settle() }

    @Test fun saveNeverWritesOverASignedFile() {
        val x = asset("leaf-test-6-signed.pdf"); val before = x.readBytes()
        open(x); rule.waitUntil(20_000) { f.signed }
        assertFalse(f.dirty, "opening it is not a change")
        deletePage(); waitFor("This file is signed")
        rule.runOnUiThread { app.save() }; waitFor("Save a copy instead?"); waitFor("certificate signature")
        assertTrue(before.contentEquals(x.readBytes())); assertTrue(f.dirty, "the change is still there, not lost")
        // the copy counts as saved, so leaving does not ask again; a later change does
        val copy = File(testDir(rule.activity), "sig-copy.pdf")
        rule.runOnUiThread { app.saveCopy(Uri.fromFile(copy)) }; rule.waitUntil(20_000) { app.busy == null }; rule.waitForIdle()
        assertTrue(copy.length() > 0); assertFalse(f.dirty)
        deletePage(); assertTrue(f.dirty)
        rule.runOnUiThread { app.closeToHome() }; waitFor("saving over it would break its signature")
        rule.runOnUiThread { app.stayOnFile() }
        assertTrue(before.contentEquals(x.readBytes()))
    }

    @Test fun aSaveQuickerThanTheLookAfterOpeningIsRefusedToo() {
        val x = asset("leaf-test-6-signed.pdf"); val before = x.readBytes()
        open(x); rule.waitUntil(20_000) { f.signed }
        deletePage()
        rule.runOnUiThread { f.signed = false; app.save() } // as if the look had not finished
        waitFor("Save a copy instead?"); waitFor("certificate signature")
        assertTrue(before.contentEquals(x.readBytes())); assertTrue(f.signed && f.dirty)
    }

    private fun check() { rule.moreItem("Check signatures"); rule.waitUntil(20_000) { !shows("Checking the signatures") } }

    @Test fun checkSignaturesSaysWhoSignedAndWhatItCannotTell() {
        open(asset("leaf-test-6-signed.pdf")); check()
        for (t in listOf("This signature matches the file.", "Signed by Leaf Test Signer", "Approved for the test", "Nairobi", "has not been changed", "Nothing was added", "Android does not know who issued")) assertTrue(shows(t), t)
    }

    @Test fun aChangedSignedFileCannotBeTrusted() {
        val x = asset("leaf-test-6-signed.pdf"); val b = x.readBytes(); b[12] = (b[12] + 1).toByte(); x.writeBytes(b) // in the comment line at the top
        open(x); check()
        assertTrue(shows("This signature cannot be trusted.")); assertTrue(shows("does not match the file")); assertFalse(shows("Nothing was added"))
    }

    @Test fun unsignedAndLockedFilesSaySo() {
        open(asset("leaf-test-1-report.pdf")); check(); assertTrue(shows("This file has no certificate signatures."))
        rule.runOnUiThread { app.closeToHome(discard = true) }; rule.waitForIdle()
        open(asset("leaf-test-11-password.pdf"), "leaf-open"); check(); assertTrue(shows("opened with a password")); assertFalse(shows("no certificate signatures"))
    }

    @Test fun aSecondSignatureLeavesTheFirstOneMatching() {
        val x = asset("leaf-test-6-signed.pdf"); val two = File(testDir(rule.activity), "sig-two.pdf"); val pfx = File(testDir(rule.activity), "sig-ann.pfx")
        PdfBoxTools.makeCertificate("Ann Other", "test1234", pfx); PdfBoxTools.signFile(x, two, pfx, "test1234", 0, null, "", "")
        open(two); check()
        assertTrue(shows("All 2 signatures match the file.")); assertTrue(shows("Signed by Ann Other")); assertTrue(shows("such as the next signature"))
        assertEquals(2, PdfBoxTools.checkSignatures(two).size)
    }
}
