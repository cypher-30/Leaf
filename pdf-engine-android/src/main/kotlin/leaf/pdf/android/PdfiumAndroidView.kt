package leaf.pdf.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage
import io.legere.pdfiumandroid.PdfiumCore
import io.legere.pdfiumandroid.api.PdfPasswordException
import leaf.pdf.FormField
import leaf.pdf.NoteInfo
import leaf.pdf.OutlineItem
import leaf.pdf.PageBitmap
import leaf.pdf.PageChars
import leaf.pdf.PageLink
import leaf.pdf.PageRect
import leaf.pdf.PageSearch
import leaf.pdf.PageSize
import leaf.pdf.PdfView
import leaf.pdf.TextEditCheck
import leaf.pdf.TextMatch
import leaf.pdf.TextRun
import leaf.pdf.findMatches
import leaf.pdf.lineIds
import leaf.pdf.normaliseQuery
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** The file needs a password to open ([wrong] = one was typed and it did not fit). */
class PasswordNeeded(val wrong: Boolean) : Exception(if (wrong) "That password does not open this file." else "This file needs a password to open.")

/**
 * The one thread every PDFium call in the app runs on, as on Windows: PDFium is not safe to call from two threads at once,
 * even for different documents.
 */
object PdfiumThread {
    @Volatile private var thread: Thread? = null
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "pdfium").apply { isDaemon = true; thread = this } }
    /** Runs [f] on the PDFium thread and waits; called from that thread already, it simply runs (no deadlock). */
    fun <T> run(f: () -> T): T {
        if (Thread.currentThread() === thread) return f()
        return try { executor.submit(Callable { f() }).get() } catch (e: ExecutionException) { throw e.cause ?: e }
    }
}

/**
 * Read side of a PDF on the phone: PDFium (pdfiumandroid) opened from a file descriptor, usually one Android's file picker or another
 * app handed over. Implements pdf-core's [PdfView] so phone and Windows share the same interface; the parts that need editing
 * (notes list, form fields, text runs) arrive with PdfBox-Android in round 2 and return nothing for now.
 */
class PdfiumAndroidView private constructor(
    private val fd: ParcelFileDescriptor,
    private val doc: PdfDocument,
) : PdfView {

    companion object {
        @Volatile private var core: PdfiumCore? = null
        private fun core(context: Context): PdfiumCore = core ?: synchronized(this) { core ?: PdfiumCore(context.applicationContext).also { core = it } }

        /** Opens [fd] (this view owns it and closes it). Throws [PasswordNeeded] when the file is locked and [password] is missing or wrong. */
        fun open(context: Context, fd: ParcelFileDescriptor, password: String? = null): PdfiumAndroidView = PdfiumThread.run {
            val doc = try {
                if (password.isNullOrEmpty()) core(context).newDocument(fd) else core(context).newDocument(fd, password)
            } catch (e: PdfPasswordException) {
                fd.close(); throw PasswordNeeded(wrong = !password.isNullOrEmpty())
            } catch (e: Throwable) {
                fd.close(); throw e
            }
            PdfiumAndroidView(fd, doc)
        }
    }

    @Volatile private var closed = false

    override val pageCount: Int = PdfiumThread.run { doc.getPageCount() }

    /** Page sizes in points as shown (turn applied), read once: the reader lays out every page from these. */
    private val sizes: List<PageSize> = PdfiumThread.run {
        List(pageCount) { i -> doc.openPage(i)!!.use { p -> PageSize(p.getPageWidthPoint().toFloat(), p.getPageHeightPoint().toFloat()) } }
    }

    override fun pageSize(index: Int): PageSize = sizes[index]

    /**
     * Draws page [index] [widthPx] pixels wide into a new bitmap, white behind the page. Notes and form contents are drawn too.
     * Blocks; call off the main thread.
     */
    fun renderBitmap(index: Int, widthPx: Int): Bitmap = PdfiumThread.run {
        val s = sizes[index]
        val h = maxOf(1, (widthPx * s.heightPt / s.widthPt).toInt())
        val b = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.WHITE)
        doc.openPage(index)!!.use { p -> p.renderPageBitmap(b, 0, 0, widthPx, h, true, false, android.graphics.Color.WHITE, android.graphics.Color.WHITE) }
        b
    }

    /**
     * Draws only part of page [index], for sharp text when zoomed in: the page is laid out [pageWidthPx] pixels wide and the part
     * from ([left], [top]) that is [width] x [height] pixels is returned. Blocks; call off the main thread.
     */
    fun renderPart(index: Int, pageWidthPx: Float, left: Int, top: Int, width: Int, height: Int): Bitmap = PdfiumThread.run {
        val s = sizes[index]
        val scale = pageWidthPx / s.widthPt
        val b = Bitmap.createBitmap(maxOf(1, width), maxOf(1, height), Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.WHITE)
        val m = Matrix().apply { postScale(scale, scale); postTranslate(-left.toFloat(), -top.toFloat()) }
        doc.openPage(index)!!.use { p -> p.renderPageBitmap(b, m, RectF(0f, 0f, width.toFloat(), height.toFloat()), true, false, android.graphics.Color.WHITE, android.graphics.Color.WHITE) }
        b
    }

    override fun render(index: Int, widthPx: Int): PageBitmap {
        val b = renderBitmap(index, widthPx)
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val out = ByteArray(px.size * 4)
        for (i in px.indices) { val c = px[i]; out[i * 4] = c.toByte(); out[i * 4 + 1] = (c shr 8).toByte(); out[i * 4 + 2] = (c shr 16).toByte(); out[i * 4 + 3] = (c ushr 24).toByte() }
        return PageBitmap(b.width, b.height, out).also { b.recycle() }
    }

    override fun text(index: Int): String = PdfiumThread.run {
        doc.openPage(index)!!.use { p -> p.openTextPage().use { t -> t.textPageGetText(0, t.textPageCountChars()).orEmpty() } }
    }

    /** A page-space box as fractions of the shown page (origin top-left), using PDFium's own mapping so crop and turn are applied. */
    private fun PdfPage.fractions(r: RectF, devW: Int, devH: Int): PageRect {
        val d = mapRectToDevice(0, 0, devW, devH, 0, r)
        fun c(f: Float) = f.coerceIn(0f, 1f)
        return PageRect(c(minOf(d.left, d.right) / devW.toFloat()), c(minOf(d.top, d.bottom) / devH.toFloat()),
            c(maxOf(d.left, d.right) / devW.toFloat()), c(maxOf(d.top, d.bottom) / devH.toFloat()))
    }

    /** A large made-up screen to map onto, so whole-pixel rounding is far below a character's size. */
    private fun device(index: Int): Pair<Int, Int> = sizes[index].let { s -> DEVICE to maxOf(1, (DEVICE * s.heightPt / s.widthPt).toInt()) }

    override fun chars(index: Int): PageChars {
        val (codes, boxes) = rawChars(index)
        val rects = List(codes.size) { i -> PageRect(boxes[i * 4], 1f - boxes[i * 4 + 3], boxes[i * 4 + 2], 1f - boxes[i * 4 + 1]) }
        return PageChars(codes, rects, lineIds(codes, boxes, codes.size))
    }

    /**
     * Every character on the page and its box as fractions of the shown page, but with y pointing UP (left, bottom, right, top),
     * the layout pdf-core's [findMatches] and [lineIds] expect.
     */
    private fun rawChars(index: Int): Pair<IntArray, FloatArray> = PdfiumThread.run {
        val (w, h) = device(index)
        doc.openPage(index)!!.use { p ->
            p.openTextPage().use { t ->
                val n = maxOf(0, t.textPageCountChars())
                val codes = IntArray(n); val boxes = FloatArray(n * 4)
                for (i in 0 until n) {
                    codes[i] = t.textPageGetUnicode(i).code
                    val r = t.textPageGetCharBox(i) ?: continue
                    val f = p.fractions(r, w, h)
                    boxes[i * 4] = f.left; boxes[i * 4 + 1] = 1f - f.bottom; boxes[i * 4 + 2] = f.right; boxes[i * 4 + 3] = 1f - f.top
                }
                codes to boxes
            }
        }
    }

    override fun search(index: Int, query: String): PageSearch {
        // A quick look at the page's text first, so pages without the words cost one call instead of one per character
        val plain = text(index)
        val hasText = plain.any { it.code > 32 }
        if (!hasText) return PageSearch(false, emptyList())
        val q = normaliseQuery(query)
        if (q.isEmpty() || !normaliseQuery(plain).contains(q)) return PageSearch(true, emptyList())
        val (codes, boxes) = rawChars(index)
        val matches = findMatches(codes, boxes, codes.size, query).map { m ->
            TextMatch(m.snippet, m.matchStart, m.matchEnd, m.lines.map { b -> PageRect(b[0], 1f - b[3], b[2], 1f - b[1]) })
        }
        return PageSearch(true, matches)
    }

    override fun links(index: Int): List<PageLink> = PdfiumThread.run {
        val (w, h) = device(index)
        doc.openPage(index)!!.use { p ->
            p.getPageLinks().mapNotNull { l ->
                val dest = l.destPageIdx?.takeIf { it in 0 until pageCount }
                val uri = l.uri?.takeIf { it.isNotBlank() }
                if (dest == null && uri == null) return@mapNotNull null
                val f = p.fractions(l.bounds, w, h)
                PageLink(f.left, f.top, f.right, f.bottom, if (dest != null) null else uri, dest)
            }
        }
    }

    override fun outline(): List<OutlineItem> = PdfiumThread.run {
        fun convert(b: io.legere.pdfiumandroid.api.Bookmark): OutlineItem =
            OutlineItem(b.title.orEmpty().trim(), b.pageIdx.toInt().takeIf { it in 0 until pageCount }, b.children.map { convert(it) })
        doc.getTableOfContents().map { convert(it) }
    }

    // Arrive with the editing engine (PdfBox-Android) in round 2. PDFium already draws notes and filled-in forms on the page.
    override fun notes(index: Int): List<NoteInfo> = emptyList()
    override fun allNotes(): List<NoteInfo> = emptyList()
    override fun notePicture(id: String): ByteArray? = null
    override fun formFields(): List<FormField> = emptyList()
    override fun signatureBoxes(): List<FormField> = emptyList()
    override fun textRuns(index: Int): List<TextRun> = emptyList()
    override fun checkTextEdit(index: Int, runId: String, newText: String): TextEditCheck =
        throw UnsupportedOperationException("Editing text is not on the phone yet.")

    override fun close() {
        if (closed) return
        closed = true
        PdfiumThread.run { doc.close() }
        runCatching { fd.close() }
    }
}

private const val DEVICE = 100_000
