package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import leaf.ui.components.ButtonKind
import leaf.ui.components.LeafButton
import leaf.ui.components.LeafIconButton
import leaf.ui.components.Txt
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The page layout menu: how pages are arranged, whether two-page views show the first page alone, and full screen. */
fun layoutMenuItems(state: AppState): List<MenuItem> = buildList {
    add(MenuHeader("How pages are shown"))
    PageLayout.entries.forEach { l -> add(MenuEntry(l.label, if (state.pageLayout == l) LeafIcons.Check else null) { state.chooseLayout(l) }) }
    add(MenuDivider)
    add(MenuEntry("First page on its own (two-page views)", if (state.coverAlone) LeafIcons.Check else null, enabled = state.pageLayout.columns == 2) { state.chooseCoverAlone(!state.coverAlone) })
    add(MenuDivider)
    add(MenuEntry("Full screen", LeafIcons.Fullscreen, "F11") { state.toggleFullscreen() })
}

/** Shown at the bottom of the window in full screen: where you are, turning pages, and the way out. */
@Composable
fun FullscreenBar(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    val doc = state.doc ?: return
    val rows = state.layoutRows
    val r = rowOfPage(rows, state.currentPage)
    val pages = rows.getOrNull(r) ?: emptyList()
    val where = when (pages.size) { 0 -> ""; 1 -> "Page ${pages[0] + 1} of ${doc.view.pageCount}"; else -> "Pages ${pages.first() + 1} and ${pages.last() + 1} of ${doc.view.pageCount}" }
    Row(
        modifier.shadow(if (c.isDark) 0.dp else 8.dp, shape).background(c.surface, shape).border(1.dp, c.border, shape).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
    ) {
        LeafIconButton(LeafIcons.ArrowBack, "Previous page (Page Up)", { state.pageStep(-1) }, enabled = r > 0)
        Txt(where, Leaf.type.label, c.text, Modifier.padding(horizontal = LeafSpace.s2.dp))
        LeafIconButton(LeafIcons.ChevronRight, "Next page (Page Down)", { state.pageStep(1) }, enabled = r < rows.lastIndex)
        LeafButton("Leave full screen (Esc)", { state.exitFullscreen() }, kind = ButtonKind.Secondary)
    }
}

/** The width of the window in dp, so screens can drop extras when it is narrow (a small window, or a big display scale such as 150%). */
@Composable
fun windowWidthDp(): Float = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width / androidx.compose.ui.platform.LocalDensity.current.density

/** Windows / Light / Dark in the header. In a narrow window it is left out (Settings has the same choice) so the other buttons keep their room. */
@Composable
fun ThemeSwitch(state: AppState) {
    if (windowWidthDp() >= NARROW_DP) leaf.ui.components.LeafSegmented(listOf("Windows", "Light", "Dark"), state.themeChoice.ordinal, { state.themeChoice = leaf.ui.theme.ThemeChoice.entries[it] })
}

/** Below this many dp the header and reader drop their extras and the page list hides. */
const val NARROW_DP = 640f
