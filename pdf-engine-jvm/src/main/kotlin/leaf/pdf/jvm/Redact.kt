package leaf.pdf.jvm

import leaf.pdf.OcrQuality
import leaf.pdf.RedactBox
import leaf.pdf.RedactOptions
import leaf.pdf.RedactResult
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDDocumentInformation
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.pdmodel.interactive.form.PDField
import org.apache.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.Color
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException

/**
 * Redaction by redrawing: each page with a box is drawn as a picture with the boxes painted black, and the page is rebuilt from nothing
 * but that picture. Content streams, fonts, pictures, notes, links, form fields, page details and the document's tag structure that could
 * still hold the covered words are all dropped, so nothing underneath can be copied out or recovered.
 */
internal object PdfRedact {
    /** The black box is made this many points bigger on every side, so the edges of letters are covered. */
    private const val PAD_PT = 1.5f
    private const val JPEG_QUALITY = 0.9f
    private const val MAX_PIXELS = 120_000_000L

    fun redact(source: File, boxes: List<RedactBox>, options: RedactOptions, dataDir: File, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): RedactResult {
        require(boxes.isNotEmpty()) { "Mark at least one area to black out." }
        require(source.canonicalFile != target.canonicalFile) { "The redacted copy cannot replace the original. Choose a different name." }
        require(!target.exists()) { "${target.name} already exists. Choose a different name." }
        require(options.dpi in 72..600) { "Choose a sharpness between 72 and 600." }
        require(!options.keepSearchableText || options.languages.isNotEmpty()) { "Choose at least one language, or turn off searchable text." }
        val tmpRaster = File(target.path + ".leaf-tmp")
        val tmpFinal = File(target.path + ".leaf-ocr-tmp")
        try {
            val byPage = boxes.groupBy { it.page }.toSortedMap()
            var wordsKept = 0
            Loader.loadPDF(RandomAccessReadBufferedFile(source)).use { d ->
                val total = d.numberOfPages
                for ((p, list) in byPage) {
                    require(p in 0 until total) { "A marked area is on page ${p + 1}, which is not in this file." }
                    for (b in list) require(b.right > b.left && b.bottom > b.top && b.left >= 0f && b.top >= 0f && b.right <= 1.0001f && b.bottom <= 1.0001f) { "A marked area is not a proper box." }
                    val box = d.getPage(p).cropBox
                    val scale = options.dpi / 72f
                    require((box.width * scale).toLong() * (box.height * scale).toLong() <= MAX_PIXELS) { "Page ${p + 1} is very large and would need too much memory at this sharpness. Choose a lower one." }
                }
                val widgetsToDrop = widgetsOn(d, byPage.keys)
                val renderer = PDFRenderer(d)
                var done = 0
                for ((p, list) in byPage) {
                    if (cancelled()) throw CancellationException("Stopped.")
                    val img = renderer.renderImageWithDPI(p, options.dpi.toFloat(), ImageType.RGB)
                    val g = img.createGraphics(); g.color = Color.BLACK
                    val pad = PAD_PT * options.dpi / 72f
                    for (b in list) {
                        val x0 = (b.left * img.width - pad).toInt().coerceAtLeast(0); val y0 = (b.top * img.height - pad).toInt().coerceAtLeast(0)
                        val x1 = (b.right * img.width + pad).toInt().coerceAtMost(img.width); val y1 = (b.bottom * img.height + pad).toInt().coerceAtMost(img.height)
                        g.fillRect(x0, y0, x1 - x0, y1 - y0)
                    }
                    g.dispose()
                    rebuildPage(d, p, img)
                    img.flush()
                    onProgress(++done, byPage.size)
                }
                dropFields(d, widgetsToDrop)
                // the tag structure can hold the covered words as alternative text, and it points at content that no longer exists
                d.documentCatalog.cosObject.removeItem(COSName.getPDFName("StructTreeRoot"))
                d.documentCatalog.cosObject.removeItem(COSName.getPDFName("MarkInfo"))
                if (options.clearDetails) { d.documentInformation = PDDocumentInformation(); d.documentCatalog.metadata = null }
                d.save(tmpRaster)
                check(Loader.loadPDF(RandomAccessReadBufferedFile(tmpRaster)).use { it.numberOfPages == total }) { "The redacted copy lost pages, so Leaf did not keep it." }
            }
            var finalFile = tmpRaster
            if (options.keepSearchableText) {
                val quality = OcrQuality.entries.minByOrNull { kotlin.math.abs(it.dpi - options.dpi) }!!
                val r = PdfOcr.ocr(tmpRaster, dataDir, options.languages, quality, false, tmpFinal, { _, _ -> }, cancelled, onlyPages = byPage.keys)
                if (r.written) { finalFile = tmpFinal; wordsKept = r.words }
            }
            Files.move(finalFile.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return RedactResult(byPage.size, boxes.size, wordsKept)
        } finally { tmpRaster.delete(); tmpFinal.delete() }
    }

    /** The widget dictionaries (form field boxes) on the pages being redrawn, found before those pages are emptied. */
    private fun widgetsOn(d: PDDocument, pages: Set<Int>): Set<COSDictionary> {
        val out = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<COSDictionary, Boolean>())
        for (p in pages) for (a in d.getPage(p).annotations) if (a is PDAnnotationWidget) out += a.cosObject
        return out
    }

    /** Removes every form field that had a box on a redrawn page, so its answer is not left behind in the form. */
    private fun dropFields(d: PDDocument, widgets: Set<COSDictionary>) {
        val form = d.documentCatalog.acroForm ?: return
        if (widgets.isEmpty()) return
        fun gone(f: PDField): Boolean = f is PDTerminalField && (f.cosObject in widgets || f.widgets.any { it.cosObject in widgets })
        fun prune(list: List<PDField>): List<PDField> = list.filter { !gone(it) }.onEach { if (it is PDNonTerminalField) it.children = prune(it.children) }
        form.fields = prune(form.fields)
    }

    /** Empties the page object and gives it back as one picture the size of the shown page. The page keeps its place, so bookmarks still reach it. */
    private fun rebuildPage(d: PDDocument, index: Int, img: java.awt.image.BufferedImage) {
        val page = d.getPage(index)
        val rot = ((page.rotation % 360) + 360) % 360
        val box = page.cropBox
        val w = if (rot == 90 || rot == 270) box.height else box.width
        val h = if (rot == 90 || rot == 270) box.width else box.height
        val cos = page.cosObject
        val type = cos.getItem(COSName.TYPE); val parent = cos.getItem(COSName.PARENT)
        cos.clear()
        cos.setItem(COSName.TYPE, type); cos.setItem(COSName.PARENT, parent)
        val rect = PDRectangle(w, h)
        page.mediaBox = rect; page.cropBox = rect; page.rotation = 0
        page.resources = PDResources()
        PDPageContentStream(d, page).use { it.drawImage(JPEGFactory.createFromImage(d, img, JPEG_QUALITY), 0f, 0f, w, h) }
    }
}
