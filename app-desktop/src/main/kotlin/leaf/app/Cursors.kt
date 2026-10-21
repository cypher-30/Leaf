package leaf.app

import androidx.compose.ui.input.pointer.PointerIcon
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Point
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.image.BufferedImage

/**
 * The pointers over the page while a drawing, placing or text tool is active. The system crosshair and text cursor are thin and invert
 * against what is under them (white on dark, black on white), which looked like a pointer that keeps changing colour and vanished on white
 * paper. Leaf draws its own, each with a light edge and a dark edge round a green centre, so they read on white paper, dark pages and photos.
 * They are made once, at start-up ([warm]), so the first time the pointer enters the page it is already the right one.
 */
object LeafCursors {
    private const val SIZE = 32
    private val dark = Color(0x22, 0x21, 0x1D)
    private val green = Color(0x1B, 0x8A, 0x4A)

    private fun canvas(): Pair<BufferedImage, java.awt.Graphics2D> {
        val img = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        return img to g
    }

    /** Draws [lines] three times: dark edge, light edge, green centre. */
    private fun java.awt.Graphics2D.layered(lines: List<Line2D.Float>) {
        for ((width, colour) in listOf(5f to dark, 3.4f to Color.WHITE, 1.8f to green)) {
            color = colour; stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            lines.forEach { draw(it) }
        }
    }

    /** The cross (picture only; also drawn offscreen by the screenshot check). */
    internal fun crossImage(): BufferedImage {
        val (img, g) = canvas()
        val m = SIZE / 2f
        g.layered(listOf(Line2D.Float(m - 10f, m, m + 10f, m), Line2D.Float(m, m - 10f, m, m + 10f)))
        g.color = dark; g.fill(Ellipse2D.Float(m - 2.6f, m - 2.6f, 5.2f, 5.2f))
        g.color = Color.WHITE; g.fill(Ellipse2D.Float(m - 1.6f, m - 1.6f, 3.2f, 3.2f))
        g.dispose()
        return img
    }

    /** The text cursor: an I-beam with the same edges. */
    internal fun textImage(): BufferedImage {
        val (img, g) = canvas()
        val m = SIZE / 2f
        g.layered(listOf(Line2D.Float(m, m - 10f, m, m + 10f), Line2D.Float(m - 4f, m - 10f, m + 4f, m - 10f), Line2D.Float(m - 4f, m + 10f, m + 4f, m + 10f)))
        g.dispose()
        return img
    }

    private fun make(img: BufferedImage, fallback: Int, name: String): PointerIcon {
        val cursor = try {
            val tk = Toolkit.getDefaultToolkit()
            val best = tk.getBestCursorSize(SIZE, SIZE)
            if (best.width < SIZE || best.height < SIZE) java.awt.Cursor(fallback) else tk.createCustomCursor(img, Point(SIZE / 2, SIZE / 2), name)
        } catch (_: Exception) { java.awt.Cursor(fallback) }
        return PointerIcon(cursor)
    }

    /** The cross used for drawing, placing and choosing a spot. */
    val cross: PointerIcon by lazy { make(crossImage(), java.awt.Cursor.CROSSHAIR_CURSOR, "Leaf cross") }
    /** The text cursor used for selecting words and typing into a box on the page. */
    val text: PointerIcon by lazy { make(textImage(), java.awt.Cursor.TEXT_CURSOR, "Leaf text") }

    /** Makes both cursors now, so the first hover over the page does not wait for them. */
    fun warm() { cross; text }
}
