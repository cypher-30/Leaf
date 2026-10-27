package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import leaf.ui.components.LeafIconButton
import leaf.ui.components.Txt
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** Width of the right-hand tool panel (F075). Every panel uses this, so switching tools never moves the pages. */
const val PANEL_DP = 340
/** Width when the window is under [PANEL_ROOMY_DP] wide, so the pages keep some room. */
const val PANEL_NARROW_DP = 280
/** Below this window width the panel is narrower and the page list steps aside while a panel is open. */
const val PANEL_ROOMY_DP = 900f

/**
 * The one frame for every right-hand panel: the same width, surface, border and header (icon, title, close button).
 * [content] is placed straight under the header and keeps its own scrolling, because some panels scroll a list and some scroll everything.
 * Keys that belong to the whole panel (Find's Enter and Esc) go on [modifier], which is applied to the outer column.
 */
@Composable
fun ToolPanelFrame(
    icon: ImageVector,
    title: String,
    closeLabel: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Folds the panel away to a slim strip; the tool stays on. Null leaves the button out. */
    onHide: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Leaf.colors
    val width = if (windowWidthDp() < PANEL_ROOMY_DP) PANEL_NARROW_DP else PANEL_DP
    Column(modifier.width(width.dp).fillMaxHeight().background(c.surface).border(1.dp, c.border)) {
        Row(
            Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp, end = LeafSpace.s3.dp, top = LeafSpace.s4.dp, bottom = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = c.accent)
            Txt(title, Leaf.type.heading, modifier = Modifier.weight(1f))
            if (onHide != null) LeafIconButton(LeafIcons.ChevronRight, "Hide this panel to see more of the page. The tool stays on; use the strip on the right to bring it back.", onHide)
            LeafIconButton(LeafIcons.Close, closeLabel, onClose)
        }
        content()
    }
}
