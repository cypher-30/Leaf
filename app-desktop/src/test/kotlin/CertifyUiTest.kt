import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Sign with a certificate panel's behaviour: opening, reading signatures, certificate and password checks, signing a copy, making a certificate. */
class CertifyUiTest {
    private val dir = Files.createTempDirectory("leaf-certify-ui").toFile().also { it.deleteOnExit() }
    private fun copy(name: String, to: String = name): File = File("../testdata/$name").copyTo(File(dir, to), overwrite = true)
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun checked(s: AppState) { val t = s.active!!; val end = System.nanoTime() + 20_000_000_000L; while (t.certChecks == null && t.certCheckError == null && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } } }
    private fun opened(name: String = "leaf-test-1-report.pdf") = AppState().also { it.open(copy(name), wait = true); it.openCert(); checked(it) }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-certify-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openCert()); assertTrue(s.certAfterOpen)
        s.open(copy("leaf-test-1-report.pdf"), wait = true); assertTrue(s.certOpen); assertFalse(s.certAfterOpen); close(s)
    }

    @Test fun anUnsignedFileHasNoSignaturesAndASignedOneIsRead() {
        val a = opened(); assertTrue(a.active!!.certChecks!!.isEmpty()); close(a)
        val b = opened("leaf-test-6-signed.pdf"); val c = b.active!!.certChecks!!.single()
        assertTrue(c.valid, c.problem); assertEquals("Leaf Test Signer", c.signer); assertEquals("Approved for the test", c.reason); close(b)
    }

    @Test fun aWrongPasswordIsRefusedAndTheRightOneShowsTheOwner() {
        val s = opened(); val t = s.active!!
        s.chooseCertFile(copy("leaf-test-6-signer.pfx"))
        t.certPassword = "wrong"; s.readCertOwner(); assertNull(t.certOwner); assertTrue(t.certError!!.contains("password is right"), t.certError)
        t.certPassword = "test1234"; s.readCertOwner(); assertEquals("Leaf Test Signer", t.certOwner); assertNull(t.certError); close(s)
    }

    @Test fun aSignedCopyIsWrittenNextToTheOriginalAndTheOriginalIsUntouched() {
        val s = opened(); val t = s.active!!; val orig = t.file!!; val before = orig.readBytes()
        s.chooseCertFile(copy("leaf-test-6-signer.pfx")); t.certPassword = "test1234"; s.readCertOwner()
        t.certReason = "OK"; s.signWithCert(wait = true)
        val done = t.certDone; assertNotNull(done, t.certError); assertEquals("leaf-test-1-report (signed).pdf", done.name); assertEquals(orig.parentFile, done.parentFile)
        assertTrue(before.contentEquals(orig.readBytes()), "the original is not changed")
        assertTrue(leaf.pdf.jvm.PdfBoxTools.checkSignatures(done).single().valid)
        // signing again does not overwrite the first copy
        t.certPassword = "test1234"; s.signWithCert(wait = true); assertEquals("leaf-test-1-report (signed) 2.pdf", t.certDone!!.name); close(s)
    }

    @Test fun aBoxIsNeededWhenTheSignatureIsToShowOnThePage() {
        val s = opened(); val t = s.active!!
        s.chooseCertFile(copy("leaf-test-6-signer.pfx")); t.certPassword = "test1234"; s.readCertOwner()
        t.certWhere = 1; s.signWithCert(wait = true); assertTrue(t.certError!!.contains("Drag a box"), t.certError); assertNull(t.certDone)
        s.placeCertBox(0, 0.5f, 0.85f, 0.9f, 0.95f); s.signWithCert(wait = true); assertNotNull(t.certDone, t.certError); close(s)
    }

    @Test fun unsavedChangesGoIntoTheSignedCopy() {
        val s = opened(); val t = s.active!!
        s.rotate(); idle(s)
        s.chooseCertFile(copy("leaf-test-6-signer.pfx")); t.certPassword = "test1234"; s.readCertOwner(); s.signWithCert(wait = true)
        val done = t.certDone!!
        leaf.pdf.jvm.Pdf.open(done).use { val z = it.view.pageSize(0); assertTrue(z.widthPt > z.heightPt, "the turned page is now wider than tall") }; close(s)
    }

    @Test fun makingACertificateChoosesItAndRefusesBadInput() {
        val s = opened(); val t = s.active!!
        t.certMakeName = "Wanjiru Kamau"; t.certMakePassword = "ab"; s.makeCert(); assertTrue(t.certError!!.contains("at least 4"), t.certError); assertNull(t.certPfx)
        t.certMakePassword = "secret1"; s.makeCert(); assertNull(t.certError)
        assertEquals("Wanjiru Kamau", t.certOwner); assertTrue(t.certPfx!!.path.contains("certificates")); assertTrue(t.certNote!!.contains("will not know who made it"), t.certNote); close(s)
    }

    @Test fun aSignedFileIsNeverSavedOver() {
        val s = AppState(); val f = copy("leaf-test-6-signed.pdf", "keep-signed.pdf"); val before = f.readBytes()
        s.open(f, wait = true); val t = s.active!!
        val end = System.nanoTime() + 20_000_000_000L; while (!t.signedFile && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } }
        assertTrue(t.signedFile, "the tab knows the file is signed")
        s.rotate(); idle(s); assertTrue(s.askSignedEdit != null, "asks before the first change (F034)"); s.answerSignedEdit(true); idle(s); assertTrue(t.doc.dirty)
        s.save(); idle(s)
        assertTrue(before.contentEquals(f.readBytes()), "the signed file on disk is untouched")
        assertTrue(s.message!!.title.contains("signed"), s.message?.title); assertTrue(t.doc.dirty, "the change is still unsaved, not lost")
        val copyTo = File(dir, "changed copy.pdf"); s.saveCopy(copyTo); idle(s); assertTrue(copyTo.isFile && copyTo.length() > 0)
        close(s)
    }

    @Test fun anUnsignedFileIsSavedAsBefore() {
        val s = AppState(); val f = copy("leaf-test-1-report.pdf", "plain-save.pdf"); s.open(f, wait = true); val t = s.active!!
        Thread.sleep(300); s.rotate(); idle(s); s.save(); idle(s)
        assertFalse(t.doc.dirty, "saved"); assertNull(s.message); close(s)
    }

    @Test fun escClosesThePanel() { val s = opened(); assertTrue(s.escapePanel()); assertFalse(s.certOpen); close(s) }
}
