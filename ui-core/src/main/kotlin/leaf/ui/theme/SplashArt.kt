package leaf.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.sqrt

// The Leaf splash, shared by the Windows and phone apps (the phone build copies this file, like Tokens.kt).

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

/** The logo at one moment of the splash ([f] from [splashFrame]), drawn to fill [modifier]'s square. */
@Composable
fun SplashMark(f: SplashFrame, accent: Color, leafColor: Color, modifier: Modifier) {
    val page = remember { PathParser().parsePathString(PAGE).toPath() }
    val leaf = remember { PathParser().parsePathString(LEAF).toPath() }
    Canvas(modifier) {
        val u = size.width / 64f
        withTransform({ scale(u, u, Offset.Zero) }) {
            withTransform({ scale(f.pageScale, f.pageScale, Offset(33f, 32f)) }) {
                drawPath(page, accent, alpha = f.pageAlpha)
                if (f.flapAlpha > 0f) {
                    val pts = foldedFlap(f.fold)
                    val flap = Path().apply { moveTo(pts[0].first, pts[0].second); lineTo(pts[1].first, pts[1].second); lineTo(pts[2].first, pts[2].second); close() }
                    drawPath(flap, if (f.fold >= 0f) accent else leafColor, alpha = f.flapAlpha * f.pageAlpha)
                }
                if (f.leafAlpha > 0f) withTransform({ scale(f.leafScale, f.leafScale, Offset(46f, 16f)) }) { drawPath(leaf, leafColor, alpha = f.leafAlpha) }
                if (f.rib > 0f) drawLine(accent, Offset(39f, 9f), Offset(39f + 14f * f.rib, 9f + 14f * f.rib), strokeWidth = 1.6f, cap = StrokeCap.Round)
            }
        }
    }
}
