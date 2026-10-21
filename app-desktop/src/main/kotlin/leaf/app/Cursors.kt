package leaf.app

import androidx.compose.ui.input.pointer.PointerIcon
import java.awt.Point
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage

/**
 * The pointer over the page while a drawing or placing tool is active. The system crosshair is a single thin line that flips between
 * white and black on some screens and disappears on white paper, so Leaf draws its own: a green cross with a white edge and a dark edge
 * round it, readable on white paper, on dark pages and on photos.
 */
object LeafCursors {
    private const val SIZE = 32

    /** The picture of the cross (also drawn offscreen by the screenshot check). */
    internal fun image(): BufferedImage {
        val img = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val mid = SIZE / 2f
        fun cross(width: Float, colour: java.awt.Color, reach: Float) {
            g.color = colour
            g.stroke = java.awt.BasicStroke(width, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.Line2D.Float(mid - reach, mid, mid + reach, mid)); g.draw(java.awt.geom.Line2D.Float(mid, mid - reach, mid, mid + reach))
        }
        cross(5f, java.awt.Color(0x22, 0x21, 0x1D), 11f)          // dark edge
        cross(3.4f, java.awt.Color.WHITE, 10.5f)                  // white edge
        cross(1.8f, java.awt.Color(0x1B, 0x8A, 0x4A), 10f)        // green centre line (the Leaf accent)
        g.color = java.awt.Color(0x22, 0x21, 0x1D); g.fill(Ellipse2D.Float(mid - 2.6f, mid - 2.6f, 5.2f, 5.2f))
        g.color = java.awt.Color.WHITE; g.fill(Ellipse2D.Float(mid - 1.6f, mid - 1.6f, 3.2f, 3.2f))
        g.dispose()
        return img
    }

    private fun build(): java.awt.Cursor {
        val img = image()
        val tk = Toolkit.getDefaultToolkit()
        val best = tk.getBestCursorSize(SIZE, SIZE)
        return if (best.width < SIZE || best.height < SIZE) java.awt.Cursor(java.awt.Cursor.CROSSHAIR_CURSOR)
        else tk.createCustomCursor(img, Point(SIZE / 2, SIZE / 2), "Leaf cross")
    }

    /** The cross used for drawing, placing and choosing a spot. */
    val cross: PointerIcon by lazy { PointerIcon(try { build() } catch (_: Exception) { java.awt.Cursor(java.awt.Cursor.CROSSHAIR_CURSOR) }) }
}
