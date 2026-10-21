package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import leaf.pdf.NoteKind
import leaf.pdf.PagePoint
import leaf.ui.components.*
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
        val pageW = state.doc!!.view.pageSize(index).widthPt
        for (p in showPending) {
            (p.note as? Note.Markup)?.let { drawMarkup(it.kind, it.lines, it.colour) }
            (p.note as? Note.Comment)?.let { n ->
                val side = size.width * leaf.pdf.NoteLayout.COMMENT_ICON_PT / pageW
                drawRoundRect(noteColor(n.colour), Offset(n.at.x * size.width, n.at.y * size.height), Size(side, side), CornerRadius(side / 5))
            }
        }
    }

    if (markup != null) TextSelectLayer(state, tab, index, markup)
    if (tab.notesOpen) {
        if (tool == NoteTool.Comment) CommentPlacer(state, index)
        NoteMarks(state, tab, index)
    }
}

/** Click the page (with the Comment tool) to start a comment there. The icon is centred on the click. */
@Composable
private fun CommentPlacer(state: AppState, index: Int) {
    val page = state.doc!!.view.pageSize(index)
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Crosshair).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                up.consume()
                val half = leaf.pdf.NoteLayout.COMMENT_ICON_PT / 2
                val x = (down.position.x / size.width - half / page.widthPt).coerceIn(0f, 1f)
                val y = (down.position.y / size.height - half / page.heightPt).coerceIn(0f, 1f)
                state.startComment(index, PagePoint(x, y))
            }
        },
    )
}

/** What the panel's list says is on this page: an outline round the chosen note, a click area on each comment, and the comment box. */
@Composable
private fun NoteMarks(state: AppState, tab: DocTab, index: Int) {
    val c = Leaf.colors
    val here = tab.noteList?.filter { it.page == index }.orEmpty()
    val chosen = here.firstOrNull { it.id == tab.selectedNote }
    if (chosen != null) Canvas(Modifier.fillMaxSize()) {
        val b = chosen.bounds
        val pad = 3.dp.toPx()
        drawRoundRect(c.accent, Offset(b.left * size.width - pad, b.top * size.height - pad), Size((b.right - b.left) * size.width + pad * 2, (b.bottom - b.top) * size.height + pad * 2), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
    }
    val edit = tab.commentEdit?.takeIf { it.page == index }
    // The popup is not put inside a size-dependent box (BoxWithConstraints): opening a popup there asks for a layout in the middle of a layout.
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        for (n in here.filter { it.kind == NoteKind.Comment }) {
            val b = n.bounds
            Box(
                Modifier.offset { IntOffset((b.left * box.width).toInt(), (b.top * box.height).toInt()) }
                    .size(with(density) { ((b.right - b.left) * box.width).toDp() }, with(density) { ((b.bottom - b.top) * box.height).toDp() })
                    .pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button) { state.openComment(n) },
            )
        }
        if (edit != null && box.width > 0) {
            val ax = edit.note?.bounds?.left ?: edit.at!!.x
            val ay = edit.note?.bounds?.bottom ?: edit.at!!.y
            CommentPopup(state, edit, IntOffset((box.width * ax).toInt(), (box.height * ay).toInt() + with(density) { 6.dp.roundToPx() }))
        }
    }
}

/** The small box where a comment is typed or read. Ctrl+Enter saves, Esc leaves without saving. */
@Composable
private fun CommentPopup(state: AppState, edit: CommentEdit, offset: IntOffset) {
    val c = Leaf.colors
    var text by remember(edit) { mutableStateOf(edit.note?.text ?: "") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(edit) { focus.requestFocus() }
    val existing = edit.note != null
    val changed = text.trim() != (edit.note?.text ?: "")
    val canSave = text.isNotBlank() && changed && state.busy == null
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Popup(offset = offset, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.width(300.dp).shadow(if (c.isDark) 0.dp else 8.dp, shape).background(c.surface, shape).border(1.dp, c.border, shape).padding(LeafSpace.s5.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) false else when {
                        e.key == Key.Escape -> { state.cancelComment(); true }
                        e.key == Key.Enter && e.isCtrlPressed -> { if (canSave) state.saveComment(text); true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
        ) {
            Txt(if (existing) "Comment" else "New comment", Leaf.type.label)
            LeafTextArea(text, { text = it }, Modifier.fillMaxWidth(), placeholder = "Type your comment", focusRequester = focus)
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (existing) LeafButton("Delete", { edit.note?.let { state.deleteNote(it) } }, kind = ButtonKind.Quiet, icon = leaf.ui.icons.LeafIcons.Delete, enabled = state.busy == null)
                Spacer(Modifier.weight(1f))
                LeafButton("Cancel", { state.cancelComment() }, kind = ButtonKind.Quiet)
                LeafButton(if (existing) "Save" else "Add comment", { state.saveComment(text) }, enabled = canSave)
            }
            Txt("Ctrl+Enter saves. Esc closes without saving.", Leaf.type.caption, c.textMuted)
        }
    }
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
