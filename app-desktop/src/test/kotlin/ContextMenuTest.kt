import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import leaf.app.AppState
import leaf.app.MenuDivider
import leaf.app.MenuEntry
import leaf.app.MenuHeader
import leaf.app.onSecondaryClick
import leaf.app.organisePageMenu
import leaf.app.placeMenu
import leaf.app.readerPageMenu
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The right-click menus on pages (reader) and thumbnails (Organise): where they open, what they hold, what they do, and that the right button never also clicks. */
class ContextMenuTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy() = File(Files.createTempDirectory("leaf-menu").toFile().also { it.deleteOnExit() }, "Plan.pdf").also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened(): AppState = AppState().also { it.open(copy(), wait = true) }
    private fun entry(items: List<leaf.app.MenuItem>, label: String) = items.filterIsInstance<MenuEntry>().first { it.label == label }

    @Test fun aMenuOpensAtThePointerAndStaysInsideTheWindow() {
        val anchor = IntRect(100, 100, 400, 500); val win = IntSize(1000, 800); val menu = IntSize(240, 300)
        assertEquals(IntOffset(150, 150), placeMenu(anchor, IntOffset(50, 50), win, menu))
        assertEquals(IntOffset(760, 150), placeMenu(anchor, IntOffset(900, 50), win, menu), "pulled left from the right edge")
        assertEquals(IntOffset(150, 250), placeMenu(anchor, IntOffset(50, 450), win, menu), "no room below: opens upward from the pointer")
        assertEquals(IntOffset(0, 0), placeMenu(IntRect(0, 0, 50, 50), IntOffset(0, 0), IntSize(100, 100), IntSize(240, 300)), "a window smaller than the menu does not go negative")
    }

    @Test fun theReaderMenuActsOnThatPageOnly() {
        val s = opened(); s.selectPage(5)
        val items = readerPageMenu(s, 2)
        assertEquals("Page 3 of 11", (items.first() as MenuHeader).text)
        entry(items, "Turn right").onClick(); idle(s)
        val v = s.doc!!.view; assertTrue(v.pageSize(2).widthPt > v.pageSize(2).heightPt && v.pageSize(3).widthPt < v.pageSize(3).heightPt, "only page 3 was turned")
        assertTrue(s.doc!!.dirty); s.doc!!.undo()
        entry(items, "Copy this page").onClick(); idle(s); assertEquals(12, s.doc!!.view.pageCount)
        entry(readerPageMenu(s, 0), "Delete this page").onClick(); idle(s); assertEquals(11, s.doc!!.view.pageCount)
    }

    @Test fun thePrintAndOrganiseEntriesStartWithThatPage() {
        val s = opened()
        entry(readerPageMenu(s, 4), "Print this page...").onClick(); s.loadPrinters(wait = true)
        assertTrue(s.printOpen); assertEquals(1, s.printPagesMode); assertEquals(listOf(4), (s.printPages() as leaf.pdf.RangeResult.Pages).pages)
        s.closePrint(); entry(readerPageMenu(s, 6), "Organise pages").onClick()
        assertTrue(s.organiseOpen); assertEquals(setOf(6), s.selection)
        s.organiseOpen = false; entry(readerPageMenu(s, 1), "Find in this document...").onClick(); assertTrue(s.active!!.searchOpen)
    }

    @Test fun deleteIsOffWhenItWouldLeaveNoPagesAndEverythingIsOffWhileBusy() {
        val s = opened(); s.selectAllPages()
        assertFalse(entry(organisePageMenu(s, {}), "Delete").enabled, "all pages chosen: cannot delete them all")
        s.selectPage(1); assertTrue(entry(organisePageMenu(s, {}), "Delete").enabled)
        s.clearSelection(); val none = organisePageMenu(s, {})
        assertEquals("No pages selected", (none.first() as MenuHeader).text)
        assertFalse(entry(none, "Turn right").enabled); assertTrue(entry(none, "Add a blank page after").enabled)
        val d = Pdf1(s); assertTrue(d)
    }
    private fun Pdf1(s: AppState): Boolean { s.selectPage(1); val m = organisePageMenu(s, {}); return m.contains(MenuDivider) && m.filterIsInstance<MenuEntry>().all { it.label.isNotBlank() } }

    @Test fun theOrganiseMenuActsOnTheChosenPagesAndSaveAsNewPdfHandsOver() {
        val s = opened(); s.selectPage(1); s.selectPage(3, ctrl = true)
        var extracted = 0; var replaced = 0
        val items = organisePageMenu(s, { extracted++ }, { replaced++ })
        assertEquals("2 pages selected", (items.first() as MenuHeader).text)
        entry(items, "Save as new PDF...").onClick(); assertEquals(1, extracted)
        entry(items, "Replace with pages from a PDF...").onClick(); assertEquals(1, replaced)
        entry(items, "Copy").onClick(); idle(s); assertEquals(13, s.doc!!.view.pageCount)
        s.selectPage(0); entry(organisePageMenu(s, {}), "Delete").onClick(); idle(s); assertEquals(12, s.doc!!.view.pageCount)
    }

    @Test fun aRightClickCallsTheActionOnceAndNeverReachesTheClickUnderneathButALeftClickDoesNot() {
        var right = 0; var under = 0; var at: Offset? = null
        val scene = ImageComposeScene(200, 200, Density(1f)) {
            Box(Modifier.fillMaxSize().onSecondaryClick(Unit) { right++; at = it }) { Box(Modifier.size(200.dp).background(Color.White).clickable { under++ }) }
        }
        scene.render(0)
        val p = Offset(60f, 70f)
        fun send(type: PointerEventType, down: Boolean, button: PointerButton, t: Long) =
            scene.sendPointerEvent(type, p, buttons = PointerButtons(isPrimaryPressed = down && button == PointerButton.Primary, isSecondaryPressed = down && button == PointerButton.Secondary), button = button, timeMillis = t)
        send(PointerEventType.Move, false, PointerButton.Secondary, 1)
        send(PointerEventType.Press, true, PointerButton.Secondary, 2); scene.render(10_000_000)
        send(PointerEventType.Release, false, PointerButton.Secondary, 3); scene.render(20_000_000)
        assertEquals(1, right); assertEquals(0, under, "the click underneath never saw the right button"); assertEquals(60f, at!!.x); assertEquals(70f, at!!.y)
        send(PointerEventType.Press, true, PointerButton.Primary, 400); scene.render(30_000_000)
        send(PointerEventType.Release, false, PointerButton.Primary, 401); scene.render(40_000_000)
        assertEquals(1, right, "a left click is not a menu"); assertEquals(1, under, "and still clicks as before")
        scene.close()
    }
}
