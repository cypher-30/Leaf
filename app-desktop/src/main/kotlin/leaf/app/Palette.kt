package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** A group heading or a command, in the order shown. */
private sealed interface PaletteRow {
    class Header(val text: String) : PaletteRow
    class Item(val command: PaletteCommand) : PaletteRow
}

/**
 * The Ctrl+K window: type what you want to do (or part of a file name, or a page number) and press Enter. Arrow keys choose, Esc closes.
 * Commands Leaf cannot do yet are listed dimmed, with a plain note, only when your words match them.
 */
@Composable
fun CommandPalette(state: AppState, commands: List<PaletteCommand>, modifier: Modifier = Modifier, initialQuery: String = "") {
    val c = Leaf.colors
    var query by remember { mutableStateOf(initialQuery) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val rows = remember(commands, query) {
        val ranked = rankCommands(commands, query).filter { query.isNotBlank() || it.available }
        val jump = pageJumpCommand(state, query)
        val all = listOfNotNull(jump) + ranked
        var recent = 0 // with nothing typed, only the four newest recent files are shown
        val shown = if (query.isBlank()) all.filter { it.group != "Recent files" || ++recent <= 4 } else all
        val out = ArrayList<PaletteRow>()
        var last: String? = null
        for (cmd in shown) {
            if (cmd.group != last) { out += PaletteRow.Header(cmd.group); last = cmd.group }
            out += PaletteRow.Item(cmd)
        }
        out
    }
    val selectable = rows.map { it is PaletteRow.Item && it.command.available }
    var selected by remember(rows) { mutableStateOf(selectable.indexOfFirst { it }) }
    val list = rememberLazyListState()
    LaunchedEffect(selected) { if (selected >= 0) list.scrollToItem((selected - 3).coerceAtLeast(0)) }

    fun run(cmd: PaletteCommand) {
        if (!cmd.available) return
        state.closePalette()
        cmd.run()
    }

    BoxWithConstraints(
        modifier.fillMaxSize().background(c.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.closePalette() },
        contentAlignment = Alignment.TopCenter,
    ) {
        val shape = RoundedCornerShape(LeafRadius.xl.dp)
        Column(
            Modifier.padding(top = (maxHeight * 0.14f).coerceAtLeast(LeafSpace.s7.dp), start = LeafSpace.s5.dp, end = LeafSpace.s5.dp)
                .width(minOf(640.dp, maxWidth - LeafSpace.s5.dp * 2))
                .shadow(if (c.isDark) 0.dp else 12.dp, shape).clip(shape).background(c.surface).border(1.dp, c.border, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { /* clicks inside must not close it */ }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                        Key.Escape -> { state.closePalette(); true }
                        Key.DirectionDown -> { selected = nextSelectable(selectable, selected, 1); true }
                        Key.DirectionUp -> { selected = nextSelectable(selectable, selected, -1); true }
                        Key.Enter, Key.NumPadEnter -> { (rows.getOrNull(selected) as? PaletteRow.Item)?.let { run(it.command) }; true }
                        else -> false
                    }
                },
        ) {
            Row(Modifier.fillMaxWidth().padding(LeafSpace.s5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                Icon(LeafIcons.Search, null, Modifier.size(22.dp), tint = c.textMuted)
                LeafTextInput(query, { query = it }, Modifier.weight(1f), placeholder = "Type what you want to do, or a file name", focusRequester = focus)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            if (rows.isEmpty()) {
                Txt(
                    "Nothing matches \"$query\". Try a simpler word, like \"save\", \"page\" or \"merge\".", Leaf.type.body, c.textMuted,
                    Modifier.padding(LeafSpace.s6.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(LeafSpace.s3.dp)) {
                    itemsIndexed(rows) { i, row ->
                        when (row) {
                            is PaletteRow.Header -> Txt(row.text, Leaf.type.caption, c.textMuted, Modifier.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp))
                            is PaletteRow.Item -> CommandRow(row.command, i == selected, onHover = { if (row.command.available) selected = i }) { run(row.command) }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                Txt("Up and down arrows to choose", Leaf.type.caption, c.textMuted)
                Txt("Enter to do it", Leaf.type.caption, c.textMuted)
                Txt("Esc to close", Leaf.type.caption, c.textMuted)
            }
        }
    }
}

@Composable
private fun CommandRow(cmd: PaletteCommand, selected: Boolean, onHover: () -> Unit, onClick: () -> Unit) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    LaunchedEffect(hovered) { if (hovered) onHover() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(LeafRadius.md.dp))
            .background(if (selected) c.accentSoft else Color.Transparent)
            .hoverable(src)
            .focusVisible().clickable(enabled = cmd.available, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = cmd.title + ". " + (if (cmd.available) cmd.description else cmd.note ?: ""); if (!cmd.available) disabled() }
            .padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp)
            .alpha(if (cmd.available) 1f else 0.7f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
    ) {
        Icon(cmd.icon, null, Modifier.size(20.dp), tint = if (cmd.available) c.accent else c.textDisabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Txt(cmd.title, Leaf.type.label, if (cmd.available) c.text else c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Txt(if (cmd.available || cmd.note == null) cmd.description else cmd.description + " " + cmd.note, Leaf.type.caption, c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        cmd.shortcut?.let { sc ->
            Box(Modifier.clip(RoundedCornerShape(LeafRadius.xs.dp)).border(1.dp, c.border, RoundedCornerShape(LeafRadius.xs.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s1.dp)) {
                Txt(sc, Leaf.type.mono, c.textMuted)
            }
        }
    }
}

/** The "Find a tool or file   Ctrl K" box for the top bars. Opens the palette. */
@Composable
fun PaletteButton(state: AppState, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        modifier.clip(shape).border(1.dp, c.borderInput, shape).focusVisible().clickable(role = Role.Button) { state.openPalette() }
            .semantics { contentDescription = "Find a tool or file (Ctrl+K)" }.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Icon(LeafIcons.Search, null, Modifier.size(18.dp), tint = c.textMuted)
        if (!compact) Txt("Find a tool or file", Leaf.type.label, c.textMuted, Modifier.weight(1f, fill = false))
        Box(Modifier.clip(RoundedCornerShape(LeafRadius.xs.dp)).border(1.dp, c.border, RoundedCornerShape(LeafRadius.xs.dp)).padding(horizontal = LeafSpace.s2.dp, vertical = 1.dp)) {
            Txt("Ctrl K", Leaf.type.mono, c.text)
        }
    }
}
