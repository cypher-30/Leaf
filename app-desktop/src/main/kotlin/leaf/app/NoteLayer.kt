package leaf.app

import androidx.compose.ui.input.key.onKeyEvent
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.heightIn
import leaf.pdf.constrainShape
import leaf.pdf.ShapeKind
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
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

/** Freehand strokes as rounded lines, [widthPx] thick. */
private fun DrawScope.drawInk(strokes: List<List<PagePoint>>, rgb: Int, widthPx: Float) {
    val color = noteColor(rgb)
    for (s in strokes) {
        if (s.size < 2) continue
        val path = Path()
        path.moveTo(s[0].x * size.width, s[0].y * size.height)
        for (i in 1 until s.size) path.lineTo(s[i].x * size.width, s[i].y * size.height)
        drawPath(path, color, style = Stroke(widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A line, arrow, rectangle or ellipse from [a] to [b], as it will look in the file. */
private fun DrawScope.drawShape(kind: ShapeKind, a: PagePoint, b: PagePoint, rgb: Int, widthPx: Float, filled: Boolean) {
    val color = noteColor(rgb)
    val x1 = a.x * size.width; val y1 = a.y * size.height; val x2 = b.x * size.width; val y2 = b.y * size.height
    val topLeft = Offset(minOf(x1, x2), minOf(y1, y2)); val box = Size(kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
    when (kind) {
        ShapeKind.Line -> drawLine(color, Offset(x1, y1), Offset(x2, y2), widthPx, StrokeCap.Round)
        ShapeKind.Arrow -> {
            drawLine(color, Offset(x1, y1), Offset(x2, y2), widthPx, StrokeCap.Round)
            val angle = kotlin.math.atan2(y2 - y1, x2 - x1)
            val head = maxOf(widthPx * 5f, 10f)
            for (turn in listOf(0.45f, -0.45f)) drawLine(color, Offset(x2, y2), Offset(x2 - head * kotlin.math.cos(angle + turn), y2 - head * kotlin.math.sin(angle + turn)), widthPx, StrokeCap.Round)
        }
        ShapeKind.Rectangle -> {
            if (filled) drawRect(noteColor(leaf.pdf.lightTint(rgb)), topLeft, box)
            drawRect(color, topLeft, box, style = Stroke(widthPx))
        }
        ShapeKind.Ellipse -> {
            if (filled) drawOval(noteColor(leaf.pdf.lightTint(rgb)), topLeft, box)
            drawOval(color, topLeft, box, style = Stroke(widthPx))
        }
    }
}

/** Drag with the pen or a shape tool. Pen strokes go to the waiting pile (see AppState.addInkStroke); a shape is written when you let go. */
@Composable
private fun DrawLayer(state: AppState, tab: DocTab, index: Int, tool: NoteTool) {
    val page = state.doc!!.view.pageSize(index)
    var live by remember { mutableStateOf<List<PagePoint>>(emptyList()) }
    var shape by remember { mutableStateOf<Pair<PagePoint, PagePoint>?>(null) }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index, tool) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat(); val h = size.height.toFloat()
                fun at(o: Offset) = PagePoint((o.x / w).coerceIn(0f, 1f), (o.y / h).coerceIn(0f, 1f))
                val start = at(down.position)
                if (tool == NoteTool.Draw) {
                    val pts = ArrayList<PagePoint>(); pts += start; live = pts.toList()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!p.pressed) break
                        pts += at(p.position); live = pts.toList(); p.consume()
                    }
                    live = emptyList()
                    state.addInkStroke(index, pts)
                } else {
                    val kind = tab.shapeKind
                    var end = start
                    while (true) {
                        val ev = awaitPointerEvent()
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!p.pressed) break
                        end = at(p.position)
                        if (ev.keyboardModifiers.isShiftPressed) end = constrainShape(kind, start, end, page.widthPt, page.heightPt)
                        shape = start to end; p.consume()
                    }
                    shape = null
                    // A click with no drag is not a shape.
                    if (kotlin.math.hypot((end.x - start.x) * page.widthPt, (end.y - start.y) * page.heightPt) >= 3f) state.addShape(index, kind, start, end)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val widthPx = tab.penWidth * size.width / page.widthPt
            if (live.size > 1) drawInk(listOf(live), tab.penColour, widthPx)
            shape?.let { (a, b) -> drawShape(tab.shapeKind, a, b, tab.penColour, widthPx, tab.fillShape) }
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
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val buffered = tab.inkBuffer.filter { it.page == index }
    if (showPending.isNotEmpty() || buffered.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
        val pageW = state.doc!!.view.pageSize(index).widthPt
        for (p in showPending) {
            (p.note as? Note.Markup)?.let { drawMarkup(it.kind, it.lines, it.colour) }
            (p.note as? Note.Comment)?.let { n ->
                val side = size.width * leaf.pdf.NoteLayout.COMMENT_ICON_PT / pageW
                drawRoundRect(noteColor(n.colour), Offset(n.at.x * size.width, n.at.y * size.height), Size(side, side), CornerRadius(side / 5))
            }
            (p.note as? Note.Ink)?.let { drawInk(it.strokes, it.colour, it.widthPt * size.width / pageW) }
            (p.note as? Note.Shape)?.let { drawShape(it.kind, it.from, it.to, it.colour, it.widthPt * size.width / pageW, it.filled) }
            (p.note as? Note.Picture)?.let { n ->
                pictureOf(n.png)?.let { bmp ->
                    val tl = Offset(n.rect.left * size.width, n.rect.top * size.height)
                    drawImage(bmp, dstOffset = androidx.compose.ui.unit.IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = androidx.compose.ui.unit.IntSize(((n.rect.right - n.rect.left) * size.width).toInt().coerceAtLeast(1), ((n.rect.bottom - n.rect.top) * size.height).toInt().coerceAtLeast(1)))
                }
            }
            (p.note as? Note.TextBox)?.let { n ->
                val sizePx = n.sizePt * size.width / pageW
                val width = (((n.rect.right - n.rect.left) * size.width) - 4f * size.width / pageW).toInt().coerceAtLeast(1)
                val layout = measurer.measure(androidx.compose.ui.text.AnnotatedString(n.text), style = TextStyle(fontSize = sizePx.toSp(), lineHeight = (sizePx * 1.3f).toSp(), color = noteColor(n.colour)), constraints = Constraints(maxWidth = width))
                drawText(layout, topLeft = Offset(n.rect.left * size.width + 2f * size.width / pageW, n.rect.top * size.height + 2f * size.width / pageW))
            }
        }
        for (s in buffered) drawInk(listOf(s.points), s.colour, s.widthPt * size.width / pageW)
    }

    if (markup != null) TextSelectLayer(state, tab, index, markup)
    if (tool != null && (tool == NoteTool.Draw || tool == NoteTool.Shapes)) DrawLayer(state, tab, index, tool)
    if (tool == NoteTool.TextBox) TextBoxPlacer(state, tab, index)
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
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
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
    // live: where a text box is while it is being dragged or resized (drawn as an outline; the box itself changes when the mouse is let go)
    var live by remember { mutableStateOf<Pair<String, leaf.pdf.PageRect>?>(null) }
    if (chosen != null) Canvas(Modifier.fillMaxSize()) {
        val b = live?.takeIf { it.first == chosen.id }?.second ?: chosen.bounds
        val pad = 3.dp.toPx()
        drawRoundRect(c.accent, Offset(b.left * size.width - pad, b.top * size.height - pad), Size((b.right - b.left) * size.width + pad * 2, (b.bottom - b.top) * size.height + pad * 2), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
    }
    val edit = tab.commentEdit?.takeIf { it.page == index }
    val textEdit = tab.textEdit?.takeIf { it.page == index }
    val page = state.doc!!.view.pageSize(index)
    val pageWidthPt = page.widthPt
    // The popup is not put inside a size-dependent box (BoxWithConstraints): opening a popup there asks for a layout in the middle of a layout.
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        for (n in here.filter { it.kind == NoteKind.Comment || it.kind == NoteKind.Text }) {
            val b = n.bounds
            Box(
                Modifier.offset { IntOffset((b.left * box.width).toInt(), (b.top * box.height).toInt()) }
                    .size(with(density) { ((b.right - b.left) * box.width).toDp() }, with(density) { ((b.bottom - b.top) * box.height).toDp() })
                    .onKeyEvent { e -> n.kind == NoteKind.Text && state.active?.selectedNote == n.id && nudgeKey(state, e) } // F020: arrows move a chosen text box
                    .pointerHoverIcon(PointerIcon.Hand).focusVisible().clickable(role = Role.Button) { if (n.kind == NoteKind.Text) state.openTextBox(n) else state.openComment(n) }
                    .then(if (n.kind != NoteKind.Text) Modifier else Modifier.pointerInput(n.id, box) {
                        // dragging a text box moves it; a plain click (no drag) still opens it for typing
                        var moved = Offset.Zero
                        detectDragGestures(
                            onDragStart = { moved = Offset.Zero },
                            onDrag = { change, amount ->
                                change.consume(); moved += amount
                                val rw = b.right - b.left; val rh = b.bottom - b.top
                                val l = (b.left + moved.x / box.width).coerceIn(0f, 1f - rw); val tp = (b.top + moved.y / box.height).coerceIn(0f, 1f - rh)
                                live = n.id to leaf.pdf.PageRect(l, tp, l + rw, tp + rh)
                            },
                            onDragEnd = { val done = live?.takeIf { it.first == n.id }?.second; live = null; if (done != null) state.moveTextBox(n, done) },
                            onDragCancel = { live = null },
                        )
                    }),
            )
        }
        if (box.width > 0 && chosen != null && chosen.kind == NoteKind.Text && textEdit == null) TextBoxHandles(state, chosen, box, page, live) { live = it }
        if (edit != null && box.width > 0) {
            val ax = edit.note?.bounds?.left ?: edit.at!!.x
            val ay = edit.note?.bounds?.bottom ?: edit.at!!.y
            CommentPopup(state, edit, IntOffset((box.width * ax).toInt(), (box.height * ay).toInt() + with(density) { 6.dp.roundToPx() }))
        }
        if (textEdit != null && box.width > 0) TextBoxEditor(state, tab, textEdit, box, pageWidthPt)
    }
}

/** The four corners of the picked text box: drag one to resize it (the opposite corner stays put). */
@Composable
private fun TextBoxHandles(state: AppState, n: leaf.pdf.NoteInfo, box: androidx.compose.ui.unit.IntSize, page: leaf.pdf.PageSize, live: Pair<String, leaf.pdf.PageRect>?, setLive: (Pair<String, leaf.pdf.PageRect>?) -> Unit) {
    val c = Leaf.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    val r = live?.takeIf { it.first == n.id }?.second ?: n.bounds
    val start = n.bounds
    val handle = 18.dp
    val half = with(density) { (handle / 2).roundToPx() }
    for (goLeft in listOf(true, false)) for (goUp in listOf(true, false)) {
        val cx = if (goLeft) r.left else r.right; val cy = if (goUp) r.top else r.bottom
        Box(
            Modifier.offset { IntOffset((cx * box.width).toInt() - half, (cy * box.height).toInt() - half) }.size(handle)
                .pointerHoverIcon(LeafCursors.cross, overrideDescendants = true)
                .semantics { contentDescription = "Resize the text box" }
                .pointerInput(n.id, box, goLeft, goUp) {
                    // the opposite corner stays where it is
                    val ax = if (goLeft) start.right else start.left; val ay = if (goUp) start.bottom else start.top
                    val ox = (if (goLeft) start.left else start.right); val oy = (if (goUp) start.top else start.bottom)
                    var moved = Offset.Zero
                    detectDragGestures(
                        onDragStart = { moved = Offset.Zero },
                        onDrag = { change, amount ->
                            change.consume(); moved += amount
                            val px = (ox + moved.x / box.width).coerceIn(0f, 1f); val py = (oy + moved.y / box.height).coerceIn(0f, 1f)
                            val minW = 30f / page.widthPt; val minH = 14f / page.heightPt
                            val l = if (px < ax) minOf(px, ax - minW) else ax
                            val rr = if (px < ax) ax else maxOf(px, ax + minW)
                            val t = if (py < ay) minOf(py, ay - minH) else ay
                            val b = if (py < ay) ay else maxOf(py, ay + minH)
                            setLive(n.id to leaf.pdf.PageRect(l.coerceAtLeast(0f), t.coerceAtLeast(0f), rr.coerceAtMost(1f), b.coerceAtMost(1f)))
                        },
                        onDragEnd = { val done = (live?.takeIf { it.first == n.id }?.second); setLive(null); if (done != null) state.moveTextBox(n, done) },
                        onDragCancel = { setLive(null) },
                    )
                },
        ) {
            Box(Modifier.size(handle).padding(2.dp).background(c.surface, RoundedCornerShape(3.dp)).border(2.dp, c.accent, RoundedCornerShape(3.dp)))
        }
    }
}

/** Click or drag on the page (with the Text box tool) to start a text box there. */
@Composable
private fun TextBoxPlacer(state: AppState, tab: DocTab, index: Int) {
    val c = Leaf.colors
    val page = state.doc!!.view.pageSize(index)
    var drag by remember { mutableStateOf<PageRect?>(null) }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.text, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat(); val h = size.height.toFloat()
                fun at(o: Offset) = PagePoint((o.x / w).coerceIn(0f, 1f), (o.y / h).coerceIn(0f, 1f))
                val a = at(down.position)
                var b = a; var moved = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    b = at(p.position)
                    if ((p.position - down.position).getDistance() > 6f) moved = true
                    drag = PageRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)); p.consume()
                }
                drag = null
                // At least 40 points wide and two lines high; a plain click makes a box about 180 points wide that stays on the page.
                val minW = if (moved) 40f / page.widthPt else 180f / page.widthPt
                val minH = tab.textSize * 2f / page.heightPt
                val left = minOf(a.x, b.x).coerceAtMost(1f - minW).coerceAtLeast(0f)
                val top = minOf(a.y, b.y).coerceAtMost(1f - minH).coerceAtLeast(0f)
                val right = maxOf(maxOf(a.x, b.x), left + minW).coerceAtMost(1f)
                val bottom = maxOf(maxOf(a.y, b.y), top + minH).coerceAtMost(1f)
                state.startTextBox(index, PageRect(left, top, right, bottom))
            }
        },
    ) {
        drag?.let { r -> Canvas(Modifier.fillMaxSize()) {
            drawRect(c.accent, Offset(r.left * size.width, r.top * size.height), Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
        } }
    }
}

/**
 * The box where text is typed in place, drawn at the size it will have on the page. Clicking outside it (or Ctrl+Enter) saves; Esc closes
 * it without saving. It covers the old picture of the text while an existing box is being changed.
 */
@Composable
private fun TextBoxEditor(state: AppState, tab: DocTab, edit: TextEdit, box: androidx.compose.ui.unit.IntSize, pageWidthPt: Float) {
    val c = Leaf.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    var text by remember(edit) { mutableStateOf(edit.note?.text ?: "") }
    var seenFocus by remember(edit) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(edit) { focus.requestFocus() }
    val px = tab.textSize * box.width / pageWidthPt // one point of the page in screen pixels, times the size
    val sideways = (edit.note?.turn ?: 0) % 180 != 0
    val shape = RoundedCornerShape(2.dp)
    androidx.compose.foundation.text.BasicTextField(
        text, { text = it },
        textStyle = Leaf.type.body.copy(fontSize = with(density) { px.toSp() }, lineHeight = with(density) { (px * 1.3f).toSp() }, color = noteColor(tab.penColour)),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(c.accent),
        modifier = Modifier
            .offset { IntOffset((edit.rect.left * box.width).toInt(), (edit.rect.top * box.height).toInt()) }
            // a turned box is typed in the right way up: the lines are as long as the box is tall
            .width(with(density) { (if (sideways) (edit.rect.bottom - edit.rect.top) * box.height else (edit.rect.right - edit.rect.left) * box.width).toDp() })
            .heightIn(min = with(density) { (if (sideways) (edit.rect.right - edit.rect.left) * box.width else (edit.rect.bottom - edit.rect.top) * box.height).toDp() })
            .background(c.page, shape).border(1.5.dp, c.accent, shape).padding(with(density) { (2f * box.width / pageWidthPt).toDp() })
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) seenFocus = true else if (seenFocus) state.saveTextBox(edit, text) }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) false else when {
                    e.key == Key.Escape -> { state.cancelTextBox(); true }
                    e.key == Key.Enter && e.isCtrlPressed -> { state.saveTextBox(edit, text); true }
                    else -> false
                }
            },
    )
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
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.text, overrideDescendants = true).pointerInput(index, kind, chars) {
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
                for (r in rects) drawRect(c.selection.copy(alpha = 0.4f), Offset(r.left * size.width, r.top * size.height), Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height))
            }
        }
    }
}
