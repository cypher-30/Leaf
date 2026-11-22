package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/** One notch of the mouse wheel moves the pages this far, as in Chrome (100 px at 100% scale). */
private const val WHEEL_STEP_DP = 100f
/** How quickly a wheel glide settles: most of it is done in about three times this (about 200 ms), slowing down at the end. */
private const val GLIDE_MS = 65f
/** Autoscroll: no movement this close to where the wheel was pressed, then faster the further the pointer goes. */
private const val AUTO_STILL_DP = 12f
private const val AUTO_SPEED_PER_DP = 9f   // dp per second for each dp past the still zone
private const val AUTO_MAX_DP_PER_S = 7000f
/** Holding the wheel and moving this far before letting go means "scroll while held": letting go stops it. */
private const val AUTO_HOLD_DP = 16f

/**
 * Wheel and middle-button scrolling for the reader, like a web browser:
 * - each wheel notch glides the pages 100 dp instead of jumping, and quick notches add up into one longer glide;
 *   with Reduce motion on, every notch moves at once;
 * - pressing the wheel starts autoscroll: a mark appears where it was pressed and the pages run towards the pointer,
 *   faster the further it is; any click, the wheel, or Esc stops it. Held down and dragged, it stops when let go.
 */
class ReaderScroller {
    internal var pendingY = 0f
    var anchor by mutableStateOf<Offset?>(null)
        internal set
    internal var pointer = Offset.Zero
    internal var pressedAt = Offset.Zero
    internal var held = false
    internal val wake = Channel<Unit>(Channel.CONFLATED)
    fun stopAuto() { anchor = null; held = false }
}

@Composable
fun rememberReaderScroller(list: LazyListState, horizontal: ScrollState, reduceMotion: Boolean, onEsc: ((() -> Unit)?) -> Unit): ReaderScroller {
    val s = remember { ReaderScroller() }
    val density = LocalDensity.current.density
    LaunchedEffect(list, horizontal) {
        for (signal in s.wake) {
            var last = 0L
            while (s.pendingY != 0f || s.anchor != null) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val dt = if (last == 0L) 16f else ((now - last) / 1e6f).coerceIn(1f, 50f)
                last = now
                var dy = 0f; var dx = 0f
                if (s.pendingY != 0f) {
                    var step = if (reduceMotion) s.pendingY else s.pendingY * (1f - exp(-dt / GLIDE_MS))
                    if (abs(s.pendingY - step) < 0.5f) step = s.pendingY
                    s.pendingY -= step; dy += step
                }
                s.anchor?.let { a ->
                    fun speed(d: Float): Float {
                        val past = abs(d) / density - AUTO_STILL_DP
                        return if (past <= 0f) 0f else sign(d) * (past * AUTO_SPEED_PER_DP).coerceAtMost(AUTO_MAX_DP_PER_S) * density
                    }
                    val off = s.pointer - a
                    dy += speed(off.y) * dt / 1000f; dx += speed(off.x) * dt / 1000f
                }
                if (dy != 0f) { val used = list.scrollBy(dy); if (used == 0f) s.pendingY = 0f } // at the top or the end: stop gliding
                if (dx != 0f && horizontal.maxValue > 0) horizontal.scrollBy(dx)
            }
        }
    }
    // Esc anywhere in the window stops autoscroll: the window's key handler asks AppState.stopAutoScroll first
    val active = s.anchor != null
    DisposableEffect(active) {
        onEsc(if (active) s::stopAuto else null)
        onDispose { onEsc(null) }
    }
    return s
}

/** The reader's wheel and middle-button handling (see [ReaderScroller]). Ctrl+wheel stays zoom and Shift+wheel stays sideways. */
fun Modifier.readerScrolling(s: ReaderScroller): Modifier = pointerInput(s) {
    val step = WHEEL_STEP_DP * density
    val holdPx = AUTO_HOLD_DP * density
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val pos = e.changes.firstOrNull()?.position ?: continue
            when (e.type) {
                PointerEventType.Scroll -> {
                    if (e.keyboardModifiers.isCtrlPressed || e.keyboardModifiers.isShiftPressed) continue
                    if (s.anchor != null) { s.stopAuto(); e.changes.forEach { it.consume() }; continue }
                    val notches = e.changes.first().scrollDelta.y
                    if (notches == 0f) continue
                    s.pendingY += notches * step // touchpads send small fractions of a notch: they add up the same way
                    e.changes.forEach { it.consume() }
                    s.wake.trySend(Unit)
                }
                PointerEventType.Press -> {
                    if (s.anchor != null) { s.stopAuto(); e.changes.forEach { it.consume() } }
                    else if (e.buttons.isTertiaryPressed) {
                        s.anchor = pos; s.pointer = pos; s.pressedAt = pos; s.held = true; s.pendingY = 0f
                        e.changes.forEach { it.consume() }
                        s.wake.trySend(Unit)
                    }
                }
                PointerEventType.Release -> if (s.anchor != null && s.held && !e.buttons.isTertiaryPressed) {
                    s.held = false
                    if ((pos - s.pressedAt).getDistance() > holdPx) s.stopAuto() // held and dragged: letting go stops
                    e.changes.forEach { it.consume() }
                }
                PointerEventType.Move -> if (s.anchor != null) s.pointer = pos
                else -> {}
            }
        }
    }
}

/** The four-way arrow pointer while autoscroll runs. */
fun Modifier.autoScrollPointer(s: ReaderScroller): Modifier =
    if (s.anchor == null) this else pointerHoverIcon(PointerIcon(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR)))

/** The mark where the wheel was pressed: a small round badge with up and down arrows. */
@Composable
fun BoxScope.AutoScrollMark(s: ReaderScroller) {
    val a = s.anchor ?: return
    val c = Leaf.colors
    val sizeDp = LeafSpace.s8
    val half = with(LocalDensity.current) { (sizeDp / 2).dp.roundToPx() }
    Box(
        Modifier.align(Alignment.TopStart).offset { IntOffset(a.x.toInt() - half, a.y.toInt() - half) }.size(sizeDp.dp)
            .background(c.surface, CircleShape).border(1.dp, c.borderInput, CircleShape)
            .semantics { contentDescription = "Scrolling by itself: move the mouse up or down; click or press Esc to stop" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(LeafSpace.s5.dp)) {
            val w = size.width; val h = size.height
            val up = Path().apply { moveTo(w / 2, 0f); lineTo(w * 0.8f, h * 0.32f); lineTo(w * 0.2f, h * 0.32f); close() }
            val down = Path().apply { moveTo(w / 2, h); lineTo(w * 0.8f, h * 0.68f); lineTo(w * 0.2f, h * 0.68f); close() }
            drawPath(up, c.text); drawPath(down, c.text)
            drawCircle(c.text, radius = w * 0.08f)
        }
    }
}
