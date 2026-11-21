import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F004: a second open file shown beside the active one; swapping, switching tabs and closing keep it sensible. F067's "side by side". */
class SideBySideTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }

    @Test fun besideSwapSwitchAndClose() {
        val s = AppState()
        s.open(report, wait = true)
        assertTrue(s.showBesideNext()); assertEquals("Open a second PDF first", s.message!!.title); assertNull(s.sideTab)
        s.open(form, wait = true)
        val (a, b) = s.tabs.toList()
        assertEquals(b.id, s.activeId)
        s.showBeside(a); assertEquals(a.id, s.sideTab!!.id)
        s.showBeside(b); assertEquals(a.id, s.sideTab!!.id, "the active file cannot be beside itself")
        s.swapSides(); assertEquals(a.id, s.activeId); assertEquals(b.id, s.sideTab!!.id, "swapped")
        s.show(b); assertEquals(b.id, s.activeId); assertEquals(a.id, s.sideTab!!.id, "clicking the side file's tab swaps too")
        s.closeTab(a); idle(s); assertNull(s.sideTab, "closing the side file ends side by side")
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun compareOpensTheOtherFileBeside() {
        val s = AppState()
        s.open(report, wait = true)
        val main = s.activeId
        s.openCompare(); s.chooseCompareFile(form)
        s.compareSideBySide(wait = true); idle(s)
        assertEquals(main, s.activeId, "the file being compared stays in front")
        assertEquals("leaf-test-2-form.pdf", s.sideTab!!.name); assertTrue(s.scrollTogether)
        s.closeBeside(); assertNull(s.sideTab); assertEquals(2, s.tabs.size, "the other file stays open in its tab")
        s.tabs.toList().forEach { it.close() }
    }
}
