package leaf.app

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** Reads a picture file (PNG, JPEG, GIF, BMP) so it can be put on a page. */
object PictureFiles {
    /** The longest side, in pixels, a picture keeps. Bigger photos are scaled down so one picture does not make the PDF huge. */
    const val MAX_SIDE = 2400

    /** The picture as a PNG with a see-through channel, scaled down to [MAX_SIDE] if bigger, or null when the file is not a picture Leaf can read. */
    fun fromFile(file: File): ByteArray? = try {
        val source = ImageIO.read(file) ?: return null
        if (source.width < 1 || source.height < 1) return null
        val png = ByteArrayOutputStream()
        ImageIO.write(fitted(source), "png", png)
        png.toByteArray()
    } catch (e: Exception) { null }

    private fun fitted(source: BufferedImage): BufferedImage {
        val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(source.width, source.height))
        val w = maxOf(1, Math.round(source.width * scale).toInt()); val h = maxOf(1, Math.round(source.height * scale).toInt())
        // halving first keeps a big photo sharp when it is scaled down a long way
        var current = source.takeIf { it.type == BufferedImage.TYPE_INT_ARGB } ?: BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { drawImage(source, 0, 0, null); dispose() } }
        while (current.width / 2 >= w && current.height / 2 >= h) current = step(current, current.width / 2, current.height / 2)
        return if (current.width == w && current.height == h) current else step(current, w, h)
    }

    private fun step(img: BufferedImage, w: Int, h: Int): BufferedImage {
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(img, 0, 0, w, h, null); dispose()
        }
        return out
    }
}
