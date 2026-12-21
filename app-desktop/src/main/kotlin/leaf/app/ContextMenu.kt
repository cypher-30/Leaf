package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import leaf.ui.components.Txt
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** One line of a right-click menu. */
sealed interface MenuItem

/** A choice. [danger] colours it as a delete-type action; a disabled one stays visible so the menu does not change shape. */
class MenuEntry(
    val label: String, val icon: ImageVector? = null, val shortcut: String = "", val enabled: Boolean = true, val danger: Boolean = false,
    val onClick: () -> Unit,
) : MenuItem

/** A thin line between groups of choices. */
object MenuDivider : MenuItem

/** A small grey line saying what the menu is about, such as "Page 3" or "4 pages selected". It cannot be chosen. */
class MenuHeader(val text: String) : MenuItem

/**
 * Where a menu of [menu] size opens when the right button was pressed at [click] (relative to [anchor]) in a window of [window] size: at the
 * pointer, moved left or up just enough to stay inside the window, so it never opens half off screen.
 */
fun placeMenu(anchor: IntRect, click: IntOffset, window: IntSize, menu: IntSize): IntOffset {
    val x = (anchor.left + click.x).coerceIn(0, maxOf(0, window.width - menu.width))
    var y = anchor.top + click.y
    if (y + menu.height > window.height) y = anchor.top + click.y - menu.height // no room below the pointer: open upward
    return IntOffset(x, y.coerceIn(0, maxOf(0, window.height - menu.height)))
}

private class AtPointer(private val click: IntOffset) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        placeMenu(anchorBounds, click, windowSize, popupContentSize)
}

/**
 * Calls [action] with the pointer position (inside this element) when the right mouse button is pressed, and keeps that click away from
 * everything underneath, so the page tools and the thumbnail's own click never also react to it.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.onSecondaryClick(key: Any?, action: (Offset) -> Unit): Modifier = composed {
    val current by rememberUpdatedState(action)
    pointerInput(key) {
        awaitPointerEventScope {
            var down = false
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (!down && e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { down = true; current(e.changes.first().position) }
                if (down) { e.changes.forEach { it.consume() }; if (e.changes.none { it.pressed }) down = false }
            }
        }
    }
}

/**
 * The right-click menu, shown at [at] (relative to where this is placed). Up and Down move, Enter chooses, Esc or a click elsewhere closes.
 * Choosing closes it first and then runs the action.
 */
@Composable
fun ContextMenu(at: IntOffset, items: List<MenuItem>, label: String, onClose: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val focus = remember { FocusRequester() }
    val choosable = items.withIndex().filter { (it.value as? MenuEntry)?.enabled == true }.map { it.index }
    var hot by remember { mutableStateOf(-1) }
    fun choose(i: Int) { val e = items.getOrNull(i) as? MenuEntry ?: return; if (!e.enabled) return; onClose(); e.onClick() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Popup(popupPositionProvider = AtPointer(at), properties = PopupProperties(focusable = true), onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(min = 220.dp, max = 320.dp).shadow(if (c.isDark) 0.dp else 8.dp, shape).background(c.surface, shape).border(1.dp, c.border, shape)
                .semantics { contentDescription = label }
                .focusRequester(focus).focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Escape -> { onClose(); true }
                        Key.DirectionDown -> { hot = choosable.firstOrNull { it > hot } ?: choosable.firstOrNull() ?: -1; true }
                        Key.DirectionUp -> { hot = choosable.lastOrNull { it < hot } ?: choosable.lastOrNull() ?: -1; true }
                        Key.Enter, Key.NumPadEnter -> { if (hot >= 0) { choose(hot); true } else false }
                        else -> false
                    }
                }
                .padding(vertical = LeafSpace.s2.dp),
        ) {
            items.forEachIndexed { i, item ->
                when (item) {
                    is MenuHeader -> Txt(item.text, Leaf.type.caption, c.textMuted, Modifier.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp))
                    MenuDivider -> Box(Modifier.fillMaxWidth().padding(vertical = LeafSpace.s2.dp).height(1.dp).background(c.border))
                    is MenuEntry -> {
                        val source = remember { MutableInteractionSource() }
                        val hovered by source.collectIsHoveredAsState()
                        val lit = item.enabled && (hovered || hot == i)
                        val colour = when { !item.enabled -> c.textMuted.copy(alpha = 0.6f); item.danger -> c.danger; else -> c.text }
                        Row(
                            Modifier.fillMaxWidth().background(if (lit) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                                .hoverable(source)
                                .clickable(enabled = item.enabled, role = Role.Button) { choose(i) }
                                .padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
                        ) {
                            Box(Modifier.size(18.dp)) { item.icon?.let { Icon(it, null, Modifier.size(18.dp), tint = colour) } }
                            Txt(item.label, Leaf.type.body, colour, Modifier.weight(1f))
                            if (item.shortcut.isNotEmpty()) Txt(item.shortcut, Leaf.type.caption, c.textMuted)
                        }
                    }
                }
            }
        }
    }
}

// ---- What the menus hold ----

/** The menu for page [i] in the reader. It acts on that page only, whatever is chosen in Organise. */
fun readerPageMenu(state: AppState, i: Int): List<MenuItem> {
    val n = state.doc?.view?.pageCount ?: 0
    val idle = state.busy == null
    val one = setOf(i)
    return listOf(
        MenuHeader("Page ${i + 1} of $n"),
        MenuEntry("Turn right", leaf.ui.icons.LeafIcons.RotateRight, enabled = idle) { state.turnSelection(90, one) },
        MenuEntry("Turn left", leaf.ui.icons.LeafIcons.RotateLeft, enabled = idle) { state.turnSelection(-90, one) },
        MenuEntry("Copy this page", leaf.ui.icons.LeafIcons.ContentCopy, enabled = idle) { state.duplicateSelection(one) },
        MenuEntry("Delete this page", leaf.ui.icons.LeafIcons.Delete, danger = true, enabled = idle && n > 1) { state.deleteSelection(one) },
        MenuDivider,
        MenuEntry("Print this page...", leaf.ui.icons.LeafIcons.Print, "Ctrl+P", enabled = idle) { state.printOnePage(i) },
        MenuEntry("Find in this document...", leaf.ui.icons.LeafIcons.Search, "Ctrl+F") { state.openSearch() },
        MenuEntry("Organise pages", leaf.ui.icons.LeafIcons.GridView, enabled = idle) { state.openOrganiseWith(i) },
        MenuEntry("Crop or resize this page...", leaf.ui.icons.LeafIcons.Crop, enabled = idle) { state.openSizeFor(one) },
        MenuEntry("Document details...", leaf.ui.icons.LeafIcons.InfoOutline) { state.openDetails() },
    )
}

/** The menu for a page picture in Organise. Right-clicking a page that is not chosen chooses it alone first, so the menu always acts on what is highlighted. */
fun organisePageMenu(state: AppState, onExtract: () -> Unit, onReplace: () -> Unit = {}): List<MenuItem> {
    val n = state.doc?.view?.pageCount ?: 0
    val sel = state.selection
    val idle = state.busy == null
    val has = sel.isNotEmpty()
    return listOf(
        MenuHeader(selectedText(sel.size)),
        MenuEntry("Turn right", leaf.ui.icons.LeafIcons.RotateRight, enabled = has && idle) { state.turnSelection(90) },
        MenuEntry("Turn left", leaf.ui.icons.LeafIcons.RotateLeft, enabled = has && idle) { state.turnSelection(-90) },
        MenuEntry("Move earlier", leaf.ui.icons.LeafIcons.ArrowBack, enabled = has && idle) { state.nudgeSelection(-1) },
        MenuEntry("Move later", leaf.ui.icons.LeafIcons.ChevronRight, enabled = has && idle) { state.nudgeSelection(1) },
        MenuEntry("Copy", leaf.ui.icons.LeafIcons.ContentCopy, enabled = has && idle) { state.duplicateSelection() },
        MenuEntry("Save as new PDF...", leaf.ui.icons.LeafIcons.Save, enabled = has && idle) { onExtract() },
        MenuEntry("Replace with pages from a PDF...", leaf.ui.icons.LeafIcons.PictureAsPdf, enabled = has && idle) { onReplace() },
        MenuEntry("Delete", leaf.ui.icons.LeafIcons.Delete, danger = true, enabled = has && idle && sel.size < n) { state.deleteSelection() },
        MenuDivider,
        MenuEntry("Add a blank page after", leaf.ui.icons.LeafIcons.Add, enabled = idle) { state.insertBlank() },
        MenuEntry("Select all pages", null, enabled = sel.size < n) { state.selectAllPages() },
    )
}
