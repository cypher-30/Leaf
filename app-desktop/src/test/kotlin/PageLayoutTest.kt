import leaf.app.AppState
import leaf.app.LeafSettings
import leaf.app.MenuEntry
import leaf.app.PageLayout
import leaf.app.SettingsStore
import leaf.app.layoutMenuItems
import leaf.app.pageRows
import leaf.app.rowOfPage
import leaf.app.rowSizes
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Page layouts (single, continuous, two pages, two pages continuous) and full screen: rows, sizes, stepping, remembering the choice. */
class PageLayoutTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy() = File(Files.createTempDirectory("leaf-layout").toFile().also { it.deleteOnExit() }, "Plan.pdf").also { report.copyTo(it) }
    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.01f

    @Test fun rowsPairPagesLikeABookWithTheCoverAloneOrFromTheStart() {
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), pageRows(PageLayout.Continuous, 3, true))
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), pageRows(PageLayout.Facing, 6, true))
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4)), pageRows(PageLayout.FacingContinuous, 5, true))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), pageRows(PageLayout.Facing, 5, false))
        assertEquals(listOf(listOf(0)), pageRows(PageLayout.Facing, 1, true)); assertTrue(pageRows(PageLayout.Facing, 0, true).isEmpty())
        for (l in PageLayout.entries) for (cover in listOf(true, false)) for (n in listOf(1, 2, 3, 10, 11)) {
            assertEquals((0 until n).toList(), pageRows(l, n, cover).flatten(), "every page appears once, in order: $l $cover $n")
        }
    }

    @Test fun aPageIsFoundInItsRowAndOutOfRangeIsClamped() {
        val rows = pageRows(PageLayout.Facing, 6, true)
        assertEquals(0, rowOfPage(rows, 0)); assertEquals(1, rowOfPage(rows, 1)); assertEquals(1, rowOfPage(rows, 2)); assertEquals(3, rowOfPage(rows, 5))
        assertEquals(0, rowOfPage(rows, -4)); assertEquals(3, rowOfPage(rows, 99)); assertEquals(0, rowOfPage(emptyList(), 3))
    }

    @Test fun oneColumnFillsTheWidthJustLikeBefore() {
        val s = rowSizes(listOf(0.5f), 1, 800f, null, 1f, 20f).single()
        assertTrue(near(s.first, 800f) && near(s.second, 1600f)); val z = rowSizes(listOf(0.5f), 1, 800f, null, 1.5f, 20f).single(); assertTrue(near(z.first, 1200f))
    }

    @Test fun pagedLayoutsKeepTheWholePageOrSpreadInTheWindow() {
        val tall = rowSizes(listOf(0.5f), 1, 800f, 600f, 1f, 20f).single()
        assertTrue(near(tall.second, 600f) && near(tall.first, 300f), "a tall page is limited by the height")
        val wide = rowSizes(listOf(2f), 1, 800f, 600f, 1f, 20f).single()
        assertTrue(near(wide.first, 800f) && near(wide.second, 400f), "a wide page is limited by the width")
        val spread = rowSizes(listOf(0.5f, 0.5f), 2, 800f, 2000f, 1f, 20f)
        assertTrue(near(spread[0].first + spread[1].first + 20f, 800f), "two pages and the gap fill the width")
        val lone = rowSizes(listOf(0.5f), 2, 800f, 2000f, 1f, 20f).single()
        assertTrue(near(lone.first, spread[0].first), "a lone first page is as big as it would be beside another")
        val mixed = rowSizes(listOf(0.5f, 1f), 2, 800f, null, 1f, 0f)
        assertTrue(near(mixed[0].second, mixed[1].second), "pages in one row share a height")
    }

    @Test fun choosingALayoutKeepsEveryTabsPlaceAndIsRemembered() {
        val dir = Files.createTempDirectory("leaf-layout-settings").toFile().also { it.deleteOnExit() }
        val s = AppState(settings = SettingsStore(dir)); s.open(copy(), wait = true)
        s.active!!.currentPage = 5; s.chooseLayout(PageLayout.Facing)
        assertEquals(3, s.active!!.scrollIndex, "page 6 is the 4th row of 0 | 1-2 | 3-4 | 5-6")
        assertEquals(5, s.scrollRequest, "and it is scrolled back into view"); assertEquals(PageLayout.Facing, SettingsStore(dir).load().pageLayout)
        s.chooseCoverAlone(false); assertEquals(2, s.active!!.scrollIndex); assertFalse(SettingsStore(dir).load().coverAlone)
        assertEquals(PageLayout.Facing, AppState(settings = SettingsStore(dir)).pageLayout, "a new session starts in the chosen layout")
        s.doc!!.close()
    }

    @Test fun anUnknownLayoutInTheSettingsFileMeansContinuous() {
        val dir = Files.createTempDirectory("leaf-layout-bad").toFile().also { it.deleteOnExit() }
        File(dir, "settings.properties").writeText("pageLayout=Sideways\ncoverAlone=maybe\n")
        val l = SettingsStore(dir).load(); assertEquals(PageLayout.Continuous, l.pageLayout); assertTrue(l.coverAlone)
        assertEquals(LeafSettings().pageLayout, PageLayout.Continuous)
    }

    @Test fun pageStepMovesByRowsAndStopsAtTheEnds() {
        val s = AppState(); s.open(copy(), wait = true)
        s.scrollRequest = null
        s.pageStep(-1); assertEquals(null, s.scrollRequest, "nothing before the first page")
        s.pageStep(1); assertEquals(1, s.scrollRequest); s.scrollRequest = null
        s.chooseLayout(PageLayout.Facing); s.scrollRequest = null
        s.active!!.currentPage = 0; s.pageStep(1); assertEquals(1, s.scrollRequest, "from the cover to the first spread"); s.scrollRequest = null
        s.active!!.currentPage = 1; s.pageStep(1); assertEquals(3, s.scrollRequest, "a spread at a time"); s.scrollRequest = null
        s.active!!.currentPage = 2; s.pageStep(-1); assertEquals(0, s.scrollRequest, "second page of a spread steps back to the row before")
        s.scrollRequest = null; s.active!!.currentPage = 10; s.pageStep(1); assertEquals(null, s.scrollRequest, "nothing after the last page")
        s.doc!!.close()
    }

    @Test fun fullScreenNeedsAFileAndTheKeysOnlyActInTheReader() {
        val s = AppState(); s.toggleFullscreen(); assertFalse(s.fullscreen, "nothing to show full screen")
        s.open(copy(), wait = true); assertTrue(s.readerVisible); s.toggleFullscreen(); assertTrue(s.fullscreen); s.exitFullscreen(); assertFalse(s.fullscreen)
        s.openPrint(); assertFalse(s.readerVisible); s.closePrint(); assertTrue(s.readerVisible)
        s.doc!!.close()
    }

    @Test fun theLayoutMenuShowsTheChoiceAndOnlyOffersTheCoverOptionInTwoPageViews() {
        val s = AppState(); s.open(copy(), wait = true)
        fun entries() = layoutMenuItems(s).filterIsInstance<MenuEntry>()
        assertEquals(listOf("Continuous", "Single page", "Two pages, continuous", "Two pages"), entries().take(4).map { it.label })
        assertEquals(listOf(true, false, false, false), entries().take(4).map { it.icon != null })
        assertFalse(entries().first { it.label.startsWith("First page") }.enabled)
        entries()[3].onClick(); assertEquals(PageLayout.Facing, s.pageLayout); assertTrue(entries().first { it.label.startsWith("First page") }.enabled)
        entries().first { it.label == "Full screen" }.onClick(); assertTrue(s.fullscreen)
        s.doc!!.close()
    }
}
