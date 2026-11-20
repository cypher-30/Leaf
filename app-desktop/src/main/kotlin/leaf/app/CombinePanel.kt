package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.pdf.SheetPaper
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** How many pages go on a sheet and which way the sheet is turned. */
class CombineLayout(val label: String, val cols: Int, val rows: Int, val landscape: Boolean)

val COMBINE_LAYOUTS = listOf(
    CombineLayout("2 pages per sheet", 2, 1, true), CombineLayout("4 pages per sheet", 2, 2, false),
    CombineLayout("6 pages per sheet", 3, 2, true), CombineLayout("9 pages per sheet", 3, 3, false),
)

/** The right-hand "Combine pages" panel: several pages on each sheet, a booklet, or another PDF on top of or behind these pages. */
@Composable
fun CombinePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val busy = state.busy != null
    val pickers = LocalPickers.current
    ToolPanelFrame(LeafIcons.GridView, "Combine pages", "Close combine pages", { state.closeCombine() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            tab.combineNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            tab.combineError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            LeafSegmented(listOf("Per sheet", "Booklet", "One page", "Over a PDF"), tab.combinePart, { tab.combinePart = it; tab.combineNote = null; tab.combineError = null })
            val pages = tab.doc.view.pageCount
            val why = if (busy) "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}." else null
            when (tab.combinePart) {
                0 -> {
                    Txt("Put several pages on each sheet of paper, for handouts or to save paper. The pages shrink to fit and keep their words. This replaces the pages of this file with the sheets; Undo brings them back.", Leaf.type.caption, c.textMuted)
                    Txt("How many on a sheet", Leaf.type.label)
                    COMBINE_LAYOUTS.forEachIndexed { i, l -> LeafCheckbox(tab.combineLayout == i, { if (it) tab.combineLayout = i }, l.label, enabled = !busy) }
                    PaperChoice(tab, busy)
                    LeafToggle(tab.combineBorder, { tab.combineBorder = it }, "A thin line round each page", enabled = !busy)
                    val l = COMBINE_LAYOUTS[tab.combineLayout]
                    val sheets = (pages + l.cols * l.rows - 1) / (l.cols * l.rows)
                    Txt("$pages page${if (pages == 1) "" else "s"} will become $sheets sheet${if (sheets == 1) "" else "s"}.", Leaf.type.body)
                    LeafButton("Put the pages on sheets", { state.combineSheets() }, kind = ButtonKind.Primary, icon = LeafIcons.GridView, enabled = why == null)
                    why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
                }
                1 -> {
                    Txt("Order the pages so that, printed on both sides and folded in half, they read as a booklet. Two pages go on each side of a sheet. If the page count is not a multiple of 4, blank pages are added at the end.", Leaf.type.caption, c.textMuted)
                    PaperChoice(tab, busy)
                    val sides = (pages + 3) / 4 * 4 / 2
                    Txt("$pages page${if (pages == 1) "" else "s"} will become a booklet of $sides sides (${sides / 2} sheets).", Leaf.type.body)
                    LeafButton("Make the booklet", { state.combineBooklet() }, kind = ButtonKind.Primary, icon = LeafIcons.GridView, enabled = why == null)
                    why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
                    Txt("To print: choose double-sided and flip on the short edge.", Leaf.type.caption, c.textMuted)
                }
                2 -> {
                    Txt("Join every page, top to bottom, into one long page: easy to scroll through on a phone or to print on a roll. Pages keep their size and words; a very long file is shrunk to fit the largest page PDF readers show (about 5 metres).", Leaf.type.caption, c.textMuted)
                    LeafToggle(tab.combineBorder, { tab.combineBorder = it }, "A small gap between the pages", enabled = !busy)
                    Txt(if (pages < 2) "There is only one page, so there is nothing to join." else "$pages pages will become 1 long page.", Leaf.type.body)
                    LeafButton("Join into one page", { state.combineOnePage() }, kind = ButtonKind.Primary, icon = LeafIcons.GridView, enabled = why == null && pages >= 2)
                    why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
                }
                else -> {
                    Txt("Put the pages of another PDF on these pages: a letterhead behind, a stamp or grid on top. The first page of the other PDF goes on the first page here, the second on the second, and so on.", Leaf.type.caption, c.textMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        LeafButton("Choose the other PDF...", { pickers?.file("Choose the PDF to put on these pages", save = false)?.let { state.chooseOverlayFile(it) } }, kind = ButtonKind.Secondary, enabled = !busy && pickers != null)
                        Txt(tab.combineOver?.name ?: "None chosen", Leaf.type.body, c.textMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    LeafSegmented(listOf("On top", "Behind"), if (tab.combineBehind) 1 else 0, { tab.combineBehind = it == 1 })
                    LeafToggle(tab.combineRepeat, { tab.combineRepeat = it }, "Start the other PDF again when its pages run out", enabled = !busy)
                    LeafToggle(tab.combineOnlyHere, { tab.combineOnlyHere = it }, "Only the page I am on (page ${tab.currentPage + 1})", enabled = !busy)
                    val ready = tab.combineOver != null
                    LeafButton("Put it on the pages", { state.combineOverlay() }, kind = ButtonKind.Primary, icon = LeafIcons.GridView, enabled = why == null && ready)
                    (why ?: if (!ready) "Choose the other PDF first." else null)?.let { Txt(it, Leaf.type.caption, c.textMuted) }
                    Txt("Behind only shows where this page is see-through (most pages have a solid white background drawn on them, which hides it; use On top then).", Leaf.type.caption, c.textMuted)
                }
            }
        }
    }
}

@Composable
private fun PaperChoice(tab: DocTab, busy: Boolean) {
    Txt("Sheet of paper", Leaf.type.label)
    LeafSegmented(SheetPaper.entries.map { it.label }, tab.combinePaper, { tab.combinePaper = it })
}
