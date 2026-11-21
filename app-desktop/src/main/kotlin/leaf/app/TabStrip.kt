package leaf.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** One tab: an icon, a name, and (for files) a dot when there are unsaved changes and a close button. */
@Composable
private fun TabChip(
    label: String, icon: ImageVector, selected: Boolean, dirty: Boolean, onClick: () -> Unit, onClose: (() -> Unit)?, description: String,
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val shape = RoundedCornerShape(topStart = LeafRadius.md.dp, topEnd = LeafRadius.md.dp)
    Row(
        Modifier.height(36.dp).clip(shape).background(if (selected) c.bg else if (hovered) c.hover else androidx.compose.ui.graphics.Color.Transparent)
            .hoverable(src).clickable(src, null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = description; this.selected = selected }
            .padding(start = LeafSpace.s4.dp, end = if (onClose != null) LeafSpace.s2.dp else LeafSpace.s4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = if (selected) c.accent else c.textMuted)
        Txt(label, Leaf.type.label, if (selected) c.text else c.textMuted, Modifier.widthIn(max = 190.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (dirty) Box(Modifier.size(8.dp).clip(RoundedCornerShape(LeafRadius.full.dp)).background(c.accent).semantics { contentDescription = "Has unsaved changes" })
        if (onClose != null) {
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(LeafRadius.sm.dp)).focusVisible().clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close $label" },
                contentAlignment = Alignment.Center,
            ) { Icon(LeafIcons.Close, null, Modifier.size(14.dp), tint = c.textMuted) }
        }
    }
}

/** The row of open files across the top: Home first, then one tab per file, and a button to open another. */
@Composable
fun TabStrip(state: AppState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    Row(
        modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(start = LeafSpace.s3.dp, end = LeafSpace.s3.dp, top = LeafSpace.s2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
            TabChip("Home", LeafIcons.Home, state.activeId == null, false, { state.showHome() }, null, "Home screen")
            for (t in state.tabs) {
                var menuAt by remember(t.id) { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
                Box(Modifier.onSecondaryClick(t.id) { menuAt = androidx.compose.ui.unit.IntOffset(it.x.toInt(), it.y.toInt()) }) {
                    TabChip(t.name, LeafIcons.PictureAsPdf, t.id == state.activeId, t.doc.dirty, { state.show(t) }, { state.closeTab(t) },
                        "${t.name}${if (t.doc.dirty) ", has unsaved changes" else ""}${if (t.id == state.sideTab?.id) ", shown beside" else ""}")
                    menuAt?.let { ContextMenu(it, tabMenu(state, t), "${t.name} tab menu") { menuAt = null } }
                }
            }
        }
        Box(Modifier.padding(start = LeafSpace.s2.dp, bottom = LeafSpace.s1.dp)) { LeafIconButton(LeafIcons.Add, "Open another PDF in a new tab (Ctrl+O)", onOpen, enabled = state.busy == null) }
    }
}

/** The right-click menu of a file's tab (F004: side by side). */
fun tabMenu(state: AppState, t: DocTab): List<MenuItem> {
    val isActive = t.id == state.activeId
    val beside = state.sideTab?.id == t.id
    return listOf(
        MenuHeader(t.name),
        if (beside) MenuEntry("Stop showing it beside") { state.closeBeside() }
        else MenuEntry("Show beside the open file", LeafIcons.SwapHoriz, enabled = !isActive && state.active != null) { state.showBeside(t) },
        MenuEntry("Close this tab", LeafIcons.Close) { state.closeTab(t) },
    )
}
