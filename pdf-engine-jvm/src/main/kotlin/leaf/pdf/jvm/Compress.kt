package leaf.pdf.jvm

import leaf.pdf.CompressPreset
import leaf.pdf.CompressResult
import leaf.pdf.CompressSurvey
import org.apache.pdfbox.Loader
import org.apache.pdfbox.contentstream.PDFStreamEngine
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.contentstream.operator.state.Concatenate
import org.apache.pdfbox.contentstream.operator.state.Restore
import org.apache.pdfbox.contentstream.operator.state.Save
import org.apache.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import org.apache.pdfbox.contentstream.operator.state.SetMatrix
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSStream
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdfwriter.compress.CompressParameters
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.IdentityHashMap

/**
 * How big each picture is drawn, in points, found by running the page's drawing instructions with the same matrix tracking a viewer uses.
 * Keyed by the picture's stream, so a picture used on several pages keeps its largest size.
 */
private class PictureSizes(private val sizes: IdentityHashMap<COSBase, FloatArray>) : PDFStreamEngine() {
    init {
        addOperator(Concatenate(this)); addOperator(Restore(this)); addOperator(Save(this)); addOperator(SetGraphicsStateParameters(this)); addOperator(SetMatrix(this))
    }

    fun run(page: PDPage) { try { processPage(page) } catch (_: Exception) { /* a page whose instructions cannot be read keeps its pictures as they are */ } }

    override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
        if (operator.name == "Do" && operands.isNotEmpty()) {
            val x = resources.getXObject(operands[0] as COSName)
            if (x is PDImageXObject) {
                val m = graphicsState.currentTransformationMatrix
                val w = m.scalingFactorX; val h = m.scalingFactorY
                val old = sizes[x.cosObject]
                if (old == null || w * h > old[0] * old[1]) sizes[x.cosObject] = floatArrayOf(w, h)
            } else if (x is PDFormXObject) showForm(x)
        } else super.processOperator(operator, operands)
    }
}

internal object PdfCompressor {
    /** Pictures smaller than this (as stored) are not worth touching. */
    private const val MIN_WORTH = 30_000

    private fun forEachImage(d: PDDocument, visit: (PDResources, COSName, PDImageXObject) -> Unit) {
        val seenForms = IdentityHashMap<COSBase, Boolean>()
        fun walk(res: PDResources?) {
            if (res == null) return
            for (name in res.xObjectNames.toList()) {
                val x = try { res.getXObject(name) } catch (_: Exception) { null }
                when (x) {
                    is PDImageXObject -> visit(res, name, x)
                    is PDFormXObject -> if (seenForms.put(x.cosObject, true) == null) walk(x.resources)
                    else -> {}
                }
            }
        }
        for (page in d.pages) walk(page.resources)
    }

    fun survey(source: File): CompressSurvey = Loader.loadPDF(RandomAccessReadBufferedFile(source)).use { d ->
        val seen = IdentityHashMap<COSBase, Boolean>()
        var bytes = 0L
        forEachImage(d) { _, _, x -> if (seen.put(x.cosObject, true) == null) bytes += (x.cosObject as? COSStream)?.length ?: 0L }
        CompressSurvey(d.numberOfPages, seen.size, bytes, source.length())
    }

    private fun shrink(src: BufferedImage, factor: Double): BufferedImage {
        val w = maxOf(1, (src.width * factor).toInt()); val h = maxOf(1, (src.height * factor).toInt())
        val type = if (src.type == BufferedImage.TYPE_BYTE_GRAY) BufferedImage.TYPE_BYTE_GRAY else BufferedImage.TYPE_INT_RGB
        val out = BufferedImage(w, h, type)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(src, 0, 0, w, h, null); g.dispose()
        return out
    }

    /** Writes a smaller copy of [source] to [target] only if it really is smaller; returns what happened. [onProgress] gets (step, steps). */
    fun compress(source: File, preset: CompressPreset, target: File, onProgress: (Int, Int) -> Unit, ownerPassword: String? = null): CompressResult {
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val before = source.length()
        val tmp = File(target.path + ".leaf-tmp")
        try {
            var changed = 0; var total = 0
            Loader.loadPDF(RandomAccessReadBufferedFile(source), password).use { d ->
                val pages = d.numberOfPages
                // 1. how large each picture is drawn
                val sizes = IdentityHashMap<COSBase, FloatArray>()
                val engine = PictureSizes(sizes)
                d.pages.forEachIndexed { i, p -> engine.run(p); onProgress(i + 1, pages * 2) }
                // 2. replace the pictures that are bigger than the preset needs, once each
                val replaced = IdentityHashMap<COSBase, PDImageXObject?>()
                val counted = IdentityHashMap<COSBase, Boolean>()
                val changedKeys = IdentityHashMap<COSBase, Boolean>()
                var step = 0
                forEachImage(d) { res, name, x ->
                    val key = x.cosObject
                    if (counted.put(key, true) == null) total++
                    if (!replaced.containsKey(key)) replaced[key] = try { recode(d, x, sizes[key], preset) } catch (_: Exception) { null }
                    val n = replaced[key]
                    if (n != null) { res.put(name, n); if (changedKeys.put(key, true) == null) changed++ }
                    onProgress(pages + minOf(pages, ++step), pages * 2)
                }
                PdfProtect.keepLimits(d, password)
                d.save(tmp, CompressParameters.DEFAULT_COMPRESSION) // also packs the file's own structure
                require(Loader.loadPDF(tmp).use { it.numberOfPages } == pages) { "The smaller copy lost pages, so Leaf did not keep it." }
            }
            val after = tmp.length()
            if (after >= before * 0.98) return CompressResult(before, before, changed, total, written = false)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return CompressResult(before, after, changed, total, written = true)
        } finally { if (tmp.exists()) tmp.delete() }
    }

    /** A smaller version of [x] drawn at [drawnPt] (width, height), or null if it should be left as it is. */
    private fun recode(d: PDDocument, x: PDImageXObject, drawnPt: FloatArray?, preset: CompressPreset): PDImageXObject? {
        if (x.isStencil || x.bitsPerComponent == 1 || x.suffix == "jpx" || x.suffix == "jb2" || x.suffix == "tiff") return null // masks and black-and-white scans are already compact
        if (x.softMask != null || x.mask != null) return null // see-through pictures would lose their edges
        val stored = (x.cosObject as? COSStream)?.length ?: 0L
        val dpi = if (drawnPt != null && drawnPt[0] > 1f) x.width / (drawnPt[0] / 72.0) else 0.0
        val needScale = dpi > preset.dpi * 1.15
        val isJpeg = x.suffix == "jpg"
        if (!needScale && isJpeg) return null           // already compressed and not too sharp: another round would only blur it
        if (!needScale && stored < MIN_WORTH) return null
        var img = x.image
        if (needScale) img = shrink(img, preset.dpi / dpi)
        else if (img.type != BufferedImage.TYPE_BYTE_GRAY && img.type != BufferedImage.TYPE_INT_RGB) img = shrink(img, 1.0)
        val out = JPEGFactory.createFromImage(d, img, preset.quality, preset.dpi)
        val newLen = (out.cosObject as? COSStream)?.length ?: Long.MAX_VALUE
        return if (newLen < stored * 0.9) out else null
    }
}
