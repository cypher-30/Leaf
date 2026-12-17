package leaf.pdf.jvm

import leaf.pdf.OutlineItem
import leaf.pdf.PageBitmap
import leaf.pdf.PageLink
import leaf.pdf.PageRect
import leaf.pdf.PageSearch
import leaf.pdf.TextMatch
import leaf.pdf.PageSize
import leaf.pdf.PdfView
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.File
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * PDFium-backed view of one immutable snapshot file. The file is memory-mapped and PDFium reads it in place, so a
 * 400 MB scan costs address space, not heap (a probe opened it in 33 ms with no 400 MB copy). All native calls run on a
 * single thread shared by every view (see [PdfiumThread]): spike 1 crashed the JVM with several handles rendering a large scan.
 * Page sizes are read once up front (cheap) so the UI can lay out the whole scroll area before anything renders.
 * On Windows a mapped file cannot be replaced or deleted, so [close] unmaps it, and only after PDFium has let go.
 */
internal class PdfiumView(private val file: File) : PdfView {
    private val exec get() = PdfiumThread.executor

    @Volatile private var closed = false

    /** Runs on the PDFium thread. After [close] every call fails with a plain error instead of touching freed native memory. */
    private fun <T> onPdfium(f: () -> T): T = try {
        exec.submit(Callable { check(!closed) { "This document was closed" }; f() }).get()
    } catch (e: ExecutionException) { throw e.cause ?: e }

    /** Crop box origin and size plus /Rotate for one page: gives the displayed size, and places links (PDFium reports link boxes in raw page space). */
    private class Geometry(val x0: Float, val y0: Float, val w: Float, val h: Float, val rotation: Int) {
        val turned get() = rotation == 90 || rotation == 270
    }

    private class Opened(val map: MappedByteBuffer, val geometry: List<Geometry>)

    /** Only touched on the PDFium thread. */
    private var doc = 0L
    private var form = 0L
    private var rendersSinceOpen = 0

    private fun openHandles(map: MappedByteBuffer, size: Long) {
        doc = PdfiumNative.openMemory(PdfiumNative.addressOf(map), size)
        require(doc != 0L) { "PDFium could not open this file" }
        // Form environment: without it PDFium draws page content but not form fields. Closed before the document.
        form = PdfiumNative.initForm(doc)
        rendersSinceOpen = 0
    }

    private fun closeHandles() {
        if (form != 0L) PdfiumNative.closeForm(form)
        if (doc != 0L) PdfiumNative.closeDoc(doc)
        form = 0L; doc = 0L
    }

    private val opened: Opened = run {
        val size = file.length()
        require(size > 0) { "This file is empty" }
        require(size <= Int.MAX_VALUE) { "This file is larger than 2 GB, which Leaf cannot open yet" }
        val map = FileChannel.open(file.toPath(), StandardOpenOption.READ).use { it.map(FileChannel.MapMode.READ_ONLY, 0, size) }
        // PDFBox reading the page boxes and PDFium starting up (loading its native library) are independent: do them side by side.
        val boxes = CompletableFuture.supplyAsync { pdfBoxGeometry() }
        try {
            onPdfium { openHandles(map, size) }
            val count = onPdfium { PdfiumNative.pageCount(doc) }
            Opened(map, readGeometry(count, boxes.get()))
        } catch (t: Throwable) {
            // Same order as close(): form, document, then unmap.
            try { exec.submit { closeHandles() }.get() } catch (_: Throwable) {}
            PdfiumNative.unmap(map)
            throw t
        }
    }
    private val geometry get() = opened.geometry
    override val pageCount: Int get() = geometry.size

    /**
     * Page sizes come from PDFBox, which only reads the page dictionaries. PDFium's loadPage parses the page and, on a scan, loads
     * the whole image into its cache for good (a 409 MB scan used 1.1 GB just from reading all 120 sizes). If PDFBox cannot read
     * the file or disagrees on the page count, fall back to PDFium for the sizes.
     */
    private fun pdfBoxGeometry(): List<Geometry>? = try {
        Loader.loadPDF(file).use { d ->
            d.pages.map { pg -> val c = pg.cropBox; Geometry(c.lowerLeftX, c.lowerLeftY, c.width, c.height, ((pg.rotation % 360) + 360) % 360) }
        }
    } catch (_: Exception) { null }

    private fun readGeometry(count: Int, viaPdfBox: List<Geometry>?): List<Geometry> {
        if (viaPdfBox != null && viaPdfBox.size == count && viaPdfBox.all { it.w > 0f && it.h > 0f }) return viaPdfBox
        return onPdfium {
            List(count) { i ->
                val p = PdfiumNative.loadPage(doc, i)
                Geometry(0f, 0f, PdfiumNative.width(p), PdfiumNative.height(p), 0).also { PdfiumNative.closePage(p) }
            }
        }
    }

    /**
     * PDFium keeps what it parsed for every page it has touched until the document handle is closed, which for scans means
     * most of the file. Re-opening the handle is cheap (the file is already mapped), so do it every few renders.
     */
    private fun recycleIfNeeded() {
        if (++rendersSinceOpen < RECYCLE_EVERY) return
        closeHandles()
        openHandles(opened.map, opened.map.capacity().toLong())
    }

    override fun pageSize(index: Int): PageSize = geometry[index].let { if (it.turned) PageSize(it.h, it.w) else PageSize(it.w, it.h) }

    /** Leaf's own pictures drawn over the form fields, which PDFium would otherwise draw on top of them. */
    private val pictures = PictureOverlay(file)

    override fun render(index: Int, widthPx: Int): PageBitmap = onPdfium {
        recycleIfNeeded()
        val s = pageSize(index)
        val h = maxOf(1, (widthPx * s.heightPt / s.widthPt).toInt())
        val p = PdfiumNative.loadPage(doc, index)
        val out = try { PdfiumNative.renderWithForm(p, form, widthPx, h) } finally { PdfiumNative.closePage(p) }
        PageBitmap(widthPx, h, out?.let { pictures.apply(index, it, widthPx, h) } ?: ByteArray(widthPx * h * 4) { 0xFF.toByte() })
    }

    override fun text(index: Int): String = onPdfium {
        recycleIfNeeded()
        val p = PdfiumNative.loadPage(doc, index)
        try { PdfiumNative.text(p) ?: "" } finally { PdfiumNative.closePage(p) }
    }

    override fun search(index: Int, query: String): PageSearch {
        val chars = onPdfium {
            recycleIfNeeded()
            val p = PdfiumNative.loadPage(doc, index)
            try { PdfiumNative.chars(p) } finally { PdfiumNative.closePage(p) }
        }
        val hasText = (0 until chars.count).any { chars.codes[it] > 32 }
        if (!hasText) return PageSearch(false, emptyList())
        val g = geometry[index]
        val matches = findMatches(chars.codes, chars.boxes, chars.count, query).map { m ->
            TextMatch(m.snippet, m.matchStart, m.matchEnd, m.lines.map { b ->
                val l = normaliseLink(b[0], b[1], b[2], b[3], g.x0, g.y0, g.w, g.h, g.rotation, null, null)
                PageRect(l.left, l.top, l.right, l.bottom)
            })
        }
        return PageSearch(true, matches)
    }

    override fun chars(index: Int): leaf.pdf.PageChars {
        val chars = onPdfium {
            recycleIfNeeded()
            val p = PdfiumNative.loadPage(doc, index)
            try { PdfiumNative.chars(p) } finally { PdfiumNative.closePage(p) }
        }
        val g = geometry[index]
        val boxes = List(chars.count) { i ->
            val l = normaliseLink(chars.boxes[i * 4], chars.boxes[i * 4 + 1], chars.boxes[i * 4 + 2], chars.boxes[i * 4 + 3], g.x0, g.y0, g.w, g.h, g.rotation, null, null)
            PageRect(l.left, l.top, l.right, l.bottom)
        }
        return leaf.pdf.PageChars(chars.codes.copyOf(chars.count), boxes, lineIds(chars.codes, chars.boxes, chars.count))
    }

    override fun notes(index: Int): List<leaf.pdf.NoteInfo> =
        withMarkedText(Loader.loadPDF(file).use { d -> NoteReader.read(d.getPage(index), index) })

    override fun notePicture(id: String): ByteArray? = Loader.loadPDF(file).use { d ->
        val (page, a) = NoteWriter.find(d, id) ?: return@use null
        NotePicture.upright(a, PageFrame(page).turn)
    }

    override fun formFields(): List<leaf.pdf.FormField> = Loader.loadPDF(file).use { d -> FormReader.read(d) }
    override fun signatureBoxes(): List<leaf.pdf.FormField> = Loader.loadPDF(file).use { d -> FormReader.read(d, signatures = true) }

    override fun textRuns(index: Int): List<leaf.pdf.TextRun> = Loader.loadPDF(file).use { d -> TextRuns.read(d, index) }

    override fun checkTextEdit(index: Int, runId: String, newText: String): leaf.pdf.TextEditCheck =
        Loader.loadPDF(file).use { d -> TextRuns.check(d, index, runId, newText) }

    override fun allNotes(): List<leaf.pdf.NoteInfo> =
        withMarkedText(Loader.loadPDF(file).use { d -> d.pages.flatMapIndexed { i, p -> NoteReader.read(p, i) } })

    /** Highlights, underlines and strikethroughs are listed by the words they cover: the characters whose middle lies inside a quad. */
    private fun withMarkedText(raw: List<NoteReader.Raw>): List<leaf.pdf.NoteInfo> {
        val charsOf = HashMap<Int, PdfiumNative.RawChars>()
        return raw.map { r ->
            if (r.quads.isEmpty() || r.info.text.isNotBlank()) r.info
            else {
                val c = charsOf.getOrPut(r.info.page) {
                    onPdfium {
                        recycleIfNeeded()
                        val p = PdfiumNative.loadPage(doc, r.info.page)
                        try { PdfiumNative.chars(p) } finally { PdfiumNative.closePage(p) }
                    }
                }
                val sb = StringBuilder()
                for (i in 0 until c.count) {
                    val mx = (c.boxes[i * 4] + c.boxes[i * 4 + 2]) / 2; val my = (c.boxes[i * 4 + 1] + c.boxes[i * 4 + 3]) / 2
                    if (r.quads.any { mx >= it[0] && mx <= it[2] && my >= it[1] && my <= it[3] }) sb.appendCodePoint(c.codes[i].coerceAtLeast(32))
                }
                leaf.pdf.NoteInfo(r.info.id, r.info.page, r.info.kind, r.info.colour, sb.toString().replace(Regex("\\s+"), " ").trim(), r.info.bounds)
            }
        }
    }

    override fun links(index: Int): List<PageLink> {
        val raw = onPdfium {
            recycleIfNeeded()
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
    override fun outline(): List<OutlineItem> = Loader.loadPDF(file).use { d ->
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

    /**
     * Order matters: form, then document, on the PDFium thread (waited for), then stop the thread, and only then unmap.
     * Unmapping while PDFium can still read the file would crash the JVM; any call arriving later fails with a plain error.
     */
    override fun close() {
        if (closed) return
        try {
            exec.submit { closed = true; closeHandles() }.get()
        } finally {
            PdfiumNative.unmap(opened.map)
        }
    }
}

/** Pages touched before the PDFium document handle is re-opened to free what it cached (see recycleIfNeeded). */
private const val RECYCLE_EVERY = 12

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

/**
 * The one thread every PDFium call in the process runs on, shared by all views. PDFium is not safe to call from two threads at
 * once even for different documents: during an edit the old and the new version are both alive, and giving each its own thread
 * crashed the JVM inside pdfium.dll (found by a stress test that reads while editing).
 */
internal object PdfiumThread {
    val executor: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "pdfium").apply { isDaemon = true } }
}
