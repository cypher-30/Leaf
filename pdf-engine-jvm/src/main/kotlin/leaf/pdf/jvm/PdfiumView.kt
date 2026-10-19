package leaf.pdf.jvm

import leaf.pdf.OutlineItem
import leaf.pdf.PageBitmap
import leaf.pdf.PageSize
import leaf.pdf.PdfView
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
        val buf = ByteBuffer.allocateDirect(widthPx * h * 4).order(ByteOrder.nativeOrder())
        val p = PdfiumNative.loadPage(doc, index)
        try { PdfiumNative.render(p, buf, widthPx, h) } finally { PdfiumNative.closePage(p) }
        val out = ByteArray(widthPx * h * 4)
        buf.rewind(); buf.get(out)
        PageBitmap(widthPx, h, out)
    }

    override fun text(index: Int): String = onPdfium {
        val p = PdfiumNative.loadPage(doc, index)
        try { PdfiumNative.text(p) ?: "" } finally { PdfiumNative.closePage(p) }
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
        try { onPdfium { PdfiumNative.closeDoc(doc) } } finally { exec.shutdown() }
    }
}
