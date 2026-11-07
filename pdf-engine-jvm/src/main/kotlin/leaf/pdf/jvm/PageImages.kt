package leaf.pdf.jvm

import leaf.pdf.ExtractedImage
import leaf.pdf.PageImage
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceCMYK
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImage
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.graphics.PDXObject
import org.apache.pdfbox.pdmodel.graphics.image.PDInlineImage
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pictures drawn on a page: list them, save one as a file, swap one for another picture, take one off.
 *
 * A picture is an image XObject the page's own instructions draw with `Do`. Those can be swapped and taken off. Pictures drawn inside a form
 * (a group the PDF draws as one piece) and inline pictures (written into the instructions themselves) are listed and can be saved, but swapping
 * or taking them off is refused in plain words for now.
 */
internal object PdfImages {
    const val GONE = "That picture is not on the page any more."
    const val NOT_READABLE = "Leaf cannot read that picture. Leaf reads PNG, JPG, BMP, GIF and TIFF pictures."
    private const val INLINE = "This picture is written into the page's own drawing instructions. Leaf can save it, but cannot swap it or take it off yet."
    private const val FORM = "This picture is part of a group the PDF draws as one piece. Leaf can save it, but cannot swap it or take it off yet."
    private const val MAX_SIDE = 2400

    /** A 2D transform in PDF's row-vector convention. */
    private class Mx(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
        fun then(o: Mx) = Mx(a * o.a + b * o.c, a * o.b + b * o.d, c * o.a + d * o.c, c * o.b + d * o.d, e * o.a + f * o.c + o.e, e * o.b + f * o.d + o.f)
        companion object { val I = Mx(1f, 0f, 0f, 1f, 0f, 0f) }
    }

    private class Found(
        val id: String, val image: PDImage, val box: FloatArray, val aspect: Float,
        /** Index of the Do operator in the page's own instructions, or -1 for a picture inside a form or written inline. */
        val doIndex: Int, val name: COSName?, val note: String?,
    )

    private fun num(b: COSBase?): Float = (b as? COSNumber)?.floatValue() ?: 0f

    /** Every picture the page draws, in drawing order, with where its unit square lands in the file's own frame. */
    private fun find(d: PDDocument, index: Int): Pair<List<Found>, List<Any>> {
        require(index in 0 until d.numberOfPages) { "Page ${index + 1} does not exist." }
        val page = d.getPage(index)
        val tokens: List<Any> = try { PDFStreamParser(page).parse() } catch (e: Exception) { return emptyList<Found>() to emptyList() }
        val out = ArrayList<Found>()
        var inner = 0
        fun add(id: String, img: PDImage, ctm: Mx, doIndex: Int, name: COSName?, note: String?) {
            val xs = floatArrayOf(ctm.e, ctm.a + ctm.e, ctm.c + ctm.e, ctm.a + ctm.c + ctm.e)
            val ys = floatArrayOf(ctm.f, ctm.b + ctm.f, ctm.d + ctm.f, ctm.b + ctm.d + ctm.f)
            val w = hypot(ctm.a, ctm.b); val h = hypot(ctm.c, ctm.d)
            if (w < 0.01f || h < 0.01f) return
            out += Found(id, img, floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max()), w / h, doIndex, name, note)
        }
        fun walk(list: List<Any>, res: PDResources?, base: Mx, depth: Int) {
            var ctm = base
            val stack = ArrayDeque<Mx>()
            val operands = ArrayList<COSBase>()
            for ((i, t) in list.withIndex()) {
                if (t !is Operator) { (t as? COSBase)?.let { operands += it }; continue }
                when (t.name) {
                    "q" -> stack.addLast(ctm)
                    "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                    "cm" -> if (operands.size >= 6) ctm = Mx(num(operands[0]), num(operands[1]), num(operands[2]), num(operands[3]), num(operands[4]), num(operands[5])).then(ctm)
                    "Do" -> {
                        val name = operands.lastOrNull() as? COSName
                        val xo: PDXObject? = if (name == null) null else try { res?.getXObject(name) } catch (e: Exception) { null }
                        if (xo is PDImageXObject) {
                            if (depth == 0) add("d$i", xo, ctm, i, name, null) else add("x${inner++}", xo, ctm, -1, null, FORM)
                        } else if (xo is PDFormXObject && depth < 4) {
                            val inside = try { PDFStreamParser(xo).parse() } catch (e: Exception) { emptyList() }
                            val m = xo.matrix.let { Mx(it.scaleX, it.shearY, it.shearX, it.scaleY, it.translateX, it.translateY) }
                            walk(inside, xo.resources ?: res, m.then(ctm), depth + 1)
                        }
                    }
                    "BI" -> {
                        val img = try { PDInlineImage(t.imageParameters, t.imageData, res) } catch (e: Exception) { null }
                        if (img != null) add(if (depth == 0) "b$i" else "x${inner++}", img, ctm, -1, null, if (depth == 0) INLINE else FORM)
                    }
                }
                operands.clear()
            }
        }
        walk(tokens, page.resources, Mx.I, 0)
        return out to tokens
    }

    fun list(d: PDDocument, index: Int): List<PageImage> {
        val page = d.getPage(index)
        val frame = PageFrame(page)
        return find(d, index).first.map { f ->
            PageImage(f.id, index, frame.fractions(f.box[0], f.box[1], f.box[2], f.box[3]), f.image.width, f.image.height, formatOf(f.image), f.note)
        }
    }

    private fun formatOf(img: PDImage): String = when (img.suffix?.lowercase()) {
        "jpg", "jpeg" -> "JPEG"; "png" -> "PNG"; "jp2" -> "JPEG 2000"; "tiff", "tif" -> "TIFF"; "jb2" -> "JBIG2"; null -> "Picture"; else -> img.suffix!!.uppercase()
    }

    private fun pick(d: PDDocument, index: Int, id: String): Pair<Found, List<Any>> {
        val (found, tokens) = find(d, index)
        return (found.firstOrNull { it.id == id } ?: throw IllegalArgumentException(GONE)) to tokens
    }

    /** The picture as a file's bytes: the original JPEG when the page holds one, a PNG otherwise. */
    fun extract(d: PDDocument, index: Int, id: String): ExtractedImage {
        val (f, _) = pick(d, index, id)
        val img = f.image
        if (img is PDImageXObject && img.suffix?.lowercase() in setOf("jpg", "jpeg") && img.colorSpace !is PDDeviceCMYK) {
            val raw = try { img.createInputStream(listOf(COSName.DCT_DECODE.name)).use { it.readBytes() } } catch (e: Exception) { null }
            if (raw != null && raw.size > 3 && raw[0] == 0xFF.toByte() && raw[1] == 0xD8.toByte()) return ExtractedImage(raw, "jpg")
        }
        val buffered = img.image
        return ExtractedImage(ByteArrayOutputStream().also { ImageIO.write(buffered, "png", it) }.toByteArray(), "png")
    }

    /** A copy of the page's resources that only this page owns (they may be inherited, or one dictionary shared by several pages). Returns it, already set on the page. */
    private fun ownResources(page: PDPage): PDResources {
        val old = page.resources
        val copy = COSDictionary()
        if (old != null) {
            for ((k, v) in old.cosObject.entrySet()) copy.setItem(k, v)
            (old.cosObject.getDictionaryObject(COSName.XOBJECT) as? COSDictionary)?.let { copy.setItem(COSName.XOBJECT, COSDictionary(it)) }
        }
        return PDResources(copy).also { page.resources = it }
    }

    private fun rewrite(d: PDDocument, page: PDPage, tokens: List<Any>) {
        val s = PDStream(d)
        s.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
        page.setContents(s)
    }

    /** The new picture drawn on a canvas of the old picture's shape, centred and not cropped, so the page keeps the same box and nothing is squashed. */
    private class Canvas(val image: BufferedImage, val padded: Boolean)

    private fun canvas(source: BufferedImage, aspect: Float): Canvas {
        var src = source
        val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(src.width, src.height))
        if (scale < 1.0) {
            val w = maxOf(1, (src.width * scale).toInt()); val h = maxOf(1, (src.height * scale).toInt())
            src = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); drawImage(source, 0, 0, w, h, null); dispose() } }
        }
        val sa = src.width.toFloat() / src.height
        if (abs(sa - aspect) / aspect < 0.01f) return Canvas(src, false)
        val w: Int; val h: Int
        if (sa > aspect) { w = src.width; h = maxOf(1, Math.round(w / aspect)) } else { h = src.height; w = maxOf(1, Math.round(h * aspect)) }
        return Canvas(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { c ->
            c.createGraphics().apply { drawImage(src, (w - src.width) / 2, (h - src.height) / 2, null); dispose() }
        }, true)
    }

    /** A copy without the see-through channel, on white (a JPEG cannot hold one). */
    private fun onWhite(img: BufferedImage): BufferedImage =
        BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB).also { o -> o.createGraphics().apply { color = java.awt.Color.WHITE; fillRect(0, 0, o.width, o.height); drawImage(img, 0, 0, null); dispose() } }

    /** Swaps the picture [id] for [picture] (the bytes of a picture file) on this page only. */
    fun replace(d: PDDocument, index: Int, id: String, picture: ByteArray) {
        val (f, tokens) = pick(d, index, id)
        require(f.note == null && f.doIndex > 0) { f.note ?: GONE }
        val source = try { ImageIO.read(ByteArrayInputStream(picture)) } catch (e: Exception) { null } ?: throw IllegalArgumentException(NOT_READABLE)
        require(source.width >= 1 && source.height >= 1) { NOT_READABLE }
        val page = d.getPage(index)
        val made = canvas(source, f.aspect)
        val fitted = made.image
        val isJpeg = picture.size > 3 && picture[0] == 0xFF.toByte() && picture[1] == 0xD8.toByte()
        // a photo that already has the box's shape stays a JPEG (its own bytes, or re-encoded once if it had to be scaled down); everything else is kept sharp
        val image = when {
            isJpeg && !made.padded && fitted.width == source.width && fitted.height == source.height -> PDImageXObject.createFromByteArray(d, picture, "picture")
            isJpeg && !made.padded -> JPEGFactory.createFromImage(d, onWhite(fitted), 0.9f)
            else -> LosslessFactory.createFromImage(d, fitted)
        }
        val res = ownResources(page)
        val name = res.add(image)
        val out = ArrayList<Any>(tokens)
        out[f.doIndex - 1] = name
        rewrite(d, page, out)
    }

    /** Takes the picture [id] off this page (other pages that draw the same picture keep it). */
    fun delete(d: PDDocument, index: Int, id: String) {
        val (f, tokens) = pick(d, index, id)
        require(f.note == null && f.doIndex > 0) { f.note ?: GONE }
        val page = d.getPage(index)
        val out = tokens.filterIndexed { i, _ -> i != f.doIndex && i != f.doIndex - 1 }
        val res = ownResources(page)
        val stillUsed = out.indices.any { i -> val t = out[i]; t is Operator && t.name == "Do" && i > 0 && out[i - 1] == f.name }
        if (!stillUsed && f.name != null) (res.cosObject.getDictionaryObject(COSName.XOBJECT) as? COSDictionary)?.removeItem(f.name)
        rewrite(d, page, out)
    }
}
