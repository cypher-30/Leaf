import leaf.pdf.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShapeMathTest {
    private fun p(x: Float, y: Float) = PagePoint(x, y)
    private fun near(a: Float, b: Float, tol: Float = 0.0005f) = abs(a - b) < tol

    @Test fun aStraightRunOfPointsBecomesTwo() {
        val pts = (0..50).map { p(it / 100f, 0.5f) }
        val s = simplifyStroke(pts, 600f, 800f)
        assertEquals(2, s.size)
        assertTrue(near(s.first().x, 0f) && near(s.last().x, 0.5f))
    }

    @Test fun aCornerIsKept() {
        val pts = (0..20).map { p(it / 100f, 0.2f) } + (1..20).map { p(0.2f, 0.2f + it / 100f) }
        val s = simplifyStroke(pts, 600f, 800f)
        assertEquals(3, s.size, "start, corner, end")
        assertTrue(near(s[1].x, 0.2f) && near(s[1].y, 0.2f))
    }

    @Test fun ashortStrokeAndAnEmptyOneAreLeftAlone() {
        assertEquals(0, simplifyStroke(emptyList(), 600f, 800f).size)
        assertEquals(2, simplifyStroke(listOf(p(0f, 0f), p(1f, 1f)), 600f, 800f).size)
    }

    @Test fun aLongNoisyStrokeKeepsItsShapeAndGetsMuchSmaller() {
        val pts = (0..2000).map { val t = it / 2000f; p(t, 0.5f + 0.1f * kotlin.math.sin(t * 12f)) }
        val s = simplifyStroke(pts, 600f, 800f)
        assertTrue(s.size in 10..300, "kept ${s.size}")
        assertTrue(near(s.first().x, 0f) && near(s.last().x, 1f))
    }

    @Test fun shiftSnapsALineToFortyFiveDegrees() {
        // A page 600 x 800 points; drag a little off horizontal, then a little off diagonal.
        val h = constrainShape(ShapeKind.Line, p(0.2f, 0.5f), p(0.6f, 0.52f), 600f, 800f)
        assertTrue(near(h.y, 0.5f), "level, was ${h.y}")
        val d = constrainShape(ShapeKind.Arrow, p(0.2f, 0.2f), p(0.5f, 0.3f), 600f, 800f)
        val dx = (d.x - 0.2f) * 600f; val dy = (d.y - 0.2f) * 800f
        assertTrue(abs(abs(dx) - abs(dy)) < 0.5f, "diagonal: $dx $dy")
        val v = constrainShape(ShapeKind.Line, p(0.5f, 0.2f), p(0.51f, 0.6f), 600f, 800f)
        assertTrue(near(v.x, 0.5f), "upright, was ${v.x}")
    }

    @Test fun shiftMakesASquareOnPaperNotInFractions() {
        val e = constrainShape(ShapeKind.Rectangle, p(0.1f, 0.1f), p(0.5f, 0.2f), 600f, 800f)
        val w = (e.x - 0.1f) * 600f; val h = (e.y - 0.1f) * 800f
        assertTrue(abs(w - h) < 0.5f, "square: $w x $h")
        val c = constrainShape(ShapeKind.Ellipse, p(0.5f, 0.5f), p(0.3f, 0.45f), 600f, 800f)
        assertTrue(abs(abs((c.x - 0.5f) * 600f) - abs((c.y - 0.5f) * 800f)) < 0.5f, "circle going up and left")
        assertTrue(c.x < 0.5f && c.y < 0.5f)
    }

    @Test fun aConstrainedShapeStaysOnThePage() {
        val e = constrainShape(ShapeKind.Rectangle, p(0.9f, 0.1f), p(0.99f, 0.5f), 600f, 800f)
        assertTrue(e.x in 0f..1f && e.y in 0f..1f)
        val w = (e.x - 0.9f) * 600f; val h = (e.y - 0.1f) * 800f
        assertTrue(abs(w - h) < 0.5f, "still square: $w x $h")
        val l = constrainShape(ShapeKind.Line, p(0.5f, 0.5f), p(2f, 0.5f), 600f, 800f)
        assertTrue(l.x <= 1f)
    }

    @Test fun thicknessHasPlainNames() {
        assertEquals("Thin", thicknessName(1f)); assertEquals("Medium", thicknessName(3f)); assertEquals("Thick", thicknessName(8f))
        assertTrue(hypot(3f, 4f) == 5f)
    }
}
