package leaf.pdf

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Thins a freehand stroke: drops points that lie within [tolerancePt] points of the straight line between the points kept
 * (Ramer-Douglas-Peucker). A page is [pageW] x [pageH] points, so the tolerance means the same sideways and up and down.
 * Fewer points make a smaller file and a smoother line; the first and last point always stay.
 */
fun simplifyStroke(points: List<PagePoint>, pageW: Float, pageH: Float, tolerancePt: Float = 0.5f): List<PagePoint> {
    if (points.size < 3) return points
    val keep = BooleanArray(points.size)
    keep[0] = true; keep[points.size - 1] = true
    fun px(p: PagePoint) = p.x * pageW
    fun py(p: PagePoint) = p.y * pageH
    // An explicit stack instead of recursion: a long stroke is thousands of points.
    val stack = ArrayDeque<IntArray>()
    stack.addLast(intArrayOf(0, points.size - 1))
    while (stack.isNotEmpty()) {
        val (a, b) = stack.removeLast()
        if (b <= a + 1) continue
        val ax = px(points[a]); val ay = py(points[a]); val bx = px(points[b]); val by = py(points[b])
        val len = hypot(bx - ax, by - ay)
        var far = -1; var farD = tolerancePt
        for (i in a + 1 until b) {
            val x = px(points[i]); val y = py(points[i])
            val d = if (len < 1e-6f) hypot(x - ax, y - ay) else abs((bx - ax) * (ay - y) - (ax - x) * (by - ay)) / len
            if (d > farD) { farD = d; far = i }
        }
        if (far >= 0) { keep[far] = true; stack.addLast(intArrayOf(a, far)); stack.addLast(intArrayOf(far, b)) }
    }
    return points.filterIndexed { i, _ -> keep[i] }
}

/**
 * Where the end of a shape goes when Shift is held: a line or arrow snaps to the nearest 45 degrees, a rectangle becomes a square and an
 * ellipse a circle. [from] is where the drag started, [to] where the pointer is; the result stays inside the page. Sizes are measured in
 * points, so a "square" is square on paper, not just in page fractions.
 */
fun constrainShape(kind: ShapeKind, from: PagePoint, to: PagePoint, pageW: Float, pageH: Float): PagePoint {
    val dx = (to.x - from.x) * pageW
    val dy = (to.y - from.y) * pageH
    var nx: Float; var ny: Float
    when (kind) {
        ShapeKind.Line, ShapeKind.Arrow -> {
            val len = hypot(dx, dy)
            val step = (Math.PI / 4).toFloat()
            val ang = (atan2(dy, dx) / step).roundToInt() * step
            nx = len * cos(ang); ny = len * sin(ang)
        }
        ShapeKind.Rectangle, ShapeKind.Ellipse -> {
            val side = max(abs(dx), abs(dy))
            nx = if (dx < 0) -side else side; ny = if (dy < 0) -side else side
        }
    }
    // Keep the end inside the page: shrink both sides together so the shape keeps its proportions.
    val maxX = if (nx >= 0) (1f - from.x) * pageW else from.x * pageW
    val maxY = if (ny >= 0) (1f - from.y) * pageH else from.y * pageH
    val k = min(1f, min(if (abs(nx) > 1e-6f) maxX / abs(nx) else 1f, if (abs(ny) > 1e-6f) maxY / abs(ny) else 1f))
    nx *= k; ny *= k
    return PagePoint((from.x + nx / pageW).coerceIn(0f, 1f), (from.y + ny / pageH).coerceIn(0f, 1f))
}

/** Words for a pen thickness in points, as the panel shows them next to the slider. */
fun thicknessName(widthPt: Float): String = when { widthPt <= 2f -> "Thin"; widthPt <= 5f -> "Medium"; else -> "Thick" }

/** A light version of [rgb] (a quarter of it, the rest white) for the inside of a filled shape. Both the file writer and the screen use it. */
fun lightTint(rgb: Int): Int {
    fun mix(c: Int) = (c * 0.25f + 255 * 0.75f).toInt().coerceIn(0, 255)
    return (mix((rgb shr 16) and 255) shl 16) or (mix((rgb shr 8) and 255) shl 8) or mix(rgb and 255)
}
