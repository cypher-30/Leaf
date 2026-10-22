package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** Coloured boxes over the words found on one page; the chosen match also gets an outline. Takes no clicks. */
@Composable
fun SearchHighlightLayer(state: AppState, index: Int) {
    val here = state.hitsByPage[index] ?: return
    val c = Leaf.colors
    val current = state.currentHit
    Canvas(Modifier.fillMaxSize()) {
        for ((i, m) in here) for (r in m.rects) {
            val x = r.left * size.width; val y = r.top * size.height
            val w = (r.right - r.left) * size.width; val h = (r.bottom - r.top) * size.height
            drawRoundRect(c.searchHighlight, Offset(x - 1.dp.toPx(), y - 1.dp.toPx()), Size(w + 2.dp.toPx(), h + 2.dp.toPx()), CornerRadius(2.dp.toPx()), alpha = if (i == current) 1f else 0.6f, blendMode = BlendMode.Multiply)
            if (i == current) drawRoundRect(c.accent, Offset(x - 2.dp.toPx(), y - 2.dp.toPx()), Size(w + 4.dp.toPx(), h + 4.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
        }
    }
}

/** The right-hand "Find in this document" panel: a box, the count, previous and next, and the list of matches with the words around each. */
@Composable
fun FindPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.searchFocusTick) { focus.requestFocus() }
    val list = rememberLazyListState()
    LaunchedEffect(state.currentHit) { if (state.currentHit >= 0) list.scrollToItem((state.currentHit - 2).coerceAtLeast(0)) }
    Column(
        modifier.width(320.dp).fillMaxHeight().background(c.surface).border(1.dp, c.border).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                Key.Enter -> { if (e.isShiftPressed) state.previousHit() else state.nextHit(); true }
                Key.Escape -> { state.closeSearch(); true }
                else -> false
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp, end = LeafSpace.s3.dp, top = LeafSpace.s4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Txt("Find in this document", Leaf.type.heading, modifier = Modifier.weight(1f))
            LeafIconButton(LeafIcons.Close, "Close find (Esc)", { state.closeSearch() })
        }
        Column(Modifier.padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            LeafTextInput(state.query, { state.typeQuery(it) }, Modifier.fillMaxWidth(), placeholder = "Type a word or phrase", focusRequester = focus)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                val status = when {
                    state.hits.isNotEmpty() -> "${state.currentHit + 1} of ${state.hits.size}" + if (state.searching) " so far" else ""
                    state.searching -> "Searching..."
                    else -> ""
                }
                Txt(status, Leaf.type.label, c.textMuted, Modifier.weight(1f))
                LeafIconButton(LeafIcons.ExpandLess, "Previous match (Shift+Enter)", { state.previousHit() }, enabled = state.hits.isNotEmpty())
                LeafIconButton(LeafIcons.ExpandMore, "Next match (Enter)", { state.nextHit() }, enabled = state.hits.isNotEmpty())
            }
            state.searchNote?.let { Txt(it, Leaf.type.body, c.textMuted) }
            if (state.query.isBlank()) Txt("Type a word or phrase. Every match is listed here and marked on the pages.", Leaf.type.body, c.textMuted)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp)) {
            itemsIndexed(state.hits) { i, h ->
                val sel = i == state.currentHit
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(LeafRadius.md.dp)).background(if (sel) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                        .focusVisible().clickable(role = Role.Button) { state.selectHit(i) }.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
                    horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
                ) {
                    Txt("p. ${h.page + 1}", Leaf.type.label, c.textMuted, Modifier.width(36.dp))
                    val m = h.match
                    val text = buildAnnotatedString {
                        append(m.snippet.substring(0, m.matchStart))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.snippet.substring(m.matchStart, m.matchEnd)) }
                        append(m.snippet.substring(m.matchEnd))
                    }
                    BasicText(text, Modifier.weight(1f), style = Leaf.type.label.copy(color = c.text))
                }
            }
        }
    }
}
