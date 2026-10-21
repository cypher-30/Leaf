package leaf.pdf.jvm

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File

/**
 * PDFium draws form fields in a last pass, on top of every other annotation, so a signature placed over a form field was half hidden by the
 * field's white box (found 2026-10-21). Other readers draw annotations in file order, so the file itself is right; this only puts Leaf's own
 * pictures back on top in Leaf's view. Only documents that have a form are scanned (one read of the file, once per view); others cost nothing.
 */
internal class PictureOverlay(private val file: File) {
    class Pic(val left: Float, val top: Float, val right: Float, val bottom: Float, val image: BufferedImage)

    private val byPage: Map<Int, List<Pic>> by lazy { scan() }

    fun has(page: Int) = byPage[page]?.isNotEmpty() == true

    private fun scan(): Map<Int, List<Pic>> = try {
        Loader.loadPDF(file).use { d ->
            if (d.documentCatalog.acroForm == null) return@use emptyMap<Int, List<Pic>>()
            val out = HashMap<Int, List<Pic>>()
            d.pages.forEachIndexed { i, page ->
                val frame = PageFrame(page)
                val pics = page.annotations.filterIsInstance<PDAnnotationRubberStamp>().filter { it.name == NotePicture.NAME }.mapNotNull { a ->
                    val res = a.appearance?.normalAppearance?.appearanceStream?.resources ?: return@mapNotNull null
                    val image = res.xObjectNames.asSequence().mapNotNull { res.getXObject(it) as? PDImageXObject }.firstOrNull()?.image ?: return@mapNotNull null
                    val r = a.rectangle ?: return@mapNotNull null
                    val shown = frame.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY)
                    Pic(shown.left, shown.top, shown.right, shown.bottom, turnWith(image, frame.turn))
                }
                if (pics.isNotEmpty()) out[i] = pics
            }
            out
        }
    } catch (_: Exception) { emptyMap() }

    /** [img] turned clockwise by [turn] degrees: the picture is stored turned against the page, this brings it upright for the picture as displayed. */
    private fun turnWith(img: BufferedImage, turn: Int): BufferedImage {
        if (turn == 0) return img
        val w = img.width; val h = img.height
        val swap = turn == 90 || turn == 270
        val out = BufferedImage(if (swap) h else w, if (swap) w else h, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) {
            val (nx, ny) = when (turn) { 90 -> (h - 1 - y) to x; 180 -> (w - 1 - x) to (h - 1 - y); else -> y to (w - 1 - x) }
            out.setRGB(nx, ny, img.getRGB(x, y))
        }
        return out
    }

    /** Draws the pictures of [page] over [rgba] (R, G, B, A bytes, [w] by [h]) and returns the result; unchanged when there are none. */
    fun apply(page: Int, rgba: ByteArray, w: Int, h: Int): ByteArray {
        val pics = byPage[page] ?: return rgba
        if (pics.isEmpty()) return rgba
        val canvas = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        for (i in 0 until w * h) {
            val o = i * 4
            canvas.setRGB(i % w, i / w, ((rgba[o + 3].toInt() and 255) shl 24) or ((rgba[o].toInt() and 255) shl 16) or ((rgba[o + 1].toInt() and 255) shl 8) or (rgba[o + 2].toInt() and 255))
        }
        val g = canvas.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        for (p in pics) {
            val x = Math.round(p.left * w); val y = Math.round(p.top * h)
            g.drawImage(p.image, x, y, (Math.round(p.right * w) - x).coerceAtLeast(1), (Math.round(p.bottom * h) - y).coerceAtLeast(1), null)
        }
        g.dispose()
        val out = ByteArray(rgba.size)
        for (i in 0 until w * h) {
            val p = canvas.getRGB(i % w, i / w); val o = i * 4
            out[o] = (p shr 16).toByte(); out[o + 1] = (p shr 8).toByte(); out[o + 2] = p.toByte(); out[o + 3] = (p ushr 24).toByte()
        }
        return out
    }
}
