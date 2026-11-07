package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** The right-hand "Read words in a box" panel: drag a box over words on a page, then copy what Leaf read. */
@Composable
fun ReadBoxPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    ToolPanelFrame(LeafIcons.Subject, "Read words in a box", "Close read words", { state.closeReadBox() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Drag a box over some words on a page. Leaf gives you the words to copy. If the page has no real words there (a scan or a picture of text), Leaf reads the picture instead. Nothing in the file changes.", Leaf.type.caption, c.textMuted)
            if (tab.boxLimited == true) LeafBanner("Copying is switched off for this file", state.limitedSentence, BannerKind.Warning, Modifier.fillMaxWidth())
            tab.boxError?.let { if (tab.boxLimited != true) LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            tab.boxNote?.let { LeafBanner("Note", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            if (tab.boxReading) Txt("Reading the words...", Leaf.type.body, c.textMuted)
            val words = tab.boxWords
            if (words != null) {
                Txt("Found on page ${tab.boxPage + 1}, by ${tab.boxSource}", Leaf.type.label)
                LeafSurfaceCard(Modifier.fillMaxWidth()) { Txt(words, Leaf.type.body) }
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Copy the words", { state.copyBoxWords() }, kind = ButtonKind.Primary, icon = LeafIcons.Check)
                    LeafButton("Clear", { tab.boxWords = null; tab.boxRect = null; tab.boxNote = null }, kind = ButtonKind.Quiet)
                }
                if (tab.boxSource?.contains("OCR") == true) Txt("Reading a picture can get letters wrong. Check what you copy.", Leaf.type.caption, c.textMuted)
            } else if (!tab.boxReading && tab.boxLimited != true) Txt("Drag a box on the page to begin.", Leaf.type.body, c.accent)
            Txt("Reading pictures works for English. For other languages use Make scans searchable (OCR) with that language.", Leaf.type.caption, c.textMuted)
        }
    }
}

/** Over each page while the panel is shown: drag a box; the last box stays outlined. */
@Composable
fun ReadBoxLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!state.readBoxEditing) return
    val c = Leaf.colors
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val chosen = tab.boxRect?.takeIf { tab.boxPage == index }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position; var end = start
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position; live = start to end; p.consume()
                }
                live = null
                if (kotlin.math.hypot(end.x - start.x, end.y - start.y) >= 6f) {
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    state.readBox(index, minOf(start.x, end.x) / w, minOf(start.y, end.y) / h, maxOf(start.x, end.x) / w, maxOf(start.y, end.y) / h)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            chosen?.let { r ->
                val tl = Offset(r.left * size.width, r.top * size.height); val sz = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height)
                drawRect(c.accent.copy(alpha = 0.15f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
            }
            live?.let { (a, z) ->
                val tl = Offset(minOf(a.x, z.x), minOf(a.y, z.y)); val sz = Size(kotlin.math.abs(z.x - a.x), kotlin.math.abs(z.y - a.y))
                drawRect(c.accent.copy(alpha = 0.25f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
            }
        }
    }
}
