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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import leaf.ui.theme.LeafChrome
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

/** Reports where a button or tab of the title row is, so Windows leaves clicks on it to Leaf and only empty space drags the window. */
@Composable
private fun Modifier.titleButton(key: String): Modifier {
    androidx.compose.runtime.DisposableEffect(key) { onDispose { WindowFrame.Hits.buttons.remove(key) } }
    return onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        WindowFrame.Hits.buttons[key] = androidx.compose.ui.unit.IntRect(b.left.toInt(), b.top.toInt(), kotlin.math.ceil(b.right).toInt(), kotlin.math.ceil(b.bottom).toInt())
    }
}

/**
 * The top of the window, in place of the Windows title bar (as in Chrome): the leaf, Home and one tab per file, a button to open
 * another, empty space to drag the window by, then Windows' three window buttons drawn by Leaf. With [windowButtons] off (the normal
 * Windows title bar is still there, or an offscreen picture) it is just the tabs. [enabled] is off while a question is asked.
 */
@Composable
fun TitleRow(state: AppState, onOpen: () -> Unit, modifier: Modifier = Modifier, windowButtons: Boolean = false, maximised: Boolean = false, enabled: Boolean = true) {
    val c = Leaf.colors
    val logo = remember { androidx.compose.ui.graphics.painter.BitmapPainter(androidx.compose.ui.res.useResource("leaf-icon.png", ::loadImageBitmap), filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
    Column(modifier.fillMaxWidth().background(c.surface)) {
        Row(
            Modifier.fillMaxWidth().height(LeafChrome.titleRow.dp).onGloballyPositioned { WindowFrame.Hits.rowHeightPx = it.size.height; WindowFrame.Hits.rowWidthPx = it.size.width },
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.fillMaxHeight().padding(horizontal = LeafSpace.s4.dp), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(logo, null, Modifier.size(LeafSpace.s5.dp))
            }
            // Tabs, +, then empty space to drag by: one stretchy group, so the window buttons always sit at the right edge
            Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.Bottom) {
            Row(
                Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).titleButton("tabs")
                    .then(if (enabled) Modifier else Modifier.focusProperties { canFocus = false }),
                verticalAlignment = Alignment.Bottom,
            ) {
                TabChip("Home", LeafIcons.Home, state.activeId == null, false, { if (enabled) state.showHome() }, null, "Home screen")
                for (t in state.tabs) {
                    var menuAt by remember(t.id) { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
                    Box(Modifier.onSecondaryClick(t.id) { if (enabled) menuAt = androidx.compose.ui.unit.IntOffset(it.x.toInt(), it.y.toInt()) }) {
                        TabChip(t.name, LeafIcons.PictureAsPdf, t.id == state.activeId, t.doc.dirty, { if (enabled) state.show(t) }, { if (enabled) state.closeTab(t) },
                            "${t.name}${if (t.doc.dirty) ", has unsaved changes" else ""}${if (t.id == state.sideTab?.id) ", shown beside" else ""}")
                        menuAt?.let { ContextMenu(it, tabMenu(state, t), "${t.name} tab menu") { menuAt = null } }
                    }
                }
            }
            Box(Modifier.fillMaxHeight().padding(start = LeafSpace.s2.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.titleButton("add")) { LeafIconButton(LeafIcons.Add, "Open another PDF in a new tab (Ctrl+O)", onOpen, enabled = enabled && state.busy == null) }
            }
            // Empty space: Windows treats it as the title bar (drag, double-click, right-click window menu); some is always kept
            Spacer(Modifier.width(LeafChrome.minDrag.dp))
            }
            if (windowButtons) {
                CaptionButton(Caption.Minimise, "Minimise", Modifier.titleButton("min")) { WindowFrame.minimise() }
                CaptionButton(
                    if (maximised) Caption.Restore else Caption.Maximise, if (maximised) "Restore down" else "Maximise",
                    Modifier.onGloballyPositioned { co ->
                        val b = co.boundsInWindow()
                        WindowFrame.Hits.maxButton = androidx.compose.ui.unit.IntRect(b.left.toInt(), b.top.toInt(), kotlin.math.ceil(b.right).toInt(), kotlin.math.ceil(b.bottom).toInt())
                    },
                    hovered = WindowFrame.maxHover, pressed = WindowFrame.maxPressed,
                ) { WindowFrame.toggleMaximise() }
                CaptionButton(Caption.Close, "Close Leaf", Modifier.titleButton("close")) { WindowFrame.close() }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

private enum class Caption { Minimise, Maximise, Restore, Close }

/**
 * One of the three window buttons, drawn like Windows' own: full height of the row, 46 wide, a thin glyph, grey on hover and
 * red under the pointer for Close. The maximise button's hover and press come from Windows ([hovered], [pressed]), because the
 * pointer over it belongs to Windows (that is what shows Snap Layouts).
 */
@Composable
private fun CaptionButton(kind: Caption, label: String, modifier: Modifier = Modifier, hovered: Boolean = false, pressed: Boolean = false, onClick: () -> Unit) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hover by src.collectIsHoveredAsState()
    val press by src.collectIsPressedAsState()
    val on = hover || hovered
    val down = press || pressed
    val close = kind == Caption.Close
    val bg = when {
        close && (on || down) -> c.captionClose
        down -> c.pressed
        on -> c.hover
        else -> androidx.compose.ui.graphics.Color.Transparent
    }
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val ink = if (close && (on || down)) c.onCaptionClose else if (focused) c.text else c.textMuted
    Box(
        modifier.fillMaxHeight().width(LeafChrome.captionWidth.dp).background(bg)
            .hoverable(src).clickable(src, null, role = Role.Button, onClick = onClick)
            .focusProperties { canFocus = false } // like Windows' own: reached with Alt+Space, not Tab
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(LeafChrome.captionGlyph.dp)) {
            val w = 1.dp.toPx().coerceAtLeast(1f)
            val s = size.width
            when (kind) {
                Caption.Minimise -> drawLine(ink, androidx.compose.ui.geometry.Offset(0f, s / 2), androidx.compose.ui.geometry.Offset(s, s / 2), w)
                Caption.Maximise -> drawRect(ink, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                Caption.Restore -> {
                    val g = s * 0.2f
                    drawRect(ink, topLeft = androidx.compose.ui.geometry.Offset(0f, g), size = androidx.compose.ui.geometry.Size(s - g, s - g), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    drawLine(ink, androidx.compose.ui.geometry.Offset(g, 0f), androidx.compose.ui.geometry.Offset(s, 0f), w)
                    drawLine(ink, androidx.compose.ui.geometry.Offset(s, 0f), androidx.compose.ui.geometry.Offset(s, s - g), w)
                }
                Caption.Close -> {
                    drawLine(ink, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(s, s), w)
                    drawLine(ink, androidx.compose.ui.geometry.Offset(s, 0f), androidx.compose.ui.geometry.Offset(0f, s), w)
                }
            }
        }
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
