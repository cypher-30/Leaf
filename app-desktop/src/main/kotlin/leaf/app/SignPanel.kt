package leaf.app

import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.withContext
import leaf.pdf.NoteColours
import leaf.pdf.PagePoint
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** A PNG as a picture to draw, kept so a signature is not decoded again on every redraw. */
private val pictureCache = java.util.WeakHashMap<ByteArray, ImageBitmap?>()
fun pictureOf(png: ByteArray): ImageBitmap? = pictureCache.getOrPut(png) {
    try { org.jetbrains.skia.Image.makeFromEncoded(png).toComposeImageBitmap() } catch (_: Exception) { null }
}

private enum class MakeBy(val label: String) { Draw("Draw"), Type("Type"), Picture("Picture") }

/** The right-hand "Sign" panel: the signatures kept on this PC, and a way to make a new one by drawing, typing or choosing a picture. */
@Composable
fun SignPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    androidx.compose.runtime.LaunchedEffect(tab, revision) { state.loadPictures(tab) }
    var by by remember { mutableStateOf(MakeBy.Draw) }
    ToolPanelFrame(LeafIcons.Signature, "Sign", "Close the signature panel", { state.closeSign() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Adds a picture of your signature to the page. It is not a certificate signature that proves who signed; that comes later.", Leaf.type.caption, c.textMuted)

            Txt("Your signatures", Leaf.type.label)
            if (state.signatures.isEmpty()) Txt("None yet. Make one below. Signatures stay on this PC.", Leaf.type.body, c.textMuted)
            state.signatures.forEach { s -> SignatureRow(state, s, tab.signChosen == s.id) }
            tab.signChosen?.let { Txt("Now click the page where it should go, or drag to choose its size. Press Esc to stop.", Leaf.type.label, c.accent) }
            if (tab.signChosen == null && tab.pictures?.isNotEmpty() == true) {
                if (tab.pictureSelected != null) Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    Txt("A signature on the page is picked. Drag it to move it, or drag a corner to make it bigger or smaller. Esc lets go.", Leaf.type.label, c.accent)
                    LeafButton("Delete from the page", { state.deleteSelectedPicture() }, kind = ButtonKind.Quiet, icon = LeafIcons.Delete, enabled = state.busy == null)
                } else Txt("Click a signature on the page to move or resize it.", Leaf.type.caption, c.textMuted)
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("Make a new signature", Leaf.type.label)
            LeafSegmented(MakeBy.entries.map { it.label }, by.ordinal, { by = MakeBy.entries[it] })
            when (by) {
                MakeBy.Draw -> DrawSignature(state)
                MakeBy.Type -> TypeSignature(state)
                MakeBy.Picture -> PictureSignature(state)
            }
        }
    }
}

@Composable
private fun SignatureRow(state: AppState, s: SavedSignature, chosen: Boolean) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val png = remember(s.id) { s.png() }
    val bmp = pictureOf(png)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else Color.Transparent).border(if (chosen) 2.dp else 1.dp, if (chosen) c.accent else c.border, shape).padding(LeafSpace.s3.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(LeafRadius.sm.dp)).background(c.page), contentAlignment = Alignment.Center) {
            if (bmp != null) Image(bmp, "A saved signature", Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafButton(if (chosen) "Chosen" else "Use this", { state.chooseSignature(if (chosen) null else s.id) }, kind = if (chosen) ButtonKind.Quiet else ButtonKind.Primary)
            LeafButton("Delete", { state.deleteSignature(s.id) }, kind = ButtonKind.Quiet, icon = LeafIcons.Delete)
        }
    }
}

private val inkChoices = listOf(NoteColours.pens[0] to "Black", NoteColours.pens[3] to "Blue")

@Composable
private fun InkChoice(rgb: Int, onChange: (Int) -> Unit) {
    val c = Leaf.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("Ink", Leaf.type.label, modifier = Modifier.padding(end = LeafSpace.s2.dp))
        inkChoices.forEach { (v, name) ->
            Box(
                Modifier.size(30.dp).clip(CircleShape).border(2.dp, if (rgb == v) c.text else Color.Transparent, CircleShape)
                    .focusVisible().clickable(role = Role.RadioButton) { onChange(v) }.semantics { selected = rgb == v; contentDescription = name },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(22.dp).clip(CircleShape).background(noteColor(v)).border(1.dp, c.borderInput, CircleShape)) }
        }
    }
}

@Composable
private fun SaveRow(state: AppState, png: ByteArray?, hint: String, onSaved: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
        LeafButton("Save signature", { if (png != null && state.saveSignature(png)) onSaved() }, enabled = png != null)
        if (png == null) Txt(hint, Leaf.type.caption, Leaf.colors.textMuted)
    }
}

/** A pad to draw on with the mouse. */
@Composable
private fun DrawSignature(state: AppState) {
    val c = Leaf.colors
    val strokes = remember { mutableStateListOf<List<PagePoint>>() }
    var live by remember { mutableStateOf<List<PagePoint>>(emptyList()) }
    var ink by remember { mutableStateOf(NoteColours.pens[0]) }
    val widthUnits = 2.5f
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Box(Modifier.fillMaxWidth().height(120.dp).clip(shape).background(c.page).border(1.dp, c.borderInput, shape).pointerHoverIcon(LeafCursors.cross, overrideDescendants = true)) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val d = density
                    val pts = ArrayList<PagePoint>()
                    fun add(o: Offset) { pts += PagePoint(o.x / d, o.y / d) } // in dp, so the picture does not depend on screen scaling
                    add(down.position); live = pts.toList()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!p.pressed) break
                        add(p.position); live = pts.toList(); p.consume()
                    }
                    strokes.add(pts.toList()); live = emptyList()
                }
            },
        ) {
            val color = noteColor(ink)
            fun draw(s: List<PagePoint>) {
                if (s.size < 2) { s.firstOrNull()?.let { drawCircle(color, widthUnits.dp.toPx() / 2, Offset(it.x.dp.toPx(), it.y.dp.toPx())) }; return }
                val path = Path().apply { moveTo(s[0].x.dp.toPx(), s[0].y.dp.toPx()); for (i in 1 until s.size) lineTo(s[i].x.dp.toPx(), s[i].y.dp.toPx()) }
                drawPath(path, color, style = Stroke(widthUnits.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            strokes.forEach(::draw); draw(live)
        }
        if (strokes.isEmpty() && live.isEmpty()) Txt("Draw your signature here with the mouse", Leaf.type.caption, c.pageTextMuted, Modifier.align(Alignment.Center))
    }
    InkChoice(ink) { ink = it }
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        LeafButton("Clear", { strokes.clear() }, kind = ButtonKind.Quiet, enabled = strokes.isNotEmpty())
        LeafButton("Undo stroke", { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }, kind = ButtonKind.Quiet, enabled = strokes.isNotEmpty())
    }
    val png = if (strokes.isEmpty()) null else SignatureImages.fromStrokes(strokes.toList(), ink, widthUnits)
    SaveRow(state, png, "Draw something first.") { strokes.clear() }
}

@Composable
private fun TypeSignature(state: AppState) {
    val c = Leaf.colors
    var text by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(SignatureImages.TypedStyle.Flowing) }
    var ink by remember { mutableStateOf(NoteColours.pens[0]) }
    LeafTextInput(text, { text = it.take(60) }, Modifier.fillMaxWidth(), placeholder = "Type your name")
    LeafSegmented(SignatureImages.TypedStyle.entries.map { it.label }, style.ordinal, { style = SignatureImages.TypedStyle.entries[it] })
    InkChoice(ink) { ink = it }
    val png = remember(text, style, ink) { SignatureImages.fromText(text, style, ink) }
    val bmp = png?.let { pictureOf(it) }
    Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(LeafRadius.md.dp)).background(c.page).border(1.dp, c.borderInput, RoundedCornerShape(LeafRadius.md.dp)), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, "Preview of your typed signature", Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        else Txt("A preview shows here", Leaf.type.caption, c.pageTextMuted)
    }
    SaveRow(state, png, "Type your name first.") { text = "" }
}

@Composable
private fun PictureSignature(state: AppState) {
    val c = Leaf.colors
    var removeWhite by remember { mutableStateOf(true) }
    var file by remember { mutableStateOf<java.io.File?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val pickers = LocalPickers.current
    LeafButton("Choose a picture...", {
        pickers?.pictures("Choose a picture of your signature")?.firstOrNull()?.let { file = it; problem = null }
    }, kind = ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf)
    Txt("A photo or scan of your signature on white paper works best (PNG or JPEG).", Leaf.type.caption, c.textMuted)
    LeafCheckbox(removeWhite, { removeWhite = it }, "Make the white background see-through")
    val png = remember(file, removeWhite) { file?.let { SignatureImages.fromPicture(it, removeWhite) } }
    LaunchedEffectOnce(file, png) { problem = if (file != null && png == null) "Leaf could not read that picture. Try a PNG or JPEG file." else null }
    val bmp = png?.let { pictureOf(it) }
    Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(LeafRadius.md.dp)).background(c.page).border(1.dp, c.borderInput, RoundedCornerShape(LeafRadius.md.dp)), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, "Preview of your picture", Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        else Txt("A preview shows here", Leaf.type.caption, c.pageTextMuted)
    }
    problem?.let { Txt(it, Leaf.type.caption, c.danger) }
    SaveRow(state, png, "Choose a picture first.") { file = null }
}

@Composable
private fun LaunchedEffectOnce(k1: Any?, k2: Any?, block: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(k1, k2) { block() }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// On the page
// ---------------------------------------------------------------------------------------------------------------------------------

/** With a signature chosen, click the page to place it (160 pt wide) or drag to choose its size; a faint copy follows the drag. */
@Composable
fun SignLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!tab.signOpen && !tab.addPictureOpen && !tab.stampsOpen) return
    val chosen = remember(tab.signChosen, tab.pictureChosen, tab.signOpen, tab.stampChosen, tab.stampDate, tab.stampsOpen) { state.placing(tab) } ?: return
    val png = chosen.png
    val aspect = remember(png) { SignatureImages.aspect(png) } ?: return
    val bmp = pictureOf(png)
    val page = state.doc!!.view.pageSize(index)
    var preview by remember { mutableStateOf<leaf.pdf.PageRect?>(null) }

    /** The rectangle for a signature [widthPt] wide with its top-left at [x], [y] (fractions), kept on the page. */
    fun rectAt(x: Float, y: Float, widthPt: Float, upwards: Boolean = false): leaf.pdf.PageRect {
        val w = widthPt / page.widthPt; val h = widthPt / aspect / page.heightPt
        val left = x.coerceIn(0f, (1f - w).coerceAtLeast(0f)); val top = (if (upwards) y - h else y).coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return leaf.pdf.PageRect(left, top, left + w, top + h)
    }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index, chosen.key) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat(); val h = size.height.toFloat()
                val x0 = down.position.x / w; val y0 = down.position.y / h
                var moved = false; var last = down.position
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    last = p.position
                    if ((p.position - down.position).getDistance() > 8f) moved = true
                    if (moved) {
                        val widthPt = (kotlin.math.abs(p.position.x - down.position.x) / w * page.widthPt).coerceAtLeast(30f)
                        val r = rectAt(if (p.position.x >= down.position.x) x0 else x0 - widthPt / page.widthPt, y0, widthPt, upwards = p.position.y < down.position.y)
                        preview = r
                    }
                    p.consume()
                }
                val done = preview
                preview = null
                if (moved && done != null) state.placeChosen(index, done)
                else {
                    val widthPt = minOf(160f, page.widthPt * 0.5f)
                    val half = widthPt / page.widthPt / 2
                    val halfH = widthPt / aspect / page.heightPt / 2
                    state.placeChosen(index, rectAt(x0 - half, y0 - halfH, widthPt))
                }
            }
        },
    ) {
        val r = preview
        if (r != null && bmp != null) Canvas(Modifier.fillMaxSize()) {
            val tl = Offset(r.left * size.width, r.top * size.height)
            val sz = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height)
            drawImage(bmp, dstOffset = androidx.compose.ui.unit.IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = androidx.compose.ui.unit.IntSize(sz.width.toInt().coerceAtLeast(1), sz.height.toInt().coerceAtLeast(1)), alpha = 0.6f)
        }
    }
}

/** A picture on its way to a new place: drawn there until the page picture catches up. */
class PictureGhost(val id: String, val page: Int, val rect: leaf.pdf.PageRect, val png: ByteArray?, val forRevision: Int)

private enum class Corner { TopLeft, TopRight, BottomLeft, BottomRight }

/**
 * With the Sign panel open and no signature chosen: click a placed signature to pick it, drag it to move it, drag a corner to resize it
 * (the shape stays the same). Letting go writes the change as one undoable edit.
 */
@Composable
fun PictureEditLayer(state: AppState, index: Int, fresh: Boolean) {
    val tab = state.active ?: return
    if (!((tab.signOpen && tab.signChosen == null) || (tab.addPictureOpen && tab.pictureChosen == null) || (tab.stampsOpen && tab.stampChosen == null))) return
    val c = Leaf.colors
    val revision = state.revision
    val all = tab.pictures ?: return
    val ghost = tab.pictureGhost
    androidx.compose.runtime.LaunchedEffect(ghost, fresh, revision) { if (ghost != null && revision >= ghost.forRevision && fresh) tab.pictureGhost = null }
    val page = state.doc!!.view.pageSize(index)
    val density = androidx.compose.ui.platform.LocalDensity.current
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // live: the rectangle while a drag is going on
    var live by remember { mutableStateOf<Pair<String, leaf.pdf.PageRect>?>(null) }
    val mine = all.filter { it.page == index }
    val picked = mine.firstOrNull { it.id == tab.pictureSelected }
    val pickedPng by androidx.compose.runtime.produceState<ByteArray?>(null, picked?.id, revision) { value = picked?.let { n -> withContext(kotlinx.coroutines.Dispatchers.IO) { try { tab.doc.view.notePicture(n.id) } catch (_: Exception) { null } } } }
    fun baseRect(n: leaf.pdf.NoteInfo): leaf.pdf.PageRect = ghost?.takeIf { it.id == n.id }?.rect ?: n.bounds
    fun shownRect(n: leaf.pdf.NoteInfo): leaf.pdf.PageRect = live?.takeIf { it.first == n.id }?.second ?: baseRect(n)
    val aspect = { r: leaf.pdf.PageRect -> ((r.right - r.left) * page.widthPt) / ((r.bottom - r.top) * page.heightPt) }

    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        // faint copy while dragging, then the full picture at its new place until the page picture shows it
        val showing = live?.let { (id, r) -> mine.firstOrNull { it.id == id }?.let { r to 0.6f } } ?: ghost?.takeIf { it.page == index && (revision < it.forRevision || !fresh) }?.let { it.rect to 1f }
        Canvas(Modifier.fillMaxSize()) {
            if (showing != null) {
                val (r, alpha) = showing
                val bmp = (pickedPng ?: ghost?.png)?.let { pictureOf(it) }
                val x = (r.left * size.width).toInt(); val y = (r.top * size.height).toInt()
                val w = ((r.right - r.left) * size.width).toInt().coerceAtLeast(1); val h = ((r.bottom - r.top) * size.height).toInt().coerceAtLeast(1)
                if (bmp != null) drawImage(bmp, dstOffset = androidx.compose.ui.unit.IntOffset(x, y), dstSize = androidx.compose.ui.unit.IntSize(w, h), alpha = alpha)
            }
            if (picked != null) {
                val r = shownRect(picked)
                // while cropping: what will be cut off is shaded, and the part that stays is outlined
                tab.cropKeep?.let { k ->
                    val rw = r.right - r.left; val rh = r.bottom - r.top
                    val kl = r.left + k.left * rw; val kt = r.top + k.top * rh; val kr = r.left + k.right * rw; val kb = r.top + k.bottom * rh
                    val shade = c.text.copy(alpha = 0.45f)
                    fun band(l: Float, t: Float, rr: Float, b: Float) { if (rr > l && b > t) drawRect(shade, Offset(l * size.width, t * size.height), Size((rr - l) * size.width, (b - t) * size.height)) }
                    band(r.left, r.top, r.right, kt); band(r.left, kb, r.right, r.bottom); band(r.left, kt, kl, kb); band(kr, kt, r.right, kb)
                    drawRect(c.accent, Offset(kl * size.width, kt * size.height), Size((kr - kl) * size.width, (kb - kt) * size.height), style = Stroke(2.dp.toPx()))
                }
                drawRect(c.accent, Offset(r.left * size.width, r.top * size.height), Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height), style = Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
                val k = tab.cropKeep
                // resize corners on the picture, or (while cropping) a handle on each edge and corner of the part that stays
                val spots = if (k == null) listOf(r.left, r.right).flatMap { cx -> listOf(r.top, r.bottom).map { cy -> cx to cy } }
                    else CropHandle.entries.map { h -> (r.left + h.x(k) * (r.right - r.left)) to (r.top + h.y(k) * (r.bottom - r.top)) }
                for ((cx, cy) in spots) {
                    val o = Offset(cx * size.width - 7.dp.toPx(), cy * size.height - 7.dp.toPx())
                    drawRoundRect(c.surface, o, Size(14.dp.toPx(), 14.dp.toPx()), CornerRadius(3.dp.toPx()))
                    drawRoundRect(c.accent, o, Size(14.dp.toPx(), 14.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
                }
            }
        }
        val cropping = tab.cropKeep != null
        if (box.width > 0 && !cropping) for (n in mine) {
            val r = baseRect(n)
            val w = with(density) { ((r.right - r.left) * box.width).toDp() }; val h = with(density) { ((r.bottom - r.top) * box.height).toDp() }
            val focus = remember(n.id) { androidx.compose.ui.focus.FocusRequester() }
            Box(
                Modifier.offset { androidx.compose.ui.unit.IntOffset((r.left * box.width).toInt(), (r.top * box.height).toInt()) }.size(w, h)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .semantics { contentDescription = "Picture on the page. Drag to move it, or use the arrow keys." }
                    // F020: once picked, the picture has the keyboard: the arrows move it 1 point, 10 with Shift
                    .focusRequester(focus)
                    .onKeyEvent { e -> nudgeKey(state, e) }
                    .focusable()
                    .pointerInput(n.id, revision) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            state.selectPicture(n.id)
                            runCatching { focus.requestFocus() }
                            val start = baseRect(n)
                            var moved = false
                            while (true) {
                                val ev = awaitPointerEvent()
                                val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!p.pressed) break
                                val dx = (p.position.x - down.position.x) / box.width; val dy = (p.position.y - down.position.y) / box.height
                                if (kotlin.math.abs(dx) * box.width + kotlin.math.abs(dy) * box.height > 6f) moved = true
                                if (moved) {
                                    val rw = start.right - start.left; val rh = start.bottom - start.top
                                    val l = (start.left + dx).coerceIn(0f, 1f - rw); val t = (start.top + dy).coerceIn(0f, 1f - rh)
                                    live = n.id to leaf.pdf.PageRect(l, t, l + rw, t + rh)
                                }
                                p.consume()
                            }
                            val done = live?.takeIf { it.first == n.id }?.second
                            live = null
                            if (moved && done != null) state.movePicture(n, done, pickedPng)
                        }
                    },
            )
        }
        if (box.width > 0 && picked != null && cropping) CropHandles(state, tab, baseRect(picked), box)
        if (box.width > 0 && picked != null && !cropping) {
            val r = baseRect(picked)
            for (corner in Corner.entries) {
                val cx = if (corner == Corner.TopLeft || corner == Corner.BottomLeft) r.left else r.right
                val cy = if (corner == Corner.TopLeft || corner == Corner.TopRight) r.top else r.bottom
                Box(
                    Modifier.offset { androidx.compose.ui.unit.IntOffset((cx * box.width - 9.dp.toPx()).toInt(), (cy * box.height - 9.dp.toPx()).toInt()) }.size(18.dp)
                        .pointerHoverIcon(LeafCursors.cross, overrideDescendants = true)
                        .semantics { contentDescription = "Resize the picture" }
                        .pointerInput(picked.id, revision, corner) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = baseRect(picked)
                                val ratio = aspect(start)
                                // the opposite corner stays where it is
                                val ax = if (corner == Corner.TopLeft || corner == Corner.BottomLeft) start.right else start.left
                                val ay = if (corner == Corner.TopLeft || corner == Corner.TopRight) start.bottom else start.top
                                var moved = false
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!p.pressed) break
                                    moved = true
                                    val px = ((cx * box.width - 9.dp.toPx()) + p.position.x) / box.width
                                    val wFrac = kotlin.math.abs(px - ax).coerceIn(30f / page.widthPt, 1f)
                                    val hFrac = (wFrac * page.widthPt / ratio) / page.heightPt
                                    val goLeft = corner == Corner.TopLeft || corner == Corner.BottomLeft
                                    val goUp = corner == Corner.TopLeft || corner == Corner.TopRight
                                    var l = if (goLeft) ax - wFrac else ax; var t = if (goUp) ay - hFrac else ay
                                    l = l.coerceIn(0f, 1f - wFrac); t = t.coerceIn(0f, 1f - hFrac)
                                    live = picked.id to leaf.pdf.PageRect(l, t, l + wFrac, t + hFrac)
                                    p.consume()
                                }
                                val done = live?.takeIf { it.first == picked.id }?.second
                                live = null
                                if (moved && done != null) state.movePicture(picked, done, pickedPng)
                            }
                        },
                )
            }
        }
    }
}

/**
 * F020: while cropping a picked picture ([r], page fractions), a handle on each edge and corner of the part that stays. Dragging one moves
 * that edge (or both edges of a corner); the shading follows, and the sliders in the panel show the same numbers. Nothing is cut until Crop.
 */
@Composable
private fun CropHandles(state: AppState, tab: DocTab, r: leaf.pdf.PageRect, box: androidx.compose.ui.unit.IntSize) {
    val keep = tab.cropKeep ?: return
    val picW = (r.right - r.left) * box.width; val picH = (r.bottom - r.top) * box.height
    if (picW < 1f || picH < 1f) return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val margin = with(density) { 12.dp.toPx() }
    // One layer over the picture (it does not move while dragging, so the drag is measured in one place); a press near a handle takes it.
    Box(
        Modifier.offset { androidx.compose.ui.unit.IntOffset((r.left * box.width - margin).toInt(), (r.top * box.height - margin).toInt()) }
            .size(with(density) { (picW + 2 * margin).toDp() }, with(density) { (picH + 2 * margin).toDp() })
            .pointerInput(r, box) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = tab.cropKeep ?: return@awaitEachGesture
                    val px = down.position.x - margin; val py = down.position.y - margin
                    val h = CropHandle.entries.minByOrNull { (it.x(start) * picW - px).let { d -> d * d } + (it.y(start) * picH - py).let { d -> d * d } }
                        ?.takeIf { kotlin.math.hypot(it.x(start) * picW - px, it.y(start) * picH - py) <= margin } ?: return@awaitEachGesture
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!p.pressed) break
                        state.dragCrop(start, h, (p.position.x - down.position.x) / picW, (p.position.y - down.position.y) / picH)
                        p.consume()
                    }
                }
            },
    ) {
        // where each handle is, for screen readers and the test driver (the drawing is done with the picture outline)
        for (h in CropHandle.entries) Box(
            Modifier.offset { androidx.compose.ui.unit.IntOffset((margin + h.x(keep) * picW - 9.dp.toPx()).toInt(), (margin + h.y(keep) * picH - 9.dp.toPx()).toInt()) }.size(18.dp)
                .pointerHoverIcon(LeafCursors.cross)
                .semantics { contentDescription = "Crop from the ${h.words}" },
        )
    }
}

/** F020: the arrow keys move the picked picture or text box (1 point, 10 with Shift). True when the key was used. */
internal fun nudgeKey(state: AppState, e: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.isCtrlPressed || e.isAltPressed) return false
    val step = if (e.isShiftPressed) 10f else 1f
    return when (e.key) {
        androidx.compose.ui.input.key.Key.DirectionLeft -> state.nudgePicked(-step, 0f)
        androidx.compose.ui.input.key.Key.DirectionRight -> state.nudgePicked(step, 0f)
        androidx.compose.ui.input.key.Key.DirectionUp -> state.nudgePicked(0f, -step)
        androidx.compose.ui.input.key.Key.DirectionDown -> state.nudgePicked(0f, step)
        else -> false
    }
}
