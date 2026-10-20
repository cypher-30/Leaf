package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import leaf.ui.components.Txt
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafMotion
import kotlin.math.sqrt

/** Where every part of the splash is at time t (milliseconds). Plain numbers, so the sequence can be tested without a window. */
class SplashFrame(
    val pageAlpha: Float, val pageScale: Float,
    /** Fold of the corner flap: 1 = flat, -1 = folded over; the flap changes colour at 0. */
    val fold: Float,
    val flapAlpha: Float, val leafAlpha: Float, val leafScale: Float,
    /** How much of the midrib is drawn, 0..1. */
    val rib: Float, val wordAlpha: Float, val wordRise: Float,
    val outAlpha: Float, val outScale: Float,
)

private fun bez(x1: Float, y1: Float, x2: Float, y2: Float): (Float) -> Float = { x ->
    if (x <= 0f) 0f else if (x >= 1f) 1f else {
        var lo = 0f; var hi = 1f; var t = .5f
        repeat(24) { t = (lo + hi) / 2; val cx = 3 * (1 - t) * (1 - t) * t * x1 + 3 * (1 - t) * t * t * x2 + t * t * t; if (cx < x) lo = t else hi = t }
        3 * (1 - t) * (1 - t) * t * y1 + 3 * (1 - t) * t * t * y2 + t * t * t
    }
}
private val decelerate = bez(0.2f, 0f, 0f, 1f)
private val standard = bez(0.4f, 0f, 0.2f, 1f)
private val accelerate = bez(0.3f, 0f, 1f, 1f)

/**
 * The timing table from the Claude Design Brand page (2e): page grows in 0-400, corner folds 350-750, flap becomes the leaf 700-950,
 * midrib draws 900-1150, wordmark rises 1000-1400, hold, hand-off fade 1550-1750. With reduced motion: the finished logo fades in
 * (200 ms), holds, fades out (1100-1300); nothing scales, folds or moves.
 */
fun splashFrame(t: Float, reduce: Boolean): SplashFrame {
    fun p(a: Float, d: Float) = ((t - a) / d).coerceIn(0f, 1f)
    return if (reduce) {
        val f = decelerate(p(0f, 200f))
        SplashFrame(f, 1f, -1f, 0f, f, 1f, 1f, f, 0f, 1f - accelerate(p(1100f, 200f)), 1f)
    } else {
        val a = decelerate(p(0f, 400f))
        val m = decelerate(p(700f, 250f))
        val w = decelerate(p(1000f, 400f))
        val o = accelerate(p(1550f, 200f))
        SplashFrame(a, 0.9f + 0.1f * a, 1f - 2f * standard(p(350f, 400f)), 1f - m, m, 0.85f + 0.15f * m, decelerate(p(900f, 250f)), w, 8f * (1f - w), 1f - o, 1f + 0.04f * o)
    }
}

fun splashDurationMs(reduce: Boolean) = if (reduce) LeafMotion.splashReduced else LeafMotion.splash

private const val PAGE = "M16 8H38L54 24V52Q54 56 50 56H16Q12 56 12 52V12Q12 8 16 8Z"
private const val LEAF = "M38 8C36 19 43 26 54 24C51 15 45 9 38 8Z"

/** The corner triangle (38,8)(54,8)(54,24) reflected across the fold diagonal by [s] (1 = flat, -1 = folded over). */
fun foldedFlap(s: Float): List<Pair<Float, Float>> {
    val ax = 38f; val ay = 8f; val r = 1f / sqrt(2f)
    return listOf(38f to 8f, 54f to 8f, 54f to 24f).map { (x, y) ->
        val dx = x - ax; val dy = y - ay; val dot = (dx + dy) * r; val lx = dot * r; val ly = dot * r
        (ax + lx + s * (dx - lx)) to (ay + ly + s * (dy - ly))
    }
}

/** The logo and the word "leaf" at one moment of the splash; fills its parent with the background colour. */
@Composable
fun SplashScene(t: Float, reduce: Boolean, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val f = splashFrame(t, reduce)
    val page = remember { PathParser().parsePathString(PAGE).toPath() }
    val leaf = remember { PathParser().parsePathString(LEAF).toPath() }
    Box(
        modifier.fillMaxSize().graphicsLayer { alpha = f.outAlpha; scaleX = f.outScale; scaleY = f.outScale }.background(c.bg),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(144.dp)) {
                val u = size.width / 64f
                withTransform({ scale(u, u, Offset.Zero) }) {
                    withTransform({ scale(f.pageScale, f.pageScale, Offset(33f, 32f)) }) {
                        drawPath(page, c.accent, alpha = f.pageAlpha)
                        if (f.flapAlpha > 0f) {
                            val pts = foldedFlap(f.fold)
                            val flap = Path().apply { moveTo(pts[0].first, pts[0].second); lineTo(pts[1].first, pts[1].second); lineTo(pts[2].first, pts[2].second); close() }
                            drawPath(flap, if (f.fold >= 0f) c.accent else c.leaf, alpha = f.flapAlpha * f.pageAlpha)
                        }
                        if (f.leafAlpha > 0f) withTransform({ scale(f.leafScale, f.leafScale, Offset(46f, 16f)) }) { drawPath(leaf, c.leaf, alpha = f.leafAlpha) }
                        if (f.rib > 0f) drawLine(c.accent, Offset(39f, 9f), Offset(39f + 14f * f.rib, 9f + 14f * f.rib), strokeWidth = 1.6f, cap = StrokeCap.Round)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Txt(
                "leaf", Leaf.type.heading.copy(fontSize = 56.sp, lineHeight = 56.sp, letterSpacing = (-1.68).sp),
                modifier = Modifier.graphicsLayer { alpha = f.wordAlpha; translationY = f.wordRise.dp.toPx() },
            )
        }
    }
}

/** Plays the splash once over whatever is underneath, then calls [onDone]. It takes no clicks or keys, so the app stays usable. */
@Composable
fun Splash(reduce: Boolean, onDone: () -> Unit) {
    var t by remember { mutableStateOf(0f) }
    val total = splashDurationMs(reduce).toFloat()
    LaunchedEffect(reduce) {
        val start = withFrameNanos { it }
        while (true) {
            t = (withFrameNanos { it } - start) / 1_000_000f
            if (t >= total) break
        }
        onDone()
    }
    if (t < total) SplashScene(t, reduce)
}
