import leaf.pdf.PdfPermissions
import leaf.pdf.Protection
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Passwords and limits: adding them, proving they hold, removing them, and the refusals. */
class ProtectTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun dir() = Files.createTempDirectory("leaf-prot").toFile()
    private fun out(d: File = dir(), name: String = "o.pdf") = File(d, name)
    private val all = PdfPermissions()

    @Test fun aPasswordToOpenIsRequiredAndWorksAndTheEncryptionIsAes256() {
        val o = out(); PdfBoxTools.addPassword(report, "tomato-77", "", all, o)
        assertEquals(Protection.NeedsPassword, PdfBoxTools.protection(o))
        assertFailsWith<InvalidPasswordException> { Loader.loadPDF(o, "wrong") }
        assertFailsWith<InvalidPasswordException> { Loader.loadPDF(o) }
        Loader.loadPDF(o, "tomato-77").use { d ->
            assertEquals(11, d.numberOfPages)
            val sec = d.encryption.securityHandler.javaClass.simpleName; assertEquals("StandardSecurityHandler", sec)
            assertEquals(256, d.encryption.length); assertEquals(6, d.encryption.revision)
        }
        assertTrue(PdfBoxTools.passwordWorks(o, "tomato-77")); assertFalse(PdfBoxTools.passwordWorks(o, "Tomato-77"))
        assertFalse(String(o.readBytes(), Charsets.ISO_8859_1).contains("Allotment"), "page text is not readable in the file bytes")
    }

    @Test fun theProtectedFileStillHasTheSameWordsOnceOpened() {
        val o = out(); PdfBoxTools.addPassword(report, "pw-123456", "", all, o)
        val plain = Loader.loadPDF(report).use { org.apache.pdfbox.text.PDFTextStripper().getText(it) }
        val back = Loader.loadPDF(o, "pw-123456").use { org.apache.pdfbox.text.PDFTextStripper().getText(it) }
        assertEquals(plain, back)
    }

    @Test fun limitsOpenFreelyButForbidWhatWasUnticked() {
        val o = out(); PdfBoxTools.addPassword(report, "", "owner-pw-1", PdfPermissions(print = false, copyText = false, edit = false, fillForms = true), o)
        assertEquals(Protection.Restricted, PdfBoxTools.protection(o))
        Loader.loadPDF(o, "").use { d ->
            val p = d.currentAccessPermission
            assertFalse(p.canPrint()); assertFalse(p.canExtractContent()); assertFalse(p.canModify()); assertTrue(p.canFillInForm()); assertTrue(p.canExtractForAccessibility())
            assertFalse(p.isOwnerPermission)
        }
        Loader.loadPDF(o, "owner-pw-1").use { assertTrue(it.currentAccessPermission.isOwnerPermission) }
    }

    @Test fun openPasswordAndLimitsTogether() {
        val o = out(); PdfBoxTools.addPassword(report, "open-me-1", "owner-me-2", PdfPermissions(print = false), o)
        assertEquals(Protection.NeedsPassword, PdfBoxTools.protection(o))
        Loader.loadPDF(o, "open-me-1").use { assertFalse(it.currentAccessPermission.canPrint()); assertTrue(it.currentAccessPermission.canExtractContent()) }
    }

    @Test fun removingNeedsTheRightPasswordAndGivesAnOpenableCopy() {
        val d = dir(); val locked = out(d, "locked.pdf"); PdfBoxTools.addPassword(report, "secret-99", "", all, locked)
        val before = locked.readBytes()
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.removePassword(locked, "nope", out(d, "x.pdf")) }
        assertEquals("That password is not right.", e.message); assertFalse(out(d, "x.pdf").exists())
        val open = out(d, "open.pdf"); PdfBoxTools.removePassword(locked, "secret-99", open)
        assertEquals(Protection.None, PdfBoxTools.protection(open)); assertEquals(11, Pdf.open(open).use { it.view.pageCount })
        assertTrue(before.contentEquals(locked.readBytes()), "the protected original is untouched")
        assertFalse(File(open.path + ".leaf-tmp").exists())
    }

    @Test fun theOpenPasswordCannotRemoveLimitsOnlyTheOwnerPasswordCan() {
        val d = dir(); val f = out(d, "lim.pdf"); PdfBoxTools.addPassword(report, "open-me-1", "owner-me-2", PdfPermissions(copyText = false), f)
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.removePassword(f, "open-me-1", out(d, "a.pdf")) }
        assertTrue(e.message!!.contains("owner password"), e.message); assertFalse(out(d, "a.pdf").exists())
        PdfBoxTools.removePassword(f, "owner-me-2", out(d, "b.pdf")); assertEquals(Protection.None, PdfBoxTools.protection(out(d, "b.pdf")))
    }

    @Test fun aFileWithOnlyAnOpenPasswordIsUnlockedByThatPassword() {
        // a password-only file: the open password may also be the owner password in other apps; Leaf-made ones with no limits use one password for both
        val d = dir(); val f = out(d, "only.pdf"); PdfBoxTools.addPassword(report, "just-open-1", "", all, f)
        PdfBoxTools.removePassword(f, "just-open-1", out(d, "u.pdf")); assertEquals(Protection.None, PdfBoxTools.protection(out(d, "u.pdf")))
    }

    @Test fun formFilesKeepTheirFieldsThroughProtectAndRemove() {
        val d = dir(); val p = out(d, "p.pdf"); PdfBoxTools.addPassword(form, "form-pw-1", "", all, p)
        val u = out(d, "u.pdf"); PdfBoxTools.removePassword(p, "form-pw-1", u)
        val n = { f: File -> Loader.loadPDF(f).use { it.documentCatalog.acroForm?.fields?.size ?: -1 } }
        assertTrue(n(form) > 0); assertEquals(n(form), n(u))
    }

    @Test fun readingAProtectedFileGivesAnUnprotectedWorkingCopyWithNoFile() {
        val o = out(); PdfBoxTools.addPassword(report, "read-me-12", "", all, o); val before = o.readBytes()
        val doc = Pdf.openProtected(o, "read-me-12")
        doc.use { assertEquals(11, it.view.pageCount); assertEquals("o.pdf", it.sourceName) }
        assertEquals("That password is not right.", assertFailsWith<IllegalArgumentException> { Pdf.openProtected(o, "bad") }.message)
        assertTrue(before.contentEquals(o.readBytes()))
    }

    @Test fun refusalsArePlain() {
        val d = dir(); val ok = out(d, "ok.pdf")
        fun say(f: () -> Unit) = assertFailsWith<IllegalArgumentException> { f() }.message!!
        assertTrue(say { PdfBoxTools.addPassword(report, "", "", all, ok) }.contains("Type a password, or limit"))
        assertTrue(say { PdfBoxTools.addPassword(report, "a-pass-1", "", PdfPermissions(print = false), ok) }.contains("second password"))
        assertTrue(say { PdfBoxTools.addPassword(report, "same-1234", "same-1234", PdfPermissions(print = false), ok) }.contains("must be different"))
        assertTrue(say { PdfBoxTools.addPassword(report, "x-pass-12", "", all, report) }.contains("already exists"))
        val taken = out(d, "taken.pdf").also { it.writeText("x") }
        assertTrue(say { PdfBoxTools.addPassword(report, "x-pass-12", "", all, taken) }.contains("already exists"))
        val locked = out(d, "l.pdf"); PdfBoxTools.addPassword(report, "lock-pass-1", "", all, locked)
        assertTrue(say { PdfBoxTools.addPassword(locked, "other-pass-1", "", all, ok) }.contains("already has a password"))
        assertTrue(say { PdfBoxTools.removePassword(report, "", ok) }.contains("nothing to remove"))
        assertFalse(ok.exists())
    }
}
