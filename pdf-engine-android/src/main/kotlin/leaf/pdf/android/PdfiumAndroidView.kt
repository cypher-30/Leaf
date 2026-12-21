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
 * Read side of a PDF on the phone: PDFium (pdfiumandroid). Implements pdf-core's [PdfView] so phone and Windows share the same interface.
 * Opened by the engine for each version of a document ([openFile]); notes, form fields and text runs are read from that version's file
 * with the shared engine code (PdfBox-Android), as on Windows.
 */
class PdfiumAndroidView private constructor(
    private val fd: ParcelFileDescriptor,
    private val doc: PdfDocument,
    /** The file behind this view when Leaf's engine opened it: notes, form fields and text runs are read from it with PDFBox. */
    private val file: java.io.File? = null,
) : PdfView {

    companion object {
        @Volatile private var core: PdfiumCore? = null
        private fun core(context: Context): PdfiumCore = core ?: synchronized(this) { core ?: PdfiumCore(context.applicationContext).also { core = it } }

        /**
         * Opens one version of a document Leaf's engine holds. Throws [PasswordNeeded] for a locked file: the engine then opens it again
         * with the password as an unlocked copy.
         */
        fun openFile(context: Context, file: java.io.File): PdfiumAndroidView = PdfiumThread.run {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val doc = try { core(context).newDocument(fd) }
                catch (e: PdfPasswordException) { fd.close(); throw PasswordNeeded(wrong = false) }
                catch (e: Throwable) { fd.close(); throw e }
            PdfiumAndroidView(fd, doc, file)
        }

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

    /**
     * Runs [f] on the PDFium thread, refusing once this view is closed: an edit replaces the document's view and closes the old one,
     * and a picture still being drawn for the old one must stop cleanly instead of reading freed PDFium memory.
     */
    private fun <T> live(f: () -> T): T = PdfiumThread.run { check(!closed) { "This version of the document was replaced." }; f() }

    override val pageCount: Int = live { doc.getPageCount() }

    /**
     * pdfiumandroid gives page sizes in whole points (A4 comes back 595 x 841, not 595.28 x 841.89). The crop box has the fractions:
     * used, turned with the page, when it agrees with the whole-point size; otherwise (no usable box) the whole points are kept.
     */
    /** PDFium answers a box the page does not have with an empty or -1 box. */
    private fun usable(r: android.graphics.RectF?): Boolean = r != null && kotlin.math.abs(r.right - r.left) > 1f && kotlin.math.abs(r.top - r.bottom) > 1f

    private fun exactSize(wInt: Int, hInt: Int, box: android.graphics.RectF?, rotation: Int): PageSize {
        if (box == null) return PageSize(wInt.toFloat(), hInt.toFloat())
        var w = kotlin.math.abs(box.right - box.left); var h = kotlin.math.abs(box.top - box.bottom)
        if (rotation % 2 == 1) { val t = w; w = h; h = t }
        return if (kotlin.math.abs(w - wInt) <= 1f && kotlin.math.abs(h - hInt) <= 1f) PageSize(w, h) else PageSize(wInt.toFloat(), hInt.toFloat())
    }

    /** Page sizes in points as shown (turn applied), read once: the reader lays out every page from these. */
    private val sizes: List<PageSize> = live {
        List(pageCount) { i -> doc.openPage(i)!!.use { p -> exactSize(p.getPageWidthPoint(), p.getPageHeightPoint(), p.getPageCropBox().takeIf(::usable) ?: p.getPageMediaBox(), p.getPageRotation()) } }
    }

    override fun pageSize(index: Int): PageSize = sizes[index]

    /**
     * Draws page [index] [widthPx] pixels wide into a new bitmap, white behind the page. Notes and form contents are drawn too.
     * Blocks; call off the main thread.
     */
    fun renderBitmap(index: Int, widthPx: Int): Bitmap {
        val b = live {
            val s = sizes[index]
            val h = maxOf(1, (widthPx * s.heightPt / s.widthPt).toInt())
            val b = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            doc.openPage(index)!!.use { p -> p.renderPageBitmap(b, 0, 0, widthPx, h, true, false, android.graphics.Color.WHITE, android.graphics.Color.WHITE) }
            b
        }
        pictures.apply(index, b, b.width.toFloat(), b.height.toFloat()) // Leaf's pictures back over form fields (outside the PDFium thread)
        return b
    }

    /** Leaf's own pictures, drawn again over form fields (PDFium draws fields last). */
    private val pictures = PictureOverlayAndroid(file)

    /**
     * Draws only part of page [index], for sharp text when zoomed in: the page is laid out [pageWidthPx] pixels wide and the part
     * from ([left], [top]) that is [width] x [height] pixels is returned. Blocks; call off the main thread.
     */
    fun renderPart(index: Int, pageWidthPx: Float, left: Int, top: Int, width: Int, height: Int): Bitmap {
        val s = sizes[index]
        val scale = pageWidthPx / s.widthPt
        val b = live {
            val b = Bitmap.createBitmap(maxOf(1, width), maxOf(1, height), Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            val m = Matrix().apply { postScale(scale, scale); postTranslate(-left.toFloat(), -top.toFloat()) }
            doc.openPage(index)!!.use { p -> p.renderPageBitmap(b, m, RectF(0f, 0f, width.toFloat(), height.toFloat()), true, false, android.graphics.Color.WHITE, android.graphics.Color.WHITE) }
            b
        }
        pictures.apply(index, b, pageWidthPx, s.heightPt * scale, left, top)
        return b
    }

    override fun render(index: Int, widthPx: Int): PageBitmap {
        val b = renderBitmap(index, widthPx)
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val out = ByteArray(px.size * 4)
        // the same byte order as Windows' PDFium pages: red, green, blue, then alpha
        for (i in px.indices) { val c = px[i]; out[i * 4] = (c shr 16).toByte(); out[i * 4 + 1] = (c shr 8).toByte(); out[i * 4 + 2] = c.toByte(); out[i * 4 + 3] = (c ushr 24).toByte() }
        return PageBitmap(b.width, b.height, out).also { b.recycle() }
    }

    override fun text(index: Int): String = live {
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

    override fun chars(index: Int): PageChars = live {
        val (w, h) = device(index)
        doc.openPage(index)!!.use { p ->
            val (codes, boxes) = rawChars(p)
            val rects = List(codes.size) { i -> p.fractions(userRect(boxes, i), w, h) }
            PageChars(codes, rects, lineIds(codes, boxes, codes.size))
        }
    }

    /** Box [i] of [boxes] (left, bottom, right, top in the page's own space) as a RectF with two opposite corners. */
    private fun userRect(boxes: FloatArray, i: Int) = RectF(boxes[i * 4], boxes[i * 4 + 3], boxes[i * 4 + 2], boxes[i * 4 + 1])

    /**
     * Every character on page [p] and its box in the page's own space, y pointing up (left, bottom, right, top), as on Windows:
     * words are grouped into lines BEFORE the page's turn is applied, so a turned page still gives one box per line.
     */
    private fun rawChars(p: PdfPage): Pair<IntArray, FloatArray> = p.openTextPage().use { t ->
        val n = maxOf(0, t.textPageCountChars())
        val codes = IntArray(n); val boxes = FloatArray(n * 4)
        for (i in 0 until n) {
            codes[i] = t.textPageGetUnicode(i).code
            val r = t.textPageGetCharBox(i) ?: continue
            boxes[i * 4] = minOf(r.left, r.right); boxes[i * 4 + 1] = minOf(r.top, r.bottom)
            boxes[i * 4 + 2] = maxOf(r.left, r.right); boxes[i * 4 + 3] = maxOf(r.top, r.bottom)
        }
        codes to boxes
    }

    override fun search(index: Int, query: String): PageSearch {
        // A quick look at the page's text first, so pages without the words cost one call instead of one per character
        val plain = text(index)
        val hasText = plain.any { it.code > 32 }
        if (!hasText) return PageSearch(false, emptyList())
        val q = normaliseQuery(query)
        if (q.isEmpty() || !normaliseQuery(plain).contains(q)) return PageSearch(true, emptyList())
        return live {
            val (w, h) = device(index)
            doc.openPage(index)!!.use { p ->
                val (codes, boxes) = rawChars(p)
                PageSearch(true, findMatches(codes, boxes, codes.size, query).map { m ->
                    TextMatch(m.snippet, m.matchStart, m.matchEnd, m.lines.map { b -> p.fractions(RectF(b[0], b[3], b[2], b[1]), w, h) })
                })
            }
        }
    }

    override fun links(index: Int): List<PageLink> = live {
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

    override fun outline(): List<OutlineItem> = live {
        fun convert(b: io.legere.pdfiumandroid.api.Bookmark): OutlineItem =
            OutlineItem(b.title.orEmpty().trim(), b.pageIdx.toInt().takeIf { it in 0 until pageCount }, b.children.map { convert(it) })
        doc.getTableOfContents().map { convert(it) }
    }

    // Read with PDFBox (the shared engine code) from the version's file, as on Windows. A view opened straight from a file descriptor
    // (no engine document behind it) has none of these.
    private fun <T> withPdf(none: T, f: (com.tom_roush.pdfbox.pdmodel.PDDocument) -> T): T =
        file?.let { com.tom_roush.pdfbox.pdmodel.PDDocument.load(it).use(f) } ?: none

    override fun notes(index: Int): List<NoteInfo> = withMarkedText(withPdf(emptyList()) { d -> leaf.pdf.jvm.NoteReader.read(d.getPage(index), index) })
    override fun allNotes(): List<NoteInfo> = withMarkedText(withPdf(emptyList()) { d -> d.pages.flatMapIndexed { i, p -> leaf.pdf.jvm.NoteReader.read(p, i) } })
    override fun notePicture(id: String): ByteArray? = withPdf(null) { d ->
        val (page, a) = leaf.pdf.jvm.NoteWriter.find(d, id) ?: return@withPdf null
        leaf.pdf.jvm.NotePicture.upright(a, leaf.pdf.jvm.PageFrame(page).turn)
    }
    override fun formFields(): List<FormField> = withPdf(emptyList()) { d -> leaf.pdf.jvm.FormReader.read(d) }
    override fun signatureBoxes(): List<FormField> = withPdf(emptyList()) { d -> leaf.pdf.jvm.FormReader.read(d, signatures = true) }
    override fun textRuns(index: Int): List<TextRun> = withPdf(emptyList()) { d -> leaf.pdf.jvm.TextRuns.read(d, index) }
    override fun checkTextEdit(index: Int, runId: String, newText: String): TextEditCheck =
        file?.let { f -> com.tom_roush.pdfbox.pdmodel.PDDocument.load(f).use { d -> leaf.pdf.jvm.TextRuns.check(d, index, runId, newText) } }
            ?: throw UnsupportedOperationException("This view has no file to edit.")

    /** Highlights, underlines and strikethroughs are listed by the words they cover: the characters whose middle lies inside a quad. */
    private fun withMarkedText(raw: List<leaf.pdf.jvm.NoteReader.Raw>): List<NoteInfo> {
        val charsOf = HashMap<Int, Pair<IntArray, FloatArray>>()
        return raw.map { r ->
            if (r.quads.isEmpty() || r.info.text.isNotBlank()) r.info
            else {
                val (codes, boxes) = charsOf.getOrPut(r.info.page) { live { doc.openPage(r.info.page)!!.use { rawChars(it) } } }
                val sb = StringBuilder()
                for (i in codes.indices) {
                    val mx = (boxes[i * 4] + boxes[i * 4 + 2]) / 2; val my = (boxes[i * 4 + 1] + boxes[i * 4 + 3]) / 2
                    if (r.quads.any { mx >= it[0] && mx <= it[2] && my >= it[1] && my <= it[3] }) sb.appendCodePoint(codes[i].coerceAtLeast(32))
                }
                NoteInfo(r.info.id, r.info.page, r.info.kind, r.info.colour, sb.toString().replace(Regex("\\s+"), " ").trim(), r.info.bounds)
            }
        }
    }

    override fun close() {
        if (closed) return
        PdfiumThread.run { closed = true; doc.close() }
        runCatching { fd.close() }
    }
}

private const val DEVICE = 100_000
