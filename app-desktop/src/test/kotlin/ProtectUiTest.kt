import leaf.app.AppState
import leaf.pdf.Protection
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Protect page and the password prompt when opening: choosing, validating, naming, running, and forgetting passwords. */
class ProtectUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir(): File = Files.createTempDirectory("leaf-protect-ui").toFile().also { it.deleteOnExit() }
    private fun copy(name: String = "Plot plan.pdf"): File = File(dir(), name).also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(f: File = copy()) = AppState().also { it.openProtect(); it.setProtectSource(f, wait = true) }

    @Test fun startsWithTheShownTabAndReadsWhatProtectsIt() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.openProtect(); idle(s)
        assertEquals(f, s.protectSource?.file); assertEquals(Protection.None, s.protectSource?.protection); assertEquals(0, s.protectMode)
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun addingNeedsAMatchingPasswordAndSaysWhyInPlainWords() {
        val s = ready()
        assertEquals("Type a password to open the file.", s.addProtectProblem())
        s.protectPassword = "garden-gate-7"; assertEquals("The two passwords are not the same.", s.addProtectProblem())
        s.protectRepeat = "garden-gate-7"; assertNull(s.addProtectProblem())
        s.protectLimit = true; assertEquals("Untick at least one thing people may do, or turn the limits off.", s.addProtectProblem())
        s.protectCanCopy = false; assertEquals("Choose a second password for changing the limits.", s.addProtectProblem())
        s.protectOwner = "garden-gate-7"; assertTrue(s.addProtectProblem()!!.contains("must be different"))
        s.protectOwner = "owner-key-9"; assertNull(s.addProtectProblem())
        s.protectPassword = ""; s.protectRepeat = ""; assertNull(s.addProtectProblem(), "limits alone need no password to open")
    }

    @Test fun aProtectedCopyIsMadeNextToTheOriginalAndPasswordsAreForgotten() {
        val f = copy(); val before = f.readBytes(); val s = ready(f)
        s.protectPassword = "garden-gate-7"; s.protectRepeat = "garden-gate-7"
        assertEquals(File(f.parentFile, "Plot plan (protected).pdf"), s.protectTarget())
        s.addPassword(wait = true)
        val d = s.protectDone; assertNotNull(d); assertFalse(d.removed)
        assertEquals(Protection.NeedsPassword, leaf.pdf.jvm.PdfBoxTools.protection(d.file))
        assertTrue(before.contentEquals(f.readBytes())); assertEquals("", s.protectPassword); assertEquals("", s.protectRepeat)
        assertEquals("Plot plan (protected) 2.pdf", s.protectTarget()!!.name)
    }

    @Test fun anAlreadyProtectedFileIsRefusedWithAnExplanationAndRemoveWorks() {
        val f = copy(); val locked = File(f.parentFile, "locked.pdf"); leaf.pdf.jvm.PdfBoxTools.addPassword(f, "has-pass-12", "", leaf.pdf.PdfPermissions(), locked)
        val s = AppState(); s.openProtect(); s.setProtectSource(locked, wait = true)
        assertEquals(Protection.NeedsPassword, s.protectSource?.protection); assertTrue(s.addProtectProblem()!!.contains("already has a password"))
        s.chooseProtectMode(1); s.protectRemoveWith = "wrong"; s.removePassword(wait = true)
        assertEquals("That password is not right.", s.message?.body); assertNull(s.protectDone)
        s.protectRemoveWith = "has-pass-12"; s.removePassword(wait = true)
        val d = s.protectDone; assertNotNull(d); assertTrue(d.removed); assertEquals("locked (unprotected).pdf", d.file.name)
        assertEquals(Protection.None, leaf.pdf.jvm.PdfBoxTools.protection(d.file)); assertEquals("", s.protectRemoveWith)
    }

    @Test fun openingAProtectedFileAsksForThePasswordAndOpensAWorkingCopy() {
        val f = copy(); val locked = File(f.parentFile, "secret.pdf"); leaf.pdf.jvm.PdfBoxTools.addPassword(f, "open-sesame-1", "", leaf.pdf.PdfPermissions(), locked)
        val before = locked.readBytes(); val s = AppState()
        s.open(locked, wait = true)
        assertEquals(locked, s.passwordPrompt?.file); assertFalse(s.passwordPrompt!!.wrong); assertTrue(s.tabs.isEmpty(), "no tab and no error message yet"); assertNull(s.message)
        s.openWithPassword(locked, "nope", wait = true)
        assertTrue(s.passwordPrompt!!.wrong); assertTrue(s.tabs.isEmpty())
        s.openWithPassword(locked, "open-sesame-1", wait = true)
        assertNull(s.passwordPrompt); assertEquals(1, s.tabs.size); assertEquals(11, s.doc!!.view.pageCount)
        assertNull(s.tabs.first().file, "a working copy: there is no file to save over"); assertTrue(before.contentEquals(locked.readBytes()))
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun cancellingThePromptAndSwitchingPagesWorks() {
        val f = copy(); val locked = File(f.parentFile, "s.pdf"); leaf.pdf.jvm.PdfBoxTools.addPassword(f, "open-sesame-1", "", leaf.pdf.PdfPermissions(), locked)
        val s = AppState(); s.open(locked, wait = true); s.cancelPasswordPrompt(); assertNull(s.passwordPrompt)
        s.openProtect(); s.openConvert(); assertFalse(s.protectOpen); s.openProtect(); assertFalse(s.convertOpen); s.openOcr(); assertFalse(s.protectOpen)
        s.openProtect(); s.protectPassword = "x"; s.closeProtect(); assertFalse(s.protectOpen); assertEquals("", s.protectPassword)
    }

    @Test fun badFilesGetPlainMessages() {
        val s = AppState(); s.openProtect(); assertNull(s.protectTarget())
        s.setProtectSource(File("nope.txt")); assertEquals("That is not a PDF", s.message?.title)
        val junk = File.createTempFile("junk", ".pdf").also { it.writeText("x"); it.deleteOnExit() }
        s.setProtectSource(junk, wait = true); assertTrue(s.message!!.body.contains("damaged")); assertNull(s.protectSource)
    }
}
