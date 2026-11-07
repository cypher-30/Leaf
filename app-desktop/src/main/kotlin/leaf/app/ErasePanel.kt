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

/** The right-hand "Erase text or whiteout" panel: pick what a dragged box does, then drag it over the page. */
@Composable
fun ErasePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val busy = state.busy != null
    ToolPanelFrame(LeafIcons.Eraser, "Erase text or whiteout", "Close the erase panel", { state.closeErase() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Drag a box over part of a page. Each box is one step you can undo.", Leaf.type.caption, c.textMuted)
            tab.eraseNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            tab.eraseError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }

            Txt("What should the box do?", Leaf.type.label)
            LeafSegmented(listOf("Erase the words", "Cover with a box"), tab.eraseMode, { tab.eraseMode = it; tab.eraseNote = null; tab.eraseError = null }, Modifier.fillMaxWidth())
            if (tab.eraseMode == 0) {
                Txt("Takes the words under the box out of the page, and the rest of the line stays where it is. Searching for them no longer finds them.", Leaf.type.body, c.text)
                Txt("This only works on words that are really text. Words that are part of a picture, such as a scan, cannot be erased this way: cover them with a box instead.", Leaf.type.caption, c.textMuted)
            } else {
                Txt("Paints a plain box over the page. Use it to hide something you can see.", Leaf.type.body, c.text)
                Txt("What colour?", Leaf.type.label)
                LeafSegmented(listOf("Match the paper", "White"), if (tab.eraseWhite) 1 else 0, { tab.eraseWhite = it == 1 }, Modifier.fillMaxWidth())
                LeafBanner(
                    "The words are still in the file",
                    "A box only covers them. Anyone can still find them by searching, or copy them out. To remove private details for good, use Redact.",
                    BannerKind.Warning, Modifier.fillMaxWidth(),
                )
                LeafButton("Open Redact instead", { state.openRedact() }, kind = ButtonKind.Quiet, icon = LeafIcons.Redact, enabled = !busy)
            }
            if (tab.eraseMode == 0) Txt("Pictures, drawings and notes are never changed by Erase the words.", Leaf.type.caption, c.textMuted)
        }
    }
}

/** Over each page while the Erase panel is shown: drag a box, and it is erased or covered when you let go. */
@Composable
fun EraseLayer(state: AppState, index: Int) {
    if (!state.eraseEditing) return
    val c = Leaf.colors
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat(); val h = size.height.toFloat()
                val start = down.position; var end = start
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position; live = start to end; p.consume()
                }
                live = null
                if (kotlin.math.hypot(end.x - start.x, end.y - start.y) >= 6f) {
                    state.eraseBox(index, minOf(start.x, end.x) / w, minOf(start.y, end.y) / h, maxOf(start.x, end.x) / w, maxOf(start.y, end.y) / h)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            live?.let { (a, b) ->
                val tl = Offset(minOf(a.x, b.x), minOf(a.y, b.y)); val sz = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
                drawRect(c.danger.copy(alpha = 0.18f), tl, sz); drawRect(c.danger, tl, sz, style = Stroke(2f))
            }
        }
    }
}
