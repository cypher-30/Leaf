package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.PageChars
import leaf.pdf.PageRect
import leaf.pdf.nearestChar
import leaf.pdf.selectionRects
import leaf.ui.theme.Leaf

/** Draws highlight, underline or strikethrough boxes the way the PDF will show them (the marker multiplies, so the text stays readable). */
private fun DrawScope.drawMarkup(kind: MarkupKind, rects: List<PageRect>, rgb: Int) {
    val color = noteColor(rgb)
    for (r in rects) {
        val x = r.left * size.width; val y = r.top * size.height
        val w = (r.right - r.left) * size.width; val h = (r.bottom - r.top) * size.height
        when (kind) {
            MarkupKind.Highlight -> drawRect(color, Offset(x, y), Size(w, h), blendMode = BlendMode.Multiply)
            MarkupKind.Underline -> drawRect(color, Offset(x, y + h - maxOf(1f, h * 0.08f)), Size(w, maxOf(1f, h * 0.08f)))
            MarkupKind.Strike -> drawRect(color, Offset(x, y + h / 2 - maxOf(1f, h * 0.04f)), Size(w, maxOf(1f, h * 0.08f)))
        }
    }
}

/**
 * Everything the note tools put over one page: notes that are being written into the file (so they do not vanish for a moment),
 * and, with a text tool chosen, dragging across words to select them. [fresh] says the page picture already shows the latest
 * version of the file.
 */
@Composable
fun NoteLayer(state: AppState, index: Int, fresh: Boolean) {
    val tab = state.active ?: return
    val revision = state.revision
    val tool = if (tab.notesOpen) tab.noteTool else null
    val markup = tool?.markup

    // Notes waiting to be saved are drawn until the page picture shows them; then they are forgotten (so an Undo cannot bring them back).
    val mine = tab.pendingNotes.filter { it.note.page == index }
    for (p in mine) LaunchedEffect(p, fresh, revision) { if (revision >= p.forRevision && fresh) state.dropPending(p) }
    val showPending = mine.filter { revision < it.forRevision || !fresh }
    if (showPending.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
        for (p in showPending) (p.note as? Note.Markup)?.let { drawMarkup(it.kind, it.lines, it.colour) }
    }

    if (markup != null) TextSelectLayer(state, tab, index, markup)
}

/** Drag across words with the highlighter, underliner or strike tool; letting go writes the note. */
@Composable
private fun TextSelectLayer(state: AppState, tab: DocTab, index: Int, kind: MarkupKind) {
    val c = Leaf.colors
    val revision = state.revision
    val chars by produceState<PageChars?>(null, tab, revision, index) { value = state.charsFor(tab, index) }
    var anchor by remember { mutableIntStateOf(-1) }
    var head by remember { mutableIntStateOf(-1) }
    val aspect = state.doc!!.view.pageSize(index).let { it.widthPt / it.heightPt }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Text).pointerInput(index, kind, chars) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val ch = chars
                if (ch == null || ch.codes.none { it > 32 }) { state.noTextToMark(); return@awaitEachGesture }
                val w = size.width.toFloat(); val h = size.height.toFloat()
                fun at(o: Offset) = nearestChar(ch, o.x / w, o.y / h, aspect)
                anchor = at(down.position); head = anchor
                var moved = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) {
                        val rects = if (moved) selectionRects(ch, anchor, head) else emptyList()
                        if (rects.isNotEmpty()) state.addMarkup(index, kind, rects)
                        break
                    }
                    head = at(p.position)
                    if ((p.position - down.position).getDistance() > 6f) moved = true
                    p.consume()
                }
                anchor = -1; head = -1
            }
        },
    ) {
        val ch = chars
        if (ch != null && anchor >= 0 && head >= 0) {
            val rects = remember(ch, anchor, head) { selectionRects(ch, anchor, head) }
            Canvas(Modifier.fillMaxSize()) {
                for (r in rects) drawRect(c.selection, Offset(r.left * size.width, r.top * size.height), Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height))
            }
        }
    }
}
