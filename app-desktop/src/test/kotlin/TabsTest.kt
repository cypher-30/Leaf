import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tabs: several files open at once, each with its own place, zoom, edits and search, and closing never loses work silently. */
class TabsTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun three(): AppState = AppState().also { it.open(report, wait = true); it.open(form, wait = true); it.open(scan, wait = true) }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun newestTabIsShownAndTabsKeepTheirOrder() {
        val s = three()
        assertEquals(listOf("leaf-test-1-report.pdf", "leaf-test-2-form.pdf", "leaf-test-3-scan.pdf"), s.tabs.map { it.name })
        assertEquals("leaf-test-3-scan.pdf", s.doc!!.sourceName)
        done(s)
    }

    @Test fun eachTabKeepsItsOwnPlaceZoomAndEdits() {
        val s = three()
        s.show(s.tabs[0]); s.zoom = 2f; s.currentPage = 4; s.rotate(); idle(s)
        s.show(s.tabs[1]); assertEquals(leaf.app.DEFAULT_ZOOM, s.zoom); assertEquals(0, s.currentPage); assertEquals(0, s.revision); assertFalse(s.doc!!.dirty)
        s.show(s.tabs[0]); assertEquals(2f, s.zoom); assertEquals(4, s.currentPage); assertEquals(1, s.revision); assertTrue(s.doc!!.dirty)
        assertTrue(s.anyDirty)
        done(s)
    }

    @Test fun homeKeepsEveryTabOpen() {
        val s = three()
        s.showHome(); assertNull(s.activeId); assertNull(s.doc); assertEquals(3, s.tabs.size)
        s.cycleTab(1); assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName, "from Home, next goes to the first tab")
        s.showHome(); s.cycleTab(-1); assertEquals("leaf-test-3-scan.pdf", s.doc!!.sourceName, "from Home, previous goes to the last tab")
        done(s)
    }

    @Test fun cyclingWrapsAround() {
        val s = three()
        s.cycleTab(1); assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName)
        s.cycleTab(-1); assertEquals("leaf-test-3-scan.pdf", s.doc!!.sourceName)
        s.cycleTab(-1); assertEquals("leaf-test-2-form.pdf", s.doc!!.sourceName)
        done(s)
    }

    @Test fun closingTheShownTabShowsItsNeighbourAndTheLastOneShowsHome() {
        val s = three()
        s.show(s.tabs[1]); s.closeTab(s.tabs[1])
        assertEquals(2, s.tabs.size); assertEquals("leaf-test-3-scan.pdf", s.doc!!.sourceName, "the tab that took its place")
        s.closeTab(s.tabs[1]); assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName, "closing the last one shows the one before")
        s.closeTab(s.tabs[0]); assertNull(s.doc); assertNull(s.activeId); assertEquals(0, s.tabs.size)
    }

    @Test fun closingAnotherTabLeavesTheShownOneAlone() {
        val s = three()
        val shown = s.activeId
        s.closeTab(s.tabs[0]); assertEquals(shown, s.activeId); assertEquals(2, s.tabs.size)
        done(s)
    }

    @Test fun aTabWithChangesAsksBeforeClosingAndKeepingEditingKeepsIt() {
        val s = three()
        s.show(s.tabs[1]); s.rotate(); idle(s)
        s.closeTab(s.tabs[1]); assertNotNull(s.askDiscard)
        s.askDiscard = null // "Keep editing"
        assertEquals(3, s.tabs.size); assertTrue(s.tabs[1].doc.dirty)
        done(s)
    }

    @Test fun closingIsRefusedWhileLeafIsBusy() {
        val big = File("../spikes/testdata/scan120-small.pdf")
        if (!big.exists()) return
        val s = AppState(); s.open(big, wait = true); s.open(report, wait = true)
        s.show(s.tabs[0]); s.rotate()
        s.closeTab(s.tabs[1])
        assertEquals("Leaf is busy", s.message?.title); assertEquals(2, s.tabs.size)
        idle(s); done(s)
    }

    @Test fun anEditOnlyChangesTheTabItWasMadeIn() {
        val s = three()
        s.show(s.tabs[0]); s.rotate(); idle(s)
        s.show(s.tabs[1])
        assertFalse(s.doc!!.dirty); assertFalse(s.doc!!.canUndo)
        done(s)
    }

    @Test fun savingAFileThatIsOpenTwiceCannotHappenBecauseItIsOnlyOpenOnce() {
        val s = AppState(); s.open(report, wait = true); s.open(File("../testdata/../testdata/leaf-test-1-report.pdf"), wait = true)
        assertEquals(1, s.tabs.size)
        done(s)
    }

    @Test fun eachTabHasItsOwnPictureCacheAndLeavingATabFreesIt() {
        val s = three()
        val a = s.tabs[0]; val b = s.tabs[1]
        assertTrue(a.cache !== b.cache)
        s.show(a); a.cache.put("k", androidx.compose.ui.graphics.ImageBitmap(10, 10))
        assertNotNull(a.cache.get("k"))
        s.show(b); assertNull(a.cache.get("k"), "the tab that is no longer shown let go of its pictures")
        done(s)
    }
}
