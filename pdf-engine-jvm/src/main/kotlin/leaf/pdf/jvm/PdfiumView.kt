package leaf.pdf.jvm

import leaf.pdf.OutlineItem
import leaf.pdf.PageBitmap
import leaf.pdf.PageLink
import leaf.pdf.PageSize
import leaf.pdf.PdfView
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * PDFium-backed view of one immutable snapshot of a PDF. All native calls run on a single dedicated thread:
 * spike 1 crashed the JVM with several handles rendering a large scan, so there is deliberately one.
 * Page sizes are read once up front (cheap) so the UI can lay out the whole scroll area before anything renders.
 */
internal class PdfiumView(private val bytes: ByteArray) : PdfView {
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "pdfium").apply { isDaemon = true } }
    private fun <T> onPdfium(f: () -> T): T = exec.submit(Callable { f() }).get()

    private val doc: Long = onPdfium { PdfiumNative.open(bytes) }.also {
        require(it != 0L) { "PDFium could not open this file" }
    }
    /** Form environment: without it PDFium draws page content but not form fields. Closed before the document. */
    private val form: Long = onPdfium { PdfiumNative.initForm(doc) }
    private val sizes: List<PageSize>
    override val pageCount: Int

    init {
        pageCount = onPdfium { PdfiumNative.pageCount(doc) }
        sizes = onPdfium {
            List(pageCount) { i ->
                val p = PdfiumNative.loadPage(doc, i)
                PageSize(PdfiumNative.width(p), PdfiumNative.height(p)).also { PdfiumNative.closePage(p) }
            }
        }
    }

    override fun pageSize(index: Int) = sizes[index]

    override fun render(index: Int, widthPx: Int): PageBitmap = onPdfium {
        val s = sizes[index]
        val h = maxOf(1, (widthPx * s.heightPt / s.widthPt).toInt())
        val p = PdfiumNative.loadPage(doc, index)
        val out = try { PdfiumNative.renderWithForm(p, form, widthPx, h) } finally { PdfiumNative.closePage(p) }
        PageBitmap(widthPx, h, out ?: ByteArray(widthPx * h * 4) { 0xFF.toByte() })
    }

    override fun text(index: Int): String = onPdfium {
        val p = PdfiumNative.loadPage(doc, index)
        try { PdfiumNative.text(p) ?: "" } finally { PdfiumNative.closePage(p) }
    }

    /** Crop box origin and size plus /Rotate for every page, read once with PDFBox (PDFium reports link boxes in raw page space). */
    private class Geometry(val x0: Float, val y0: Float, val w: Float, val h: Float, val rotation: Int)
    private val geometry: List<Geometry> by lazy {
        Loader.loadPDF(bytes).use { d ->
            d.pages.map { pg ->
                val c = pg.cropBox
                Geometry(c.lowerLeftX, c.lowerLeftY, c.width, c.height, ((pg.rotation % 360) + 360) % 360)
            }
        }
    }

    override fun links(index: Int): List<PageLink> {
        val raw = onPdfium {
            val p = PdfiumNative.loadPage(doc, index)
            try { PdfiumNative.links(doc, p) } finally { PdfiumNative.closePage(p) }
        }
        val g = geometry[index]
        val real = raw.filter { !it.isWeb }
        // URLs found in the text are dropped when a real link annotation already covers the same spot.
        val kept = real + raw.filter { w -> w.isWeb && real.none { overlaps(it, w) } }
        return kept.mapNotNull { l ->
            val uri = l.uri?.takeIf { it.isNotBlank() }
            val dest = l.destPage.takeIf { it in 0 until pageCount }
            if (uri == null && dest == null) null
            else normaliseLink(l.left, l.bottom, l.right, l.top, g.x0, g.y0, g.w, g.h, g.rotation, uri, if (uri != null) null else dest)
        }
    }

    private fun overlaps(a: PdfiumNative.RawLink, b: PdfiumNative.RawLink): Boolean {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.top, b.top) - maxOf(a.bottom, b.bottom)
        if (w <= 0 || h <= 0) return false
        val area = (b.right - b.left) * (b.top - b.bottom)
        return area <= 0 || w * h / area > 0.5f
    }

    /** Outline is read with PDFBox: PDFium's bookmark API is not exposed by the binding. */
    override fun outline(): List<OutlineItem> = Loader.loadPDF(bytes).use { d ->
        d.documentCatalog.documentOutline?.let { children(d, it) } ?: emptyList()
    }

    private fun children(d: PDDocument, node: PDOutlineNode): List<OutlineItem> {
        val out = ArrayList<OutlineItem>()
        var c: PDOutlineItem? = node.firstChild
        while (c != null) {
            val page = try {
                (c.destination as? PDPageDestination)?.let { dest ->
                    dest.page?.let { d.pages.indexOf(it) }?.takeIf { it >= 0 } ?: dest.pageNumber.takeIf { it >= 0 }
                }
            } catch (_: Exception) { null }
            out += OutlineItem(c.title ?: "", page, children(d, c))
            c = c.nextSibling
        }
        return out
    }

    override fun close() {
        try { onPdfium { if (form != 0L) PdfiumNative.closeForm(form); PdfiumNative.closeDoc(doc) } } finally { exec.shutdown() }
    }
}

/**
 * Turn a box in PDF user space (left, bottom, right, top) into fractions of the displayed page, origin top-left.
 * [rotation] is the page's /Rotate (0, 90, 180, 270; clockwise). Internal so tests can check the maths directly.
 */
internal fun normaliseLink(
    left: Float, bottom: Float, right: Float, top: Float,
    cropX: Float, cropY: Float, cropW: Float, cropH: Float, rotation: Int, uri: String?, dest: Int?,
): PageLink {
    // Unrotated, top-left origin, v pointing down.
    fun u(x: Float) = (x - cropX) / cropW
    fun v(y: Float) = (cropY + cropH - y) / cropH
    val corners = listOf(u(left) to v(top), u(right) to v(bottom)).map { (x, y) ->
        when (rotation) {
            90 -> (1 - y) to x
            180 -> (1 - x) to (1 - y)
            270 -> y to (1 - x)
            else -> x to y
        }
    }
    fun c(f: Float) = f.coerceIn(0f, 1f)
    return PageLink(
        c(minOf(corners[0].first, corners[1].first)), c(minOf(corners[0].second, corners[1].second)),
        c(maxOf(corners[0].first, corners[1].first)), c(maxOf(corners[0].second, corners[1].second)), uri, dest,
    )
}
