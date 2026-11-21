import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Opening and editing run in the background: the caller (the UI thread) must come back at once and nothing may be lost or doubled. */
class AppStateBackgroundTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private val bigger = File("../spikes/testdata/scan120-small.pdf") // 45 MB, git-ignored: the test is skipped where it is missing

    private fun waitIdle(s: AppState) {
        val end = System.nanoTime() + 60_000_000_000L
        while (s.busy != null) { check(System.nanoTime() < end) { "still busy after 60 s: ${s.busy}" }; Thread.sleep(5) }
    }

    @Test fun anEditReturnsAtOnceRunsInTheBackgroundAndASecondClickIsIgnored() {
        if (!bigger.exists()) return
        val s = AppState()
        s.open(bigger, wait = true)
        val before = s.doc!!.revision
        val t0 = System.nanoTime()
        s.rotate()
        val calledFor = (System.nanoTime() - t0) / 1_000_000
        assertTrue(calledFor < 150, "rotate() should return at once, took $calledFor ms")
        assertEquals("Turning the page", s.busy, "the work is still running when the call returns")
        s.rotate(); s.deletePage(); s.undo() // clicks while busy are ignored, not queued and not doubled
        waitIdle(s)
        assertEquals(before + 1, s.doc!!.revision, "exactly one edit happened")
        assertTrue(s.doc!!.dirty)
        s.undo(); waitIdle(s)
        assertFalse(s.doc!!.dirty, "undo went back to the saved state")
        s.doc!!.close()
    }

    @Test fun editsApplyAndTheStateIsConsistentAfterwards() {
        val s = AppState()
        s.open(report, wait = true)
        s.rotate(); waitIdle(s)
        assertEquals(1, s.revision); assertTrue(s.doc!!.canUndo)
        val pages = s.doc!!.view.pageCount
        s.deletePage(); waitIdle(s)
        assertEquals(pages - 1, s.doc!!.view.pageCount)
        s.undo(); waitIdle(s)
        assertEquals(pages, s.doc!!.view.pageCount)
        assertNull(s.message)
        s.doc!!.close()
    }

    @Test fun anUnreadableFileLeavesTheOpenDocumentAlone() {
        val s = AppState()
        s.open(report, wait = true)
        val bad = File.createTempFile("not-a-pdf", ".pdf").also { it.writeText("this is not a pdf") }
        s.open(bad); waitIdle(s)
        assertEquals("Could not open this file", s.message?.title)
        assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName, "the document that was open is still open")
        assertTrue(s.doc!!.view.render(0, 100).width == 100, "and still works")
        s.doc!!.close(); bad.delete()
    }

    @Test fun openingAnotherFileGoesInANewTabAndKeepsTheOldOne() {
        val s = AppState()
        s.open(report, wait = true)
        val old = s.doc!!
        s.open(form); waitIdle(s)
        assertEquals("leaf-test-2-form.pdf", s.doc!!.sourceName)
        assertEquals(2, s.tabs.size)
        assertEquals(100, old.view.render(0, 100).width, "the first file is still open and works")
        s.open(report); assertEquals(2, s.tabs.size, "the same file is never opened twice"); assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName)
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun unsavedEditsAreSafeWhenAnotherFileOpensAndAskingHappensOnClose() {
        val s = AppState()
        s.open(report, wait = true)
        s.rotate(); waitIdle(s)
        s.open(form); waitIdle(s)
        assertNull(s.askDiscard, "opening in a new tab loses nothing, so there is nothing to ask")
        assertTrue(s.tabs[0].doc.dirty); assertEquals(2, s.tabs.size)
        s.closeTab(s.tabs[0])
        assertNotNull(s.askDiscard, "closing the tab with changes asks first")
        assertEquals(2, s.tabs.size)
        s.askDiscard!!.invoke(); s.askDiscard = null
        assertEquals(1, s.tabs.size); assertEquals("leaf-test-2-form.pdf", s.doc!!.sourceName)
        s.tabs.toList().forEach { it.close() }
    }

    /** Closing the window while a save or edit runs must not cut it off: the app exits once the work has finished. */
    @Test fun closingTheWindowMidEditWaitsForTheEditToFinish() {
        val s = AppState()
        s.open(report, wait = true)
        val exited = java.util.concurrent.CountDownLatch(1)
        s.rotate()
        s.runWhenIdle { exited.countDown() }
        assertTrue(exited.await(10, java.util.concurrent.TimeUnit.SECONDS), "exit was never requested after the edit")
        assertNull(s.busy)
        assertEquals(1, s.doc!!.revision, "the edit completed before the exit request ran")
        s.doc!!.close()
    }

    /** The race that matters: asking at every moment around the end of an edit must always run the action exactly once. */
    @Test fun anExitRequestAtAnyMomentAroundTheEndOfAnEditIsNeverLost() {
        val s = AppState()
        s.open(report, wait = true)
        repeat(25) { round ->
            val ran = java.util.concurrent.atomic.AtomicInteger()
            s.rotate()
            Thread.sleep((round * 8).toLong()) // sweeps the request from "long before" to "after" the end of the edit
            s.runWhenIdle { ran.incrementAndGet() }
            val end = System.nanoTime() + 10_000_000_000L
            while (ran.get() == 0 && System.nanoTime() < end) Thread.sleep(5)
            assertEquals(1, ran.get(), "round $round: the action must run exactly once")
            waitIdle(s)
        }
        s.doc!!.close()
    }
}


/** Dropping files on the window goes through the same open path, and wrong drops say why nothing opened. */
class DropTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun waitIdle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }

    @Test fun onePdfOpens() {
        val s = AppState(); s.openDropped(listOf(report)); waitIdle(s)
        assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName); s.doc!!.close()
    }
    @Test fun severalFilesAreRefusedWithAReason() {
        val s = AppState(); s.openDropped(listOf(report, form))
        assertEquals("Drop one PDF at a time", s.message?.title); assertNull(s.doc)
    }
    @Test fun aNonPdfAndAFolderAreRefusedWithAReason() {
        val s = AppState(); val txt = File.createTempFile("note", ".xyz") // a kind Leaf cannot turn into a PDF (.txt now opens as a converted PDF)
        s.openDropped(listOf(txt)); assertEquals("That is not a PDF", s.message?.title)
        s.message = null; s.openDropped(listOf(txt.parentFile)); assertEquals("That is not a PDF", s.message?.title)
        assertNull(s.doc); txt.delete()
    }
    @Test fun aDropOverUnsavedEditsOpensANewTabAndLosesNothing() {
        val s = AppState(); s.open(report, wait = true); s.rotate(); waitIdle(s)
        s.openDropped(listOf(form)); waitIdle(s)
        assertNull(s.askDiscard); assertEquals(2, s.tabs.size); assertTrue(s.tabs[0].doc.dirty)
        s.tabs.toList().forEach { it.close() }
    }
    @Test fun aDropWhileBusyTellsTheUser() {
        val big = File("../spikes/testdata/scan120-small.pdf") // a rotate here takes long enough to still be running; skipped where the file is missing
        if (!big.exists()) return
        val s = AppState(); s.open(big, wait = true); s.rotate()
        assertEquals("Turning the page", s.busy)
        s.openDropped(listOf(form))
        assertEquals("Leaf is busy", s.message?.title)
        waitIdle(s)
        assertEquals("scan120-small.pdf", s.doc!!.sourceName, "the drop did not open anything")
        assertEquals(1, s.tabs.size)
        s.doc!!.close()
    }
}
