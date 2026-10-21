import leaf.app.AppState
import leaf.app.RecoveryStore
import leaf.pdf.jvm.Pdf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Safety copies of unsaved work: kept while open, gone when saved or closed on purpose, offered after a crash and restored safely. */
class RecoveryUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir() = Files.createTempDirectory("leaf-rec-ui").toFile().also { it.deleteOnExit() }
    private fun copy(name: String = "Plan.pdf") = File(dir(), name).also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun files(root: File) = root.walkTopDown().filter { it.isFile && it.name.endsWith(".pdf") }.toList()

    /** A Leaf that opens [f], makes a change and dies (its lock is let go, the copies stay). */
    private fun crashed(f: File, root: File) {
        val store = RecoveryStore(root); val s = AppState(recoveryStore = store)
        s.open(f, wait = true); s.doc!!.deletePage(0); s.keepSafetyCopies(); store.simulateCrash()
    }

    @Test fun anUnsavedChangeIsKeptAndSavingOrClosingRemovesIt() {
        val f = copy(); val root = dir(); val store = RecoveryStore(root); val s = AppState(recoveryStore = store)
        s.open(f, wait = true); s.keepSafetyCopies(); assertTrue(files(root).isEmpty(), "nothing to keep while there are no changes")
        s.doc!!.rotatePage(0, 90); s.keepSafetyCopies(); assertEquals(1, files(root).size)
        s.doc!!.save(); s.keepSafetyCopies(); assertTrue(files(root).isEmpty(), "saved: nothing to keep")
        s.doc!!.rotatePage(0, 90); s.keepSafetyCopies(); assertEquals(1, files(root).size)
        s.closeActiveTab(); s.askDiscard!!.invoke(); assertTrue(files(root).isEmpty(), "closed on purpose: nothing to keep")
        store.endSession()
    }

    @Test fun endingOnPurposeLeavesNothingToOffer() {
        val f = copy(); val root = dir(); val store = RecoveryStore(root); val s = AppState(recoveryStore = store)
        s.open(f, wait = true); s.doc!!.rotatePage(0, 90); s.keepSafetyCopies(); assertEquals(1, files(root).size)
        s.endRecoverySession(); assertTrue(RecoveryStore(root).orphans().isEmpty()); assertTrue(files(root).isEmpty())
    }

    @Test fun aRunningLeafsCopiesAreNotOfferedToAnotherButACrashedOnesAre() {
        val f = copy(); val root = dir(); val store = RecoveryStore(root); val s = AppState(recoveryStore = store)
        s.open(f, wait = true); s.doc!!.rotatePage(0, 90); s.keepSafetyCopies()
        assertTrue(RecoveryStore(root).orphans().isEmpty(), "still alive (its lock is held)")
        store.simulateCrash()
        val found = RecoveryStore(root).orphans(); assertEquals(1, found.size); assertEquals("Plan.pdf", found[0].name); assertEquals(f.absoluteFile, found[0].original!!.absoluteFile)
    }

    @Test fun restoringBringsTheChangesBackNotSavedAndTheOriginalIsUntouched() {
        val f = copy(); val root = dir(); val before = f.readBytes()
        crashed(f, root)
        val s2 = AppState(recoveryStore = RecoveryStore(root)); s2.startRecovery(wait = true, everyMillis = 0)
        s2.restoreRecoverable(s2.recoverables.single(), wait = true); idle(s2)
        assertTrue(s2.recoverables.isEmpty()); assertEquals("Your changes are back", s2.message?.title)
        assertEquals(10, s2.doc!!.view.pageCount); assertTrue(s2.doc!!.dirty); assertTrue(before.contentEquals(f.readBytes()), "restoring wrote nothing")
        s2.doc!!.undo(); assertEquals(11, s2.doc!!.view.pageCount); assertFalse(s2.doc!!.dirty)
        s2.doc!!.redo(); s2.doc!!.save(); assertEquals(10, Pdf.open(f).use { it.view.pageCount })
        assertTrue(RecoveryStore(root).orphans().isEmpty(), "the used safety copy is gone")
    }

    @Test fun ifTheOriginalChangedMeanwhileTheChangesOpenAsASeparateCopy() {
        val f = copy(); val root = dir(); crashed(f, root)
        f.setLastModified(f.lastModified() + 60_000); val after = f.readBytes()
        val s2 = AppState(recoveryStore = RecoveryStore(root)); s2.startRecovery(wait = true, everyMillis = 0)
        s2.restoreRecoverable(s2.recoverables.single(), wait = true); idle(s2)
        assertEquals("Opened as a separate copy", s2.message?.title); assertEquals(10, s2.doc!!.view.pageCount); assertNull(s2.tabs.last().file)
        assertTrue(after.contentEquals(f.readBytes()))
    }

    @Test fun ifTheFileIsAlreadyOpenItIsNotOverwritten() {
        val f = copy(); val root = dir(); crashed(f, root)
        val s2 = AppState(recoveryStore = RecoveryStore(root)); s2.startRecovery(wait = true, everyMillis = 0); s2.open(f, wait = true)
        s2.restoreRecoverable(s2.recoverables.single(), wait = true); idle(s2)
        assertEquals(2, s2.tabs.size); assertEquals("Opened as a separate copy", s2.message?.title)
    }

    @Test fun throwingAwayRemovesTheCopyAndBrokenOrOldOnesAreCleanedUp() {
        val f = copy(); val root = dir(); crashed(f, root)
        val s2 = AppState(recoveryStore = RecoveryStore(root)); s2.startRecovery(wait = true, everyMillis = 0)
        assertEquals(1, s2.recoverables.size); s2.discardRecoverable(s2.recoverables[0]); assertTrue(s2.recoverables.isEmpty()); assertTrue(files(root).isEmpty())
        val bad = File(root, "999-1").also { it.mkdirs() }; File(bad, "1.properties").writeText("\u0000zz"); File(bad, "1.pdf").writeText("x")
        val old = File(root, "999-2").also { it.mkdirs() }; File(old, "1.pdf").writeBytes(report.readBytes())
        File(old, "1.properties").writeText("name=Old.pdf\noriginal=\nsavedAt=1000\n")
        val found = RecoveryStore(root).orphans(); assertTrue(found.isEmpty(), found.joinToString { it.name }); assertFalse(bad.exists()); assertFalse(old.exists())
    }

    @Test fun twoFilesAreBothKeptAndOfferedOldestFirst() {
        val a = copy("A.pdf"); val b = copy("B.pdf"); val root = dir(); val store = RecoveryStore(root); val s = AppState(recoveryStore = store)
        s.open(a, wait = true); s.doc!!.rotatePage(0, 90); s.keepSafetyCopies(); Thread.sleep(20)
        s.open(b, wait = true); s.doc!!.rotatePage(0, 90); s.keepSafetyCopies()
        store.simulateCrash(); assertEquals(listOf("A.pdf", "B.pdf"), RecoveryStore(root).orphans().map { it.name })
    }
}
