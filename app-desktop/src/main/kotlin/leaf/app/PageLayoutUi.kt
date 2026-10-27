package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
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

/** Width of the slim strip a folded-away panel leaves behind. */
const val SIDE_STRIP_DP = 36

/** A slim strip at the edge of the window where a folded-away panel was: one button brings it back. */
@Composable
fun SideStrip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, left: Boolean) {
    val c = Leaf.colors
    androidx.compose.foundation.layout.Column(
        modifier.width(SIDE_STRIP_DP.dp).background(c.surface).border(1.dp, c.border).padding(vertical = LeafSpace.s3.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) { leaf.ui.components.LeafIconButton(icon, label, onClick) }
}

/** The one slim bar of the reading view: where you are, zoom, and the way back. Everything else is out of the way. */
@Composable
fun ReadingBar(state: AppState, onHome: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val doc = state.doc ?: return
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(LeafSpace.s2.dp),
    ) {
        leaf.ui.components.LeafButton("Home", onHome, kind = leaf.ui.components.ButtonKind.Quiet, icon = leaf.ui.icons.LeafIcons.ArrowBack)
        leaf.ui.components.Txt(doc.sourceName, Leaf.type.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        leaf.ui.components.Txt("Page ${state.currentPage + 1} of ${doc.view.pageCount}", Leaf.type.caption, c.textMuted)
        leaf.ui.components.LeafIconButton(leaf.ui.icons.LeafIcons.ZoomOut, "Zoom out (Ctrl+scroll)", { state.zoom = (state.zoom / 1.2f).coerceAtLeast(0.25f) })
        leaf.ui.components.Txt("${(state.zoom * 100).toInt()}%", Leaf.type.label, c.textMuted, Modifier.width(44.dp))
        leaf.ui.components.LeafIconButton(leaf.ui.icons.LeafIcons.ZoomIn, "Zoom in (Ctrl+scroll)", { state.zoom = (state.zoom * 1.2f).coerceAtMost(5f) })
        leaf.ui.components.LeafButton("Fit width", { state.zoom = 1f }, kind = leaf.ui.components.ButtonKind.Quiet)
        leaf.ui.components.LeafButton("Leave reading view", { state.exitReadingView() }, kind = leaf.ui.components.ButtonKind.Secondary, icon = leaf.ui.icons.LeafIcons.MenuBook)
    }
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
