package leaf.pdf.jvm

import leaf.pdf.SheetPaper
import leaf.pdf.SheetSpec
import org.apache.pdfbox.Loader
import org.apache.pdfbox.multipdf.LayerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject
import org.apache.pdfbox.util.Matrix
import java.io.File
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Several pages on one sheet (N-up), booklets, and putting one PDF on top of or behind another (F043, F048). The pages are copied as page-sized
 * pictures-that-stay-vector ("form XObjects"), so words stay words. Links, bookmarks and form fields of the pages that were combined are not kept.
 */
internal object PdfSheets {
    private fun paper(p: SheetPaper, first: PageFrame, landscape: Boolean): Pair<Float, Float> {
        val (w, h) = when (p) {
            SheetPaper.A4 -> 595.28f to 841.89f
            SheetPaper.Letter -> 612f to 792f
            SheetPaper.Same -> minOf(first.displayedWidth, first.displayedHeight) to maxOf(first.displayedWidth, first.displayedHeight)
        }
        return if (landscape) h to w else w to h
    }

    private fun check(spec: SheetSpec) {
        require(spec.cols in 1..6 && spec.rows in 1..6) { "Put between 1 and 6 pages across and 1 and 6 down on a sheet." }
        require(spec.marginPt in 0f..100f && spec.gapPt in 0f..60f) { "Use a margin of 0 to 100 points and a gap of 0 to 60 points." }
    }

    /** Builds new sheets holding [order] (original page numbers, null for a blank place) and then removes the original pages. */
    private fun compose(d: PDDocument, order: List<Int?>, spec: SheetSpec) {
        check(spec)
        val originals = d.numberOfPages
        require(originals > 0) { "There are no pages to put on sheets." }
        val first = PageFrame(d.getPage(0))
        val (sw, sh) = paper(spec.paper, first, spec.landscape)
        val per = spec.cols * spec.rows
        val cw = (sw - 2 * spec.marginPt - (spec.cols - 1) * spec.gapPt) / spec.cols
        val ch = (sh - 2 * spec.marginPt - (spec.rows - 1) * spec.gapPt) / spec.rows
        require(cw >= 20f && ch >= 20f) { "The pages would be too small to see. Use fewer pages per sheet or a smaller margin." }
        val lu = LayerUtility(d)
        val forms = HashMap<Int, PDFormXObject>()
        val sizes = HashMap<Int, Pair<Float, Float>>()
        for (i in order.filterNotNull().distinct()) { forms[i] = lu.importPageAsForm(d, i); val f = PageFrame(d.getPage(i)); sizes[i] = f.displayedWidth to f.displayedHeight }
        val sheets = ArrayList<PDPage>()
        for (chunk in order.chunked(per)) {
            val sheet = PDPage(PDRectangle(sw, sh)); sheets += sheet
            PDPageContentStream(d, sheet).use { c ->
                for ((k, src) in chunk.withIndex()) {
                    val col = k % spec.cols; val row = k / spec.cols
                    val cx = spec.marginPt + col * (cw + spec.gapPt); val cyTop = spec.marginPt + row * (ch + spec.gapPt)
                    if (src == null) continue
                    val (w, h) = sizes.getValue(src)
                    val s = min(cw / w, ch / h)
                    val x = cx + (cw - w * s) / 2; val yTop = cyTop + (ch - h * s) / 2
                    val yBottom = sh - yTop - h * s
                    c.saveGraphicsState(); c.transform(Matrix(s, 0f, 0f, s, x, yBottom)); c.drawForm(forms.getValue(src)); c.restoreGraphicsState()
                    if (spec.border) { c.setStrokingColor(0.6f); c.setLineWidth(0.5f); c.addRect(x, yBottom, w * s, h * s); c.stroke() }
                }
            }
        }
        // the old pages go; their words live on inside the sheets
        for (i in originals - 1 downTo 0) d.removePage(i)
        for (s in sheets) d.addPage(s)
        d.documentCatalog.documentOutline = null
        d.documentCatalog.acroForm = null
    }

    /** The largest side PDF readers show (200 inches, 14400 points). */
    const val MAX_SIDE = 14400f

    /**
     * Every page, top to bottom and centred, on one long page as wide as the widest page. When the pages would make it taller than
     * [MAX_SIDE] everything is shrunk by the same amount to fit. Words stay words. The old pages are removed.
     */
    fun onePage(d: PDDocument, gapPt: Float) {
        val n = d.numberOfPages
        require(n >= 2) { "There is only one page, so there is nothing to join." }
        require(gapPt in 0f..72f) { "Use a gap of 0 to 72 points." }
        val frames = (0 until n).map { PageFrame(d.getPage(it)) }
        val w = frames.maxOf { it.displayedWidth }
        val total = frames.sumOf { it.displayedHeight.toDouble() }.toFloat() + gapPt * (n - 1)
        val s = min(1f, min(MAX_SIDE / total, MAX_SIDE / w))
        require(w * s >= 72f) { "These pages are too many to fit on one page and still be read. Join fewer pages: save some as a new PDF first." }
        val lu = LayerUtility(d)
        val forms = (0 until n).map { lu.importPageAsForm(d, it) }
        val sheet = PDPage(PDRectangle(w * s, total * s))
        PDPageContentStream(d, sheet).use { c ->
            var top = 0f
            for (i in 0 until n) {
                val pw = frames[i].displayedWidth * s; val ph = frames[i].displayedHeight * s
                val x = (w * s - pw) / 2; val yBottom = total * s - top - ph
                c.saveGraphicsState(); c.transform(Matrix(s, 0f, 0f, s, x, yBottom)); c.drawForm(forms[i]); c.restoreGraphicsState()
                top += ph + gapPt * s
            }
        }
        for (i in n - 1 downTo 0) d.removePage(i)
        d.addPage(sheet)
        d.documentCatalog.documentOutline = null
        d.documentCatalog.acroForm = null
    }

    /** [spec].cols x [spec].rows pages per sheet, in reading order, left to right then down. */
    fun nup(d: PDDocument, spec: SheetSpec) = compose(d, (0 until d.numberOfPages).toList(), spec)

    /**
     * A booklet: the pages in the order that, printed on both sides of the sheets (flip on the short edge) and folded in half, read in order.
     * Two pages go on each side of a sheet; blank pages fill the end up to a multiple of 4.
     */
    fun booklet(d: PDDocument, paper: SheetPaper) {
        val n = d.numberOfPages
        val padded = (n + 3) / 4 * 4
        fun p(i: Int): Int? = if (i < n) i else null
        val order = ArrayList<Int?>()
        for (s in 0 until padded / 4) { order += p(padded - 1 - 2 * s); order += p(2 * s); order += p(2 * s + 1); order += p(padded - 2 - 2 * s) }
        compose(d, order, SheetSpec(cols = 2, rows = 1, paper = paper, landscape = true, marginPt = 14f, gapPt = 0f, border = false))
    }

    /** Puts page k of [other] (in the order of [pages], repeating from the start when [other] has fewer pages if [repeat]) on each chosen page, fitted and centred. */
    fun overlay(d: PDDocument, other: File, behind: Boolean, pages: List<Int>, repeat: Boolean) {
        require(pages.isNotEmpty()) { "Choose at least one page." }
        require(pages.all { it in 0 until d.numberOfPages }) { "One of the chosen pages is not in this document." }
        val prot = try { Loader.loadPDF(other).use { it.isEncrypted } } catch (e: Exception) { throw IllegalArgumentException("Leaf could not open that file. Check it is a PDF and is not protected with a password.") }
        require(!prot) { "That PDF is protected with a password. Remove its protection first." }
        Loader.loadPDF(other).use { src ->
            require(src.numberOfPages > 0) { "That PDF has no pages." }
            val lu = LayerUtility(d)
            val formCache = HashMap<Int, PDFormXObject>()
            for ((k, i) in pages.distinct().sorted().withIndex()) {
                val j = if (k < src.numberOfPages) k else if (repeat) k % src.numberOfPages else continue
                val form = formCache.getOrPut(j) { lu.importPageAsForm(src, j) }
                val sf = PageFrame(src.getPage(j)); val fw = sf.displayedWidth; val fh = sf.displayedHeight
                val page = d.getPage(i); val frame = PageFrame(page)
                val w = frame.displayedWidth; val h = frame.displayedHeight
                val s = min(w / fw, h / fh)
                val x = (w - fw * s) / 2; val yBottomFromTop = (h - fh * s) / 2 + fh * s
                val (ux, uy) = frame.point(x / w, yBottomFromTop / h)
                val a = Math.toRadians(frame.turn.toDouble()); val c0 = cos(a).toFloat() * s; val s0 = sin(a).toFloat() * s
                val mode = if (behind) PDPageContentStream.AppendMode.PREPEND else PDPageContentStream.AppendMode.APPEND
                PDPageContentStream(d, page, mode, true, true).use { c ->
                    c.saveGraphicsState(); c.transform(Matrix(c0, s0, -s0, c0, ux, uy)); c.drawForm(form); c.restoreGraphicsState()
                }
            }
        }
    }
}
