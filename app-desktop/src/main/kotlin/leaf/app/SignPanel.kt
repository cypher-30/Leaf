package leaf.app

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
    var by by remember { mutableStateOf(MakeBy.Draw) }
    Column(modifier.width(340.dp).fillMaxHeight().background(c.surface).border(1.dp, c.border)) {
        Row(Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp, end = LeafSpace.s3.dp, top = LeafSpace.s4.dp, bottom = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Icon(LeafIcons.Signature, null, Modifier.size(22.dp), tint = c.accent)
            Txt("Sign", Leaf.type.heading, modifier = Modifier.weight(1f))
            LeafIconButton(LeafIcons.Close, "Close the signature panel", { state.closeSign() })
        }
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Adds a picture of your signature to the page. It is not a certificate signature that proves who signed; that comes later.", Leaf.type.caption, c.textMuted)

            Txt("Your signatures", Leaf.type.label)
            if (state.signatures.isEmpty()) Txt("None yet. Make one below. Signatures stay on this PC.", Leaf.type.body, c.textMuted)
            state.signatures.forEach { s -> SignatureRow(state, s, tab.signChosen == s.id) }
            tab.signChosen?.let { Txt("Now click the page where it should go, or drag to choose its size. Press Esc to stop.", Leaf.type.label, c.accent) }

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
                    .clickable(role = Role.RadioButton) { onChange(v) }.semantics { selected = rgb == v; contentDescription = name },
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
    Box(Modifier.fillMaxWidth().height(120.dp).clip(shape).background(c.page).border(1.dp, c.borderInput, shape).pointerHoverIcon(PointerIcon.Crosshair)) {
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
    LeafButton("Choose a picture...", {
        val d = java.awt.FileDialog(null as java.awt.Frame?, "Choose a picture of your signature", java.awt.FileDialog.LOAD)
        d.setFilenameFilter { _, n -> n.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") } }
        d.isVisible = true
        d.file?.let { file = java.io.File(d.directory, it); problem = null }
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
    if (!tab.signOpen) return
    val sig = state.signatures.firstOrNull { it.id == tab.signChosen } ?: return
    val png = remember(sig.id) { sig.png() }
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
        Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Crosshair).pointerInput(index, sig.id) {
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
                if (moved && done != null) state.placeSignature(index, done)
                else {
                    val widthPt = minOf(160f, page.widthPt * 0.5f)
                    val half = widthPt / page.widthPt / 2
                    val halfH = widthPt / aspect / page.heightPt / 2
                    state.placeSignature(index, rectAt(x0 - half, y0 - halfH, widthPt))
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
