package leaf.phone

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import leaf.pdf.Note
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafMotion
import leaf.ui.theme.LeafPhoneMotion
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTouch
import leaf.ui.theme.LocalReduceMotion
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Signing (F033): draw on a big sideways sheet, then watch the signature shrink, turn upright and settle on the page, where it can be
 * moved and resized before Done writes it as one undo step. Saved, typed and photographed signatures settle the same way.
 */

/** Off, drawing on the sheet, travelling to the page, waiting there for Done or Cancel, or being written into the file. */
enum class SignPhase { Off, Drawing, Moving, Placed, Keeping }

/** Where the signature is on screen: its middle, its width in pixels, and how far it is turned clockwise. */
class SignSpot(val centre: Offset, val width: Float, val turn: Float)

/** One line of ink, smoothed through the midpoints exactly as [PhoneImages.inked] draws it, and grown point by point as the finger moves. */
class InkLine(x: Float, y: Float) {
    val points = arrayListOf(PagePoint(x, y))
    /** Smooth up to [mid]; the last bit to the finger is a straight line that changes with every new point. */
    val path = Path().apply { moveTo(x, y) }
    var mid = Offset(x, y); private set

    fun add(x: Float, y: Float) {
        val last = points.last()
        if (last.x == x && last.y == y) return
        if (points.size > 1) { mid = Offset((last.x + x) / 2, (last.y + y) / 2); path.quadraticTo(last.x, last.y, mid.x, mid.y) }
        points += PagePoint(x, y)
    }
}

/** Everything about the signature on its way to the page. One per open file, so turning the phone keeps the drawing. */
class SignState(private val app: PhoneApp, private val file: OpenFile, private val tools: ToolState) {
    var phase by mutableStateOf(SignPhase.Off); private set
    val active get() = phase != SignPhase.Off

    // ---- the drawing ----
    val lines = mutableStateListOf<InkLine>()
    /** Goes up with every point, so the sheet draws again without copying the line. */
    var inkTick by mutableIntStateOf(0); private set
    /** Asking whether to throw the drawing away. */
    var askThrowAway by mutableStateOf(false)
    /** Making the picture after Confirm. */
    var working by mutableStateOf(false); private set
    private var paperSize = Size.Zero
    var paper: LayoutCoordinates? = null
    var root: LayoutCoordinates? = null

    fun startDrawing() { lines.clear(); rect = null; askThrowAway = false; working = false; paperSize = Size.Zero; phase = SignPhase.Drawing; shown = this }
    fun down(x: Float, y: Float) { lines += InkLine(x, y); inkTick++ }
    fun drawTo(x: Float, y: Float) { lines.lastOrNull()?.add(x, y); inkTick++ }
    fun clear() { lines.clear(); inkTick++ }

    /** Cancel or Back on the sheet: asks first when there is ink on it. */
    fun leaveSheet() { if (working) return; if (lines.isEmpty() || askThrowAway) { if (lines.isEmpty()) throwAway() else askThrowAway = false } else askThrowAway = true }
    fun throwAway() { lines.clear(); askThrowAway = false; phase = SignPhase.Off; shown = null }

    /**
     * The sheet changed size (the phone was turned, or its window changed): the drawing keeps its size and its place on the signing line,
     * and gets smaller only when it would not fit, so turning back and forth never wears it down.
     */
    fun fit(size: Size) {
        val old = paperSize
        paperSize = size
        if (old == Size.Zero || old == size || size.width <= 0f || size.height <= 0f || lines.isEmpty()) return
        val all = lines.flatMap { it.points }
        val l = all.minOf { it.x }; val r = all.maxOf { it.x }; val t = all.minOf { it.y }; val b = all.maxOf { it.y }
        val k = minOf(1f, size.width / maxOf(r - l, 1f), size.height / maxOf(b - t, 1f))
        /** New left or top edge: the wanted place, moved in just enough to stay on the sheet. */
        fun edge(want: Float, length: Float, room: Float) = want.coerceIn(0f, maxOf(0f, room - length))
        val nl = edge((l - old.width / 2) * k + size.width / 2, (r - l) * k, size.width)
        val nt = edge((t - old.height * SIGN_LINE) * k + size.height * SIGN_LINE, (b - t) * k, size.height)
        fun x(p: PagePoint) = (p.x - l) * k + nl
        fun y(p: PagePoint) = (p.y - t) * k + nt
        val moved = lines.map { line -> InkLine(x(line.points[0]), y(line.points[0])).also { n -> line.points.drop(1).forEach { n.add(x(it), y(it)) } } }
        lines.clear(); lines += moved; inkTick++
    }

    /** Confirm: makes the picture, keeps it on this phone, and sends it to the page from exactly where it was drawn. */
    fun confirm(store: PhoneSignatures, penPx: Float) {
        if (working || lines.isEmpty()) return
        working = true
        val strokes = lines.map { it.points.toList() }
        app.scope.launch {
            val ink = withContext(Dispatchers.Default) { PhoneImages.inked(strokes, tools.pen, penPx) }
            if (ink != null) withContext(Dispatchers.IO) { runCatching { store.keep(ink.png) } }
            working = false
            val p = paper; val r = root
            if (ink == null || phase != SignPhase.Drawing || p == null || r == null || !p.isAttached || !r.isAttached) return@launch
            val a = r.localPositionOf(p, Offset(ink.left, ink.top)); val b = r.localPositionOf(p, Offset(ink.left + ink.width, ink.top))
            val centre = r.localPositionOf(p, Offset(ink.left + ink.width / 2, ink.top + ink.height / 2))
            val along = b - a
            send(ink.png, ink.bitmap, SignSpot(centre, along.getDistance(), Math.toDegrees(kotlin.math.atan2(along.y, along.x).toDouble()).toFloat()))
        }
    }

    // ---- on its way, and on the page ----
    var png: ByteArray? = null; private set
    var image: Bitmap? = null; private set
    var aspect = 1f; private set
    private var start by mutableStateOf<SignSpot?>(null)
    /** Goes up with each signature sent, to start its journey. */
    var journey by mutableIntStateOf(0); private set
    var page by mutableIntStateOf(0); private set
    var rect by mutableStateOf<PageRect?>(null); private set
    /** 0 = where it was drawn or chosen, 1 = on the page. */
    val progress = Animatable(0f)
    /** How much of the drawing sheet still shows. */
    val sheet = Animatable(1f)
    /** Height of the Cancel and Done bar, which covers the bottom of the pages. */
    var barPx by mutableIntStateOf(0)

    /** A saved, typed or photographed signature sets off from [from] (null: from the middle of the screen). */
    fun send(png: ByteArray, from: SignSpot?) {
        val b = BitmapFactory.decodeByteArray(png, 0, png.size) ?: run { app.toast = "Leaf could not read that signature."; return }
        val r = file.reader
        send(png, b, from ?: SignSpot(Offset(r.viewportW / 2f, r.viewportH / 2f), r.viewportW * FROM_MIDDLE, 0f))
    }

    private fun send(png: ByteArray, b: Bitmap, from: SignSpot) {
        this.png = png; image = b.also { it.setHasMipMap(true) }; aspect = b.width.toFloat() / b.height
        start = from; rect = null
        phase = SignPhase.Moving; journey++
    }

    /** Runs the journey of the signature just sent; called by the screen, which has the frame clock. */
    suspend fun travel(reduce: Boolean) {
        progress.snapTo(0f); sheet.snapTo(if (lines.isEmpty()) 0f else 1f)
        withFrameNanos { } // the Cancel and Done bar has its height now
        withTimeoutOrNull(SPOT_WAIT_MS) { tools.looking?.join() } // a tap just before Sign may still be finding out what it was on
        land()
        if (reduce) { progress.snapTo(1f); sheet.snapTo(0f) } else kotlinx.coroutines.coroutineScope {
            launch { sheet.animateTo(0f, tween(LeafPhoneMotion.signFade, easing = LeafMotion.standardEasing)) }
            launch { progress.animateTo(1f, tween(LeafPhoneMotion.signSettle, easing = LeafMotion.standardEasing)) }
        }
        lines.clear(); tools.spot = null
        phase = SignPhase.Placed
    }

    /** Where it lands: on the spot the person tapped if that shows, or in the middle of the part of the page they can see; never larger than that part. */
    private fun land() {
        val r = file.reader
        val top = r.top; val bottom = maxOf(top + 1f, r.viewportH - barPx.toFloat()); val right = r.viewportW.toFloat()
        val spot = tools.spot?.takeIf { (p, x, y) -> p < r.pageCount && r.screenOf(p, x, y).let { it.x in 0f..right && it.y in top..bottom } }
        val on = spot?.first ?: r.pageAt(Offset(right / 2, (top + bottom) / 2))?.first ?: r.currentPage
        val a = r.screenOf(on, 0f, 0f); val b = r.screenOf(on, 1f, 1f)
        val pw = b.x - a.x; val ph = b.y - a.y
        val seenL = maxOf(a.x, 0f); val seenR = minOf(b.x, right); val seenT = maxOf(a.y, top); val seenB = minOf(b.y, bottom)
        val sees = seenR > seenL && seenB > seenT
        val seenW = if (sees) seenR - seenL else pw; val seenH = if (sees) seenB - seenT else ph
        val w = minOf(LAND_WIDTH * pw, seenW * LAND_SEEN_W, seenH * LAND_SEEN_H * aspect); val h = w / aspect
        val c = spot?.let { r.screenOf(on, it.second, it.third) } ?: if (sees) Offset((seenL + seenR) / 2, (seenT + seenB) / 2) else (a + b) / 2f
        page = on
        rect = kept((c.x - a.x - w / 2) / pw, (c.y - a.y - h / 2) / ph, w / pw, h / ph)
    }

    private fun kept(left: Float, top: Float, w: Float, h: Float): PageRect {
        val l = left.coerceIn(0f, maxOf(0f, 1f - w)); val t = top.coerceIn(0f, maxOf(0f, 1f - h))
        return PageRect(l, t, l + w, t + h)
    }

    /** Where the signature shows now. On the page this follows scrolling and zoom, by the same sum as at the end of the journey. */
    fun spotNow(): SignSpot? {
        val s = start; val p = progress.value
        val r = file.reader
        val end = rect?.let { SignSpot(r.screenOf(page, (it.left + it.right) / 2, (it.top + it.bottom) / 2), (it.right - it.left) * r.widths[page] * r.zoom, 0f) }
        if (end == null || s == null) return s ?: end
        if (p >= 1f) return end
        return SignSpot(s.centre + (end.centre - s.centre) * p, s.width * (end.width / s.width).pow(p), s.turn * (1f - p))
    }

    fun moveBy(dx: Float, dy: Float) {
        val q = rect ?: return; val r = file.reader
        rect = kept(q.left + dx / (r.widths[page] * r.zoom), q.top + dy / (r.heights[page] * r.zoom), q.right - q.left, q.bottom - q.top)
    }

    /** Changes the width by [dx] pixels on screen, keeping its shape and its top left corner, between [minPx] wide and the page's edges. */
    fun widen(dx: Float, minPx: Float) {
        val q = rect ?: return; val r = file.reader
        val pw = r.widths[page] * r.zoom; val ph = r.heights[page] * r.zoom
        val most = minOf((1f - q.left) * pw, (1f - q.top) * ph * aspect)
        val w = ((q.right - q.left) * pw + dx).coerceIn(minOf(minPx, most), most)
        rect = PageRect(q.left, q.top, q.left + w / pw, q.top + w / aspect / ph)
    }

    /** Cancel on the page: nothing is added. The signature itself stays under Saved. */
    fun cancel() { if (phase != SignPhase.Placed) return; close(); app.toast = "Not added. Your signature is still under Saved." }

    /** Done: writes it as one undo step. The picture on screen stays until the page behind it shows the signature, so nothing blinks. */
    fun done() {
        val q = rect ?: return; val data = png ?: return
        if (phase != SignPhase.Placed || app.busy != null) return
        phase = SignPhase.Keeping
        var added = false
        val note = Note.Picture(page, q, data, "Signature")
        app.edit("Adding your signature", { it.addNotes(listOf(note)) }, after = { added = true })
        app.scope.launch {
            snapshotFlow { app.busy }.first { it == null }
            if (!added) { phase = SignPhase.Placed; return@launch } // the problem is shown; the signature is not lost
            withTimeoutOrNull(REDRAW_WAIT_MS) { snapshotFlow { file.reader.drawn; file.reader.upToDate(page) }.first { it } }
            close()
            app.toast = "Signature added. Undo takes it off."
        }
    }

    private fun close() { phase = SignPhase.Off; shown = null; image = null; png = null; rect = null; start = null; lines.clear() }

    companion object {
        /** The signature being drawn or placed now, for the tests. */
        internal var shown: SignState? = null; private set
        /** The longest a signature waits to learn where the person tapped. */
        private const val SPOT_WAIT_MS = 1000L
        /** The usual width on the page, and the most of the visible part it may take. */
        private const val LAND_WIDTH = 0.3f
        private const val LAND_SEEN_W = 0.7f
        private const val LAND_SEEN_H = 0.4f
        private const val FROM_MIDDLE = 0.6f
        private const val REDRAW_WAIT_MS = 3_000L
    }
}

/** Lays its content out for the screen's long side and turns it a quarter clockwise, when [on]: the phone itself is never told to rotate. */
private fun Modifier.sideways(on: Boolean) = if (!on) this else layout { m, c ->
    val p = m.measure(Constraints.fixed(c.maxHeight, c.maxWidth))
    layout(c.maxWidth, c.maxHeight) { p.placeWithLayer((c.maxWidth - p.width) / 2, (c.maxHeight - p.height) / 2) { rotationZ = 90f } }
}

/** The full-screen signing sheet, and its fade while the signature leaves it. */
@Composable
fun SignSheet(sign: SignState, tools: ToolState) {
    val drawing = sign.phase == SignPhase.Drawing
    if (!drawing && !(sign.phase == SignPhase.Moving && sign.lines.isNotEmpty())) return
    val c = Leaf.colors
    val ctx = LocalContext.current
    val store = androidx.compose.runtime.remember { PhoneSignatures(ctx) }
    val reduce = LocalReduceMotion.current
    val pen = with(LocalDensity.current) { LeafTouch.signPen.dp.toPx() }
    BackHandler { if (drawing) sign.leaveSheet() }
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { alpha = if (sign.rect == null) 1f else sign.sheet.value }.background(c.bg)
            .semantics { paneTitle = "Draw your signature"; isTraversalGroup = true }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } } // nothing reaches the pages behind
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.fillMaxSize().sideways(maxHeight > maxWidth).padding(LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt(
                    if (sign.askThrowAway) "Throw away this drawing?" else "Sign on the line with your finger", Leaf.type.heading, maxLines = 2,
                    modifier = Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                )
                if (sign.askThrowAway) {
                    LeafButton("Throw away", { sign.throwAway() }, danger = true)
                    LeafButton("Keep drawing", { sign.askThrowAway = false }, primary = true)
                } else {
                    LeafButton("Clear", { sign.clear() }, enabled = drawing && sign.lines.isNotEmpty() && !sign.working)
                    LeafButton("Cancel", { sign.leaveSheet() }, enabled = drawing && !sign.working)
                    LeafButton("Confirm", { sign.confirm(store, pen) }, primary = true, enabled = sign.lines.isNotEmpty() && !sign.working)
                }
            }
            val shape = RoundedCornerShape(LeafRadius.lg.dp)
            val ink = Color(0xFF000000.toInt() or tools.pen)
            Canvas(
                Modifier.weight(1f).fillMaxWidth().background(c.page, shape).border(1.dp, c.borderInput, shape)
                    .systemGestureExclusion() // a stroke near the edge is ink, not Android's Back
                    .onGloballyPositioned { sign.paper = it }.onSizeChanged { sign.fit(Size(it.width.toFloat(), it.height.toFloat())) }
                    .semantics { contentDescription = "Signing area. Draw your signature here with one finger. To sign without drawing, cancel and choose Type." }
                    .pointerInput(sign) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            if (sign.phase != SignPhase.Drawing || sign.working || sign.askThrowAway) return@awaitEachGesture
                            sign.down(down.position.x, down.position.y); down.consume()
                            while (true) {
                                val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                // every point Android measured between two frames, not only the last, so fast curves stay round
                                ch.historical.forEach { sign.drawTo(it.position.x, it.position.y) }
                                sign.drawTo(ch.position.x, ch.position.y)
                                ch.consume()
                                if (!ch.pressed) break
                            }
                        }
                    },
            ) {
                val y = size.height * SIGN_LINE
                drawLine(c.pageTextMuted, Offset(size.width * SIGN_LINE_EDGE, y), Offset(size.width * (1 - SIGN_LINE_EDGE), y), 1.dp.toPx())
                @Suppress("UNUSED_VARIABLE") val tick = sign.inkTick
                if (sign.phase == SignPhase.Drawing || (reduce && sign.rect == null)) for (l in sign.lines) { // afterwards the travelling picture is the ink
                    val st = Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val end = l.points.last().let { Offset(it.x, it.y) }
                    if (l.points.size > 2) drawPath(l.path, ink, style = st)
                    drawLine(ink, l.mid, end, pen, StrokeCap.Round)
                }
            }
        }
    }
}

/** Starts each journey and draws the signature while it travels and while it waits on the page. */
@Composable
fun SignPicture(sign: SignState) {
    if (sign.image == null || sign.phase == SignPhase.Off || sign.phase == SignPhase.Drawing) return
    if (LocalReduceMotion.current && sign.rect == null) return // with animations off it is first seen in its place
    val paint = androidx.compose.runtime.remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    Canvas(Modifier.fillMaxSize()) {
        val b = sign.image ?: return@Canvas
        val s = sign.spotNow() ?: return@Canvas
        val h = s.width / sign.aspect
        // whole and part pixels both, so it never steps
        drawIntoCanvas { k ->
            val n = k.nativeCanvas
            n.save(); n.translate(s.centre.x, s.centre.y); n.rotate(s.turn)
            n.drawBitmap(b, null, RectF(-s.width / 2, -h / 2, s.width / 2, h / 2), paint)
            n.restore()
        }
    }
}

@Composable
fun SignJourney(sign: SignState) {
    val reduce = LocalReduceMotion.current
    LaunchedEffect(sign.journey) { if (sign.phase == SignPhase.Moving) sign.travel(reduce) }
    BackHandler(sign.phase == SignPhase.Moving || sign.phase == SignPhase.Keeping) { }
    BackHandler(sign.phase == SignPhase.Placed) { sign.cancel() }
    // while the signature is drawn and placed the screen stays the way it is held now: turning the phone to write must not spin the picture
    val activity = LocalContext.current as? Activity
    if (sign.active) DisposableEffect(activity) {
        val before = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        onDispose { activity?.requestedOrientation = before }
    }
    // no touches get through while it travels
    if (sign.phase == SignPhase.Moving) Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
}

/** The frame and corner of the signature waiting on the page: drag it, or drag the corner. Fingers elsewhere still scroll and zoom. */
@Composable
fun SignHandles(sign: SignState) {
    if (sign.phase != SignPhase.Placed) return
    val c = Leaf.colors
    val density = LocalDensity.current
    val touch = with(density) { LeafTouch.target.dp.toPx() }
    val step = with(density) { LeafSpace.s5.dp.toPx() }
    val shown = androidx.compose.runtime.remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(LeafPhoneMotion.screen)) }
    Box(Modifier.fillMaxSize()) {
        /** A box over the signature's middle or corner, at least a finger wide; placed while laying out, so it follows scrolling at once. */
        fun Modifier.over(corner: Boolean) = layout { m, _ ->
            val s = sign.spotNow()
            val w = s?.width ?: 0f; val h = w / sign.aspect
            val size = if (corner) IntSize(touch.roundToInt(), touch.roundToInt()) else IntSize(maxOf(w, touch).roundToInt(), maxOf(h, touch).roundToInt())
            val p = m.measure(Constraints.fixed(size.width, size.height))
            val mid = (s?.centre ?: Offset.Zero) + if (corner) Offset(w / 2, h / 2) else Offset.Zero
            layout(size.width, size.height) { p.place(IntOffset((mid.x - size.width / 2f).roundToInt(), (mid.y - size.height / 2f).roundToInt())) }
        }
        Box(
            Modifier.over(corner = false)
                .semantics {
                    contentDescription = "Your signature on page ${sign.page + 1}. Drag to move it."
                    customActions = listOf(
                        CustomAccessibilityAction("Move up") { sign.moveBy(0f, -step); true }, CustomAccessibilityAction("Move down") { sign.moveBy(0f, step); true },
                        CustomAccessibilityAction("Move left") { sign.moveBy(-step, 0f); true }, CustomAccessibilityAction("Move right") { sign.moveBy(step, 0f); true },
                        CustomAccessibilityAction("Make bigger") { sign.widen(step, touch / 2); true }, CustomAccessibilityAction("Make smaller") { sign.widen(-step, touch / 2); true },
                    )
                }
                .pointerInput(sign) { detectDragGestures { ch, d -> ch.consume(); sign.moveBy(d.x, d.y) } },
        )
        Canvas(Modifier.fillMaxSize()) {
            val s = sign.spotNow() ?: return@Canvas
            val h = s.width / sign.aspect
            drawRect(c.accent, Offset(s.centre.x - s.width / 2, s.centre.y - h / 2), Size(s.width, h), alpha = shown.value, style = Stroke(1.dp.toPx()))
        }
        Box(
            Modifier.over(corner = true).graphicsLayer { alpha = shown.value }
                .semantics { contentDescription = "Corner of your signature. Drag to make it bigger or smaller." }
                .pointerInput(sign) { detectDragGestures { ch, d -> ch.consume(); sign.widen((d.x + d.y * sign.aspect) / 2, touch / 2) } },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(LeafTouch.signHandle.dp).background(c.accent, CircleShape).border(2.dp, c.surface, CircleShape)) }
    }
}

/** Takes the tool bar's place while the signature is placed: what to do, Cancel and Done. */
@Composable
fun SignBar(sign: SignState, app: PhoneApp, modifier: Modifier = Modifier) {
    if (!sign.active) return
    val c = Leaf.colors
    // behind the drawing sheet it is there only to be measured: a screen reader must not find its buttons
    val hidden = if (sign.phase == SignPhase.Drawing) Modifier.clearAndSetSemantics { } else Modifier
    Column(modifier.fillMaxWidth().then(hidden).background(c.surface).onSizeChanged { sign.barPx = it.height }.navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Column(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Drag your signature to move it, or its corner to change its size.", Leaf.type.caption, c.textMuted, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            val ready = sign.phase == SignPhase.Placed && app.busy == null
            EqualRow {
                LeafButton("Cancel", { sign.cancel() }, enabled = ready)
                LeafButton("Done", { sign.done() }, primary = true, enabled = ready)
            }
        }
    }
}

/** Where a picture shown in a sheet is on the reader's screen, so its journey starts from there. */
class SignFrom { var at: LayoutCoordinates? = null }

fun SignState.fromSheet(from: SignFrom, aspect: Float): SignSpot? {
    val a = from.at?.takeIf { it.isAttached } ?: return null
    val r = root?.takeIf { it.isAttached } ?: return null
    val p = a.positionOnScreen() - r.positionOnScreen()
    return SignSpot(p + Offset(a.size.width / 2f, a.size.height / 2f), minOf(a.size.width.toFloat(), a.size.height * aspect), 0f)
}

/** The signing line: how far down the sheet, and how far in from its sides. */
private const val SIGN_LINE = 0.72f
private const val SIGN_LINE_EDGE = 0.06f
