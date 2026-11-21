package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** The right-hand "Compare with another PDF" panel: choose a second file, see which pages and words differ. Neither file changes. */
@Composable
fun ComparePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val pickers = LocalPickers.current
    val busy = state.busy != null
    ToolPanelFrame(LeafIcons.Subject, "Compare with another PDF", "Close compare", { state.closeCompare() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Choose a second PDF. Leaf lines the pages up one by one (page 1 with page 1) and shows where the words differ and which pages look different. Neither file changes.", Leaf.type.caption, c.textMuted)
            if (tab.doc.dirty) LeafBanner("You have changes that are not saved", "Leaf compares the saved file on disk, not the changes you have made since. Save first to include them.", BannerKind.Info, Modifier.fillMaxWidth())
            tab.compareError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            Txt("The other PDF", Leaf.type.label)
            Txt(tab.compareOther?.name ?: "None chosen yet", Leaf.type.body, if (tab.compareOther == null) c.textMuted else c.text)
            LeafButton(if (tab.compareOther == null) "Choose the other PDF..." else "Choose a different PDF...", { pickers?.file("Choose the PDF to compare with", save = false)?.let { state.chooseCompareFile(it) } }, kind = ButtonKind.Secondary, enabled = !busy && pickers != null)
            LeafButton("Compare them", { state.runCompare() }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = !busy && tab.compareOther != null)
            LeafButton("Show them side by side", { state.compareSideBySide() }, kind = ButtonKind.Secondary, icon = LeafIcons.SwapHoriz, enabled = !busy && tab.compareOther != null)
            Txt("Side by side opens the other PDF beside this one, and both scroll together page by page.", Leaf.type.caption, Leaf.colors.textMuted)
            val r = tab.compareResult
            if (r != null) {
                val diff = r.different
                if (diff.isEmpty()) LeafBanner("They match", "All ${r.pagesA} page${if (r.pagesA == 1) "" else "s"} have the same words and look the same.", BannerKind.Info, Modifier.fillMaxWidth())
                else {
                    Txt("${diff.size} of ${r.pages.size} page${if (r.pages.size == 1) "" else "s"} differ" + if (r.pagesA != r.pagesB) ". This file has ${r.pagesA} pages, the other has ${r.pagesB}." else ".", Leaf.type.label)
                    for (p in diff) {
                        LeafSurfaceCard(Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                                Txt("Page ${p.page + 1}", Leaf.type.label)
                                val what = when {
                                    p.pageB == null -> "The other file has no page ${p.page + 1}."
                                    p.page >= r.pagesA -> "This file has no page ${p.page + 1}; the other has ${p.addedWords} extra word${if (p.addedWords == 1) "" else "s"}."
                                    p.removedWords == 0 && p.addedWords == 0 -> "The words are the same, but the page looks different (${(p.pictureDifference * 100).toInt().coerceAtLeast(1)}% of it)."
                                    else -> "${p.removedWords} word${if (p.removedWords == 1) "" else "s"} only here, ${p.addedWords} only in the other."
                                }
                                Txt(what, Leaf.type.body)
                                for (ch in p.changes) {
                                    val line = when { ch.removed.isEmpty() -> "+ ${ch.added}"; ch.added.isEmpty() -> "- ${ch.removed}"; else -> "${ch.removed}  ->  ${ch.added}" }
                                    Txt(line.take(160), Leaf.type.caption, c.textMuted)
                                }
                                LeafButton("Go to page ${p.page + 1}", { state.goToPage(p.page) }, kind = ButtonKind.Quiet, enabled = p.page < r.pagesA)
                            }
                        }
                    }
                }
                Txt("Only the words and the look of each page are compared, not notes, form answers or hidden details.", Leaf.type.caption, c.textMuted)
            }
        }
    }
}
