package leaf.phone

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import leaf.pdf.FormField
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import leaf.pdf.PdfDocument
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTouch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What is being moved: a note (picture or text box), or one [spot] of the form field called [field]. */
class MoveThing(val page: Int, val bounds: PageRect, val note: NoteInfo? = null, val field: String? = null, val spot: Int = 0)

/** Moving, resizing and turning a picture, text box or form field that is already on a page (F020, F030). Nothing changes in the file until Done or Turn. */
class MoveState(private val app: PhoneApp, private val file: OpenFile) {
    var on by mutableStateOf<MoveThing?>(null); private set
    /** Where it is being dragged to, in fractions of the page. */
    var rect by mutableStateOf<PageRect?>(null); private set
    /** What it looks like, cut out of the page, so the person sees it move. */
    var image by mutableStateOf<ImageBitmap?>(null); private set
    /** The change is being written; the picture stays in its new place until the page behind it is drawn again. */
    var keeping by mutableStateOf(false); private set

    val active get() = on != null
    val page get() = on?.page ?: 0
    val isPicture get() = on?.note?.kind == NoteKind.Picture
    val isField get() = on?.field != null
    val thing get() = if (isPicture) "picture" else if (isField) "form field" else "text box"
    private val moved get() = rect != on?.bounds

    fun start(n: NoteInfo) {
        if (n.kind != NoteKind.Picture && n.kind != NoteKind.Text) return
        begin(MoveThing(n.page, n.bounds, note = n))
    }

    /** One box of a form field; for a group of round buttons each button moves on its own. */
    fun start(f: FormField, spot: Int) { f.spots.getOrNull(spot)?.let { begin(MoveThing(it.page, it.bounds, field = f.name, spot = spot)) } }

    private fun begin(t: MoveThing) { on = t; rect = t.bounds; keeping = false; image = cutOut(t); madeFor = file.doc.revision }

    private var madeFor = -1
    /** Something else changed the file, so where the thing is may be out of date. */
    fun closeIfOutdated() { if (active && !keeping && madeFor != file.doc.revision) close() }

    private fun cutOut(n: MoveThing): ImageBitmap? = runCatching {
        val b = file.reader.pageImage(n.page)!!.asAndroidBitmap()
        val x = (n.bounds.left * b.width).roundToInt().coerceIn(0, b.width - 1); val y = (n.bounds.top * b.height).roundToInt().coerceIn(0, b.height - 1)
        val w = ((n.bounds.right - n.bounds.left) * b.width).roundToInt().coerceIn(1, b.width - x); val h = ((n.bounds.bottom - n.bounds.top) * b.height).roundToInt().coerceIn(1, b.height - y)
        Bitmap.createBitmap(b, x, y, w, h).let { if (it === b) it.copy(Bitmap.Config.ARGB_8888, false) else it }.asImageBitmap() // our own copy: the reader may drop its picture
    }.getOrNull()

    fun moveBy(dx: Float, dy: Float) {
        val q = rect ?: return; val r = file.reader; if (keeping) return
        val w = q.right - q.left; val h = q.bottom - q.top
        val l = (q.left + dx / (r.widths[page] * r.zoom)).coerceIn(0f, maxOf(0f, 1f - w)); val t = (q.top + dy / (r.heights[page] * r.zoom)).coerceIn(0f, maxOf(0f, 1f - h))
        rect = PageRect(l, t, l + w, t + h)
    }

    /** The corner dragged by ([dx], [dy]) pixels. A picture keeps its shape; a text box changes its width and its words wrap again. */
    fun resize(dx: Float, dy: Float, minPx: Float) {
        val q = rect ?: return; val r = file.reader; if (keeping) return
        val pw = r.widths[page] * r.zoom; val ph = r.heights[page] * r.zoom
        val w0 = (q.right - q.left) * pw; val h0 = (q.bottom - q.top) * ph
        if (w0 <= 0f || h0 <= 0f) return
        val aspect = w0 / h0
        val most = if (isPicture) minOf((1f - q.left) * pw, (1f - q.top) * ph * aspect) else (1f - q.left) * pw
        val w = (w0 + if (isPicture) (dx + dy * aspect) / 2 else dx).coerceIn(minOf(minPx, most, w0), most) // something small to begin with, such as a tick box, does not jump bigger
        val h = if (isPicture) w / aspect else if (isField) (h0 + dy).coerceIn(minOf(minPx, h0), maxOf(h0, (1f - q.top) * ph)) else h0
        rect = PageRect(q.left, q.top, q.left + w / pw, q.top + h / ph)
    }

    fun cancel() { if (!keeping) close() }
    fun close() { on = null; rect = null; image = null; keeping = false }

    fun done() {
        val t = on ?: return; val q = rect ?: return
        if (keeping || app.busy != null) return
        if (!moved) { close(); return }
        write("Moving the $thing", { d -> if (t.field != null) d.moveFormField(t.field, t.spot, q) else d.moveNote(t.note!!.id, q) }) { close() }
    }

    fun delete() {
        val n = on?.note ?: return
        if (keeping || app.busy != null) return
        image = null
        write("Removing the $thing", { it.deleteNote(n.id) }) { close() }
    }

    /** A quarter turn, at once, together with any move not kept yet; the picture stays chosen, so it can be turned or moved again. */
    fun turn(quarters: Int) {
        val n = on?.note ?: return; val q = rect ?: return
        if (keeping || app.busy != null) return
        val cx = (q.left + q.right) / 2; val cy = (q.top + q.bottom) / 2; val move = moved
        fun nearest(d: PdfDocument) = d.view.notes(n.page).filter { it.kind == n.kind }.minByOrNull { abs((it.bounds.left + it.bounds.right) / 2 - cx) + abs((it.bounds.top + it.bounds.bottom) / 2 - cy) }
        var now: NoteInfo? = null
        write("Turning the $thing", { d ->
            if (move) d.moveNote(n.id, q)
            val id = if (move) nearest(d)?.id ?: n.id else n.id // its name may change with each version of the file
            if (n.kind == NoteKind.Picture) d.changePicture(id, quarters, null) else d.turnTextBox(id, quarters)
            now = nearest(d)
        }) { now?.let { start(it) } ?: close() }
    }

    private fun write(label: String, change: (PdfDocument) -> Unit, then: () -> Unit) {
        val mine = on; keeping = true
        var ok = false
        app.edit(label, change, after = { ok = true })
        app.scope.launch {
            snapshotFlow { app.busy }.first { it == null }
            if (on !== mine) return@launch
            if (!ok) { keeping = false; return@launch } // the problem is shown; the person can try again or cancel
            withTimeoutOrNull(REDRAW_MS) { snapshotFlow { file.reader.drawn; file.reader.upToDate(mine!!.page) }.first { it } }
            if (on === mine) then()
        }
    }

    private companion object { const val REDRAW_MS = 4000L }
}

/** The chosen picture over the page, its outline and the corner to pull. */
@Composable
fun MoveHandles(m: MoveState, file: OpenFile) {
    val n = m.on ?: return
    val c = Leaf.colors
    val density = LocalDensity.current
    val touch = with(density) { LeafTouch.target.dp.toPx() }; val step = with(density) { LeafSpace.s5.dp.toPx() }
    fun spot(): Pair<Offset, Size>? { val q = m.rect ?: return null; val a = file.reader.screenOf(n.page, q.left, q.top); val b = file.reader.screenOf(n.page, q.right, q.bottom); return a to Size(b.x - a.x, b.y - a.y) }
    Box(Modifier.fillMaxSize()) {
        fun Modifier.over(corner: Boolean) = layout { me, _ ->
            val (at, s) = spot() ?: (Offset.Zero to Size.Zero)
            val size = if (corner) IntSize(touch.roundToInt(), touch.roundToInt()) else IntSize(maxOf(s.width, touch).roundToInt(), maxOf(s.height, touch).roundToInt())
            val p = me.measure(Constraints.fixed(size.width, size.height))
            val mid = at + if (corner) Offset(s.width, s.height) else Offset(s.width / 2, s.height / 2)
            layout(size.width, size.height) { p.place(IntOffset((mid.x - size.width / 2f).roundToInt(), (mid.y - size.height / 2f).roundToInt())) }
        }
        Box(
            Modifier.over(corner = false).semantics {
                contentDescription = "The ${m.thing} on page ${n.page + 1}. Drag to move it."
                customActions = listOf(
                    CustomAccessibilityAction("Move up") { m.moveBy(0f, -step); true }, CustomAccessibilityAction("Move down") { m.moveBy(0f, step); true },
                    CustomAccessibilityAction("Move left") { m.moveBy(-step, 0f); true }, CustomAccessibilityAction("Move right") { m.moveBy(step, 0f); true },
                    CustomAccessibilityAction("Make bigger") { m.resize(step, step, touch / 2); true }, CustomAccessibilityAction("Make smaller") { m.resize(-step, -step, touch / 2); true },
                )
            }.pointerInput(m) { detectDragGestures { ch, d -> ch.consume(); m.moveBy(d.x, d.y) } },
        )
        Canvas(Modifier.fillMaxSize()) {
            val (at, s) = spot() ?: return@Canvas
            // a text box keeps its letters' size: only its outline gets wider or narrower
            val shown = if (m.isPicture) s else file.reader.let { r -> Size((n.bounds.right - n.bounds.left) * r.widths[n.page] * r.zoom, (n.bounds.bottom - n.bounds.top) * r.heights[n.page] * r.zoom) }
            m.image?.let { drawImage(it, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()), dstSize = IntSize(shown.width.roundToInt().coerceAtLeast(1), shown.height.roundToInt().coerceAtLeast(1)), filterQuality = FilterQuality.Medium) }
            drawRect(c.accent, at, s, style = Stroke(1.dp.toPx()))
        }
        Box(
            Modifier.over(corner = true).semantics { contentDescription = "Corner of the ${m.thing}. Drag to change its size." }
                .pointerInput(m) { detectDragGestures { ch, d -> ch.consume(); m.resize(d.x, d.y, touch / 2) } },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(LeafTouch.signHandle.dp).background(c.accent, CircleShape).border(2.dp, c.surface, CircleShape)) }
    }
}

/** Takes the tool bar's place while something is being moved. */
@Composable
fun MoveBar(m: MoveState, app: PhoneApp, modifier: Modifier = Modifier) {
    if (!m.active) return
    val c = Leaf.colors
    val ready = !m.keeping && app.busy == null
    Column(modifier.fillMaxWidth().background(c.surface).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Column(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("Drag the ${m.thing} to move it, or its corner to change its ${if (m.isPicture || m.isField) "size" else "width"}.", Leaf.type.caption, c.textMuted, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                if (!m.isField) IconBtn(LeafIcons.RotateLeft, "Turn left", { m.turn(-1) }, enabled = ready)
                if (!m.isField) IconBtn(LeafIcons.RotateRight, "Turn right", { m.turn(1) }, enabled = ready)
                if (!m.isField) IconBtn(LeafIcons.Delete, "Delete the ${m.thing}", { m.delete() }, enabled = ready, tint = c.danger)
            }
            EqualRow {
                LeafButton("Cancel", { m.cancel() }, enabled = ready)
                LeafButton("Done", { m.done() }, primary = true, enabled = ready)
            }
        }
    }
}
