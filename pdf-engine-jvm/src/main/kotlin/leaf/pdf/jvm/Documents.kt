package leaf.pdf.jvm

import leaf.pdf.PdfDocument
import leaf.pdf.PdfView
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object Pdf {
    /**
     * Loads PDFium, PDFBox and the work-folder code with a throwaway one-page document, so the first real open (which the user is
     * waiting for) does not pay for it. Meant for a background thread while the splash plays; never throws.
     */
    fun warmUp() {
        try {
            val bytes = java.io.ByteArrayOutputStream().also { out ->
                org.apache.pdfbox.pdmodel.PDDocument().use { d -> d.addPage(org.apache.pdfbox.pdmodel.PDPage()); d.save(out) }
            }.toByteArray()
            open("warm-up.pdf", bytes).use { it.view.render(0, 64) }
        } catch (_: Throwable) { /* the real open reports any real problem */ }
    }

    /** Open a file. Throws if the file is not a readable PDF (the UI shows a plain-language error). */
    fun open(file: File): PdfDocument {
        WorkDir.sweepStale()
        val work = WorkDir()
        try { return LeafDocument(file, Snapshot(file, owned = false), file.name, work) } catch (t: Throwable) { work.delete(); throw t }
    }

    /**
     * Opens a password-protected [file]. Leaf works on an unprotected in-memory copy, so the document has no file: Save is refused and
     * Save a copy writes it without the password (the original is never changed). Throws "That password is not right." for a wrong password.
     */
    fun openProtected(file: File, password: String): PdfDocument = open(file.name, PdfProtect.unlockedBytes(file, password), copyLimited = PdfProtect.copyLimited(file, password))

    /**
     * Opens the safety copy [recovered] of [original] (the file as it is on disk now) as that file with its unsaved changes back: the open
     * version is [recovered], the saved version is [original], so Save writes the changes into it and Undo goes back to what is on disk.
     * With [original] null it opens as a working copy with no file (Save a copy only).
     */
    fun openRecovered(original: File?, recovered: File, name: String): PdfDocument {
        WorkDir.sweepStale()
        val work = WorkDir()
        try {
            val f = work.newFile()
            try { Files.createLink(f.toPath(), recovered.toPath()) } catch (_: Exception) { Files.copy(recovered.toPath(), f.toPath()) }
            return LeafDocument(original, Snapshot(f, owned = true), name, work, savedVersion = original?.let { Snapshot(it, owned = false) })
        } catch (t: Throwable) { work.delete(); throw t }
    }

    /** Open from bytes (tests, recovery). The document has no file, so Save is refused and only Save a copy works. */
    fun open(name: String, bytes: ByteArray, copyLimited: Boolean = false): PdfDocument {
        WorkDir.sweepStale()
        val work = WorkDir()
        try {
            val f = work.newFile().also { it.writeBytes(bytes) }
            return LeafDocument(null, Snapshot(f, owned = true), name, work, copyLimited = copyLimited)
        } catch (t: Throwable) { work.delete(); throw t }
    }
}

/** One version of the document, as a file. [owned] files live in the work folder and are deleted when dropped; the user's own file is never deleted. */
internal class Snapshot(var file: File, var owned: Boolean) {
    fun size(): Long = file.length()
    fun dispose() { if (owned) file.delete() }
}

/**
 * Where snapshot files live while a document is open: `<temp>/leaf-work/<pid>-<n>/` (on the phone in Leaf's own files, see [workRoot]). Removed on close; folders left behind by a
 * process that died (crash, power cut) are removed at the next start. Snapshots are files, not byte arrays, so a 400 MB scan
 * and its undo history cost disk space instead of heap.
 */
internal class WorkDir {
    val dir: File = File(root, "${currentPid()}-${System.nanoTime()}").also { it.mkdirs() }
    private var n = 0
    fun newFile(): File = File(dir, "snap-${n++}.pdf")
    fun delete() { dir.deleteRecursively() }

    companion object {
        private val root by lazy { workRoot() }
        private var swept = false

        @Synchronized fun sweepStale() {
            if (swept) return
            swept = true
            root.listFiles()?.forEach { d ->
                val pid = d.name.substringBefore('-').toLongOrNull() ?: return@forEach
                if (pid != currentPid() && !isProcessAlive(pid)) d.deleteRecursively()
            }
        }
    }
}

/**
 * Each edit loads the current snapshot file into PDFBox, changes it, and writes the next snapshot file. Undo and redo move
 * between snapshots. History is limited by count ([MAX_HISTORY]) and by disk use ([HISTORY_BUDGET]).
 * Known limits, to be improved: every edit rewrites the whole file (incremental saves would be faster for big scans), and
 * files over 2 GB cannot be mapped yet.
 */
internal class LeafDocument(private val file: File?, initial: Snapshot, name: String?, private val work: WorkDir, savedVersion: Snapshot? = null, override val copyLimited: Boolean = false) : PdfDocument {
    override val sourceName: String = file?.name ?: name ?: "Untitled.pdf"
    private var current = initial
    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var saved: Snapshot = savedVersion ?: initial
    /** While a live text draft shows: the version it was made from (the draft itself is [current]). */
    private var liveBase: Snapshot? = null
    private var pdfView: PdfView = openView(initial.file)
    private var closed = false

    init { if (savedVersion != null) undoStack.addLast(savedVersion) } // Undo goes back to what is on disk

    /**
     * Edits run on one background thread while the UI keeps reading (view, dirty, canUndo, revision), so the state below is
     * only changed under [lock] and only read under it. The slow work (PDFBox rewrite, mapping the new file) happens outside it.
     */
    private val lock = Any()

    override val view: PdfView get() = synchronized(lock) { pdfView }
    override val canUndo get() = synchronized(lock) { undoStack.isNotEmpty() }
    override val canRedo get() = synchronized(lock) { redoStack.isNotEmpty() }
    override val dirty get() = synchronized(lock) { current !== saved }
    override val revision get() = synchronized(lock) { revisionCount }
    private var revisionCount = 0

    /** Makes [next] the open version with [newView] (already open), then lets go of the old view. [bookkeeping] edits the stacks. */
    private fun install(next: Snapshot, newView: PdfView, bookkeeping: () -> Unit) {
        val old = synchronized(lock) {
            val o = pdfView
            pdfView = newView; current = next; revisionCount++
            bookkeeping()
            o
        }
        old.close() // outside the lock: waits for PDFium
    }

    private fun edit(change: (PDDocument) -> Unit) = editWith { d, _ -> change(d) }

    /**
     * An edit that only adds or rearranges (turn or move pages, add notes, marks, links, form boxes, the contents list, crop boxes): on a big
     * file its new version is the old bytes with the changed objects appended (an incremental update), not a whole new file. Edits that take
     * something away or replace it (delete, redact, erase, edit text, form answers, document details...) use [edit]: an appended version keeps
     * the old objects inside the file, and those must really be gone.
     */
    private fun add(change: (PDDocument) -> Unit) = editWith(appendable = true) { d, _ -> change(d) }

    /** True when the file has limits (it is encrypted, opened without its owner password): PDFBox cannot write it back without them. */
    private val hasLimits: Boolean by lazy { runCatching { Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(initial.file), "").use { it.isEncrypted } }.getOrDefault(false) }
    @Volatile private var ownerPassword: String? = null

    override fun unlockForEditing(ownerPassword: String): Boolean {
        if (!hasLimits) return true
        val src = synchronized(lock) { current.file }
        val ok = runCatching { Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(src), ownerPassword).use { it.currentAccessPermission.isOwnerPermission } }.getOrDefault(false)
        if (ok) this.ownerPassword = ownerPassword
        return ok
    }

    /** Opens a version for changing: a file with limits needs its owner password first ([leaf.pdf.EDIT_LIMITED]). */
    private fun loadForEdit(f: File): PDDocument {
        if (!hasLimits) return Loader.loadPDF(f)
        val pw = ownerPassword ?: throw IllegalArgumentException(leaf.pdf.EDIT_LIMITED)
        return Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(f), pw)
    }

    /** Writes a changed version; a file with limits keeps the same limits and owner password. */
    private fun saveEdited(d: PDDocument, f: File) {
        if (d.isEncrypted) PdfProtect.keepLimits(d, ownerPassword)
        d.save(f)
    }

    /** Whether an [appendable] edit of [before] is written as an incremental update: big files only (small ones are rewritten as always), never a file with limits. */
    private fun appends(before: Snapshot): Boolean = APPENDING_ALLOWED && !hasLimits && before.size() >= appendFrom()

    /**
     * Like [edit], for changes that read from other documents: whatever is added to the list stays open until the new version is saved, then is closed.
     * [appendable]: see [add]. If appending fails (PDFBox cannot write the update, or PDFium cannot read the result), the same change is made again and
     * the whole file written, so an edit never fails just because appending did.
     */
    private fun editWith(appendable: Boolean = false, change: (PDDocument, MutableList<AutoCloseable>) -> Unit) {
        synchronized(lock) { liveBase = null } // a change on top of a draft keeps the draft as the step before it
        val before = current
        var append = appendable && appends(before)
        while (true) {
            val nextFile = work.newFile()
            val next = Snapshot(nextFile, owned = true)
            var newView: PdfView? = null
            try {
                val openUntilSaved = ArrayList<AutoCloseable>()
                try {
                    (if (append) Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadMemoryMappedFile(before.file)) else loadForEdit(before.file)).use { d ->
                        change(d, openUntilSaved)
                        if (append) {
                            try { Files.copy(before.file.toPath(), nextFile.toPath(), StandardCopyOption.REPLACE_EXISTING); TailOnly(before.size(), java.io.BufferedOutputStream(java.io.FileOutputStream(nextFile, true), 1 shl 16)).use { d.saveIncremental(it) } }
                            catch (e: java.io.IOException) { lastAppendFailure = e; append = false; saveEdited(d, nextFile) }
                            catch (e: IllegalStateException) { lastAppendFailure = e; append = false; saveEdited(d, nextFile) }
                        } else saveEdited(d, nextFile)
                    }
                } finally { openUntilSaved.forEach { runCatching { it.close() } } }
                newView = try { openView(nextFile) } // open first: if the edit produced something unreadable we keep the old state
                catch (t: Throwable) { if (!append) throw t; lastAppendFailure = t; next.dispose(); append = false; continue } // write it whole instead
                lastEditAppended = append
                install(next, newView) {
                    undoStack.addLast(before)
                    redoStack.forEach { it.dispose() }; redoStack.clear()
                    trimHistory()
                }
                return
            } catch (t: Throwable) { newView?.let { runCatching { it.close() } }; next.dispose(); throw t }
        }
    }

    /** For tests and timing: whether the last edit was appended, and why appending last fell back to a whole write. */
    @Volatile internal var lastEditAppended = false
    @Volatile internal var lastAppendFailure: Throwable? = null
        set(v) { field = v; if (v != null) System.err.println("leaf: appending an edit failed, the whole file was written instead: ${v.javaClass.simpleName}: ${v.message}") }

    /**
     * PDFBox writes an appended version as the old bytes followed by the update. The old bytes are already in place (copied by Windows, which
     * is much faster), so this passes on only what follows the first [skip] bytes.
     */
    private class TailOnly(private var skip: Long, private val out: java.io.OutputStream) : java.io.OutputStream() {
        override fun write(b: Int) { if (skip > 0) skip-- else out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (skip >= len) { skip -= len; return }
            val s = skip.toInt(); skip = 0
            out.write(b, off + s, len - s)
        }
        override fun flush() = out.flush()
        override fun close() { out.close(); check(skip == 0L) { "PDFBox wrote less than the old file" } }
    }

    /** Call with [lock] held. */
    private fun trimHistory() {
        fun bytes() = (undoStack + redoStack).filter { it.owned }.sumOf { it.size() }
        while (undoStack.size > MAX_HISTORY || (undoStack.isNotEmpty() && bytes() > HISTORY_BUDGET)) undoStack.removeFirst().dispose()
    }

    override fun rotatePage(index: Int, degrees: Int) = add { d ->
        val p = d.getPage(index)
        p.rotation = ((p.rotation + degrees) % 360 + 360) % 360
    }

    override fun deletePage(index: Int) {
        require(view.pageCount > 1) { "A PDF needs at least one page" }
        edit { it.removePage(index) }
    }

    override fun movePage(from: Int, to: Int) = add { d ->
        if (from == to) return@add
        val page = d.getPage(from)
        d.removePage(from)
        if (to >= d.numberOfPages) d.pages.add(page) else d.pages.insertBefore(page, d.getPage(to))
    }

    override fun arrange(specs: List<leaf.pdf.PageSpec>) = edit { d ->
        require(specs.isNotEmpty()) { "A PDF needs at least one page" }
        val n = d.numberOfPages
        val pages = (0 until n).map { d.getPage(it) }
        val used = HashSet<Int>()
        val built = specs.map { s ->
            val src = s.source
            val page = if (src == null) {
                val like = pages[s.like.coerceIn(0, n - 1)]
                org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle(like.mediaBox.lowerLeftX, like.mediaBox.lowerLeftY, like.mediaBox.width, like.mediaBox.height)).also { it.rotation = like.rotation }
            } else {
                require(src in 0 until n) { "Page ${src + 1} does not exist." }
                // A page used twice becomes a second page dictionary that shares the same content (small, and the picture is the same).
                if (used.add(src)) pages[src] else org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.cos.COSDictionary(pages[src].cosObject)).also { it.cosObject.removeItem(org.apache.pdfbox.cos.COSName.PARENT) }
            }
            if (s.turn != 0) page.rotation = ((page.rotation + s.turn) % 360 + 360) % 360
            page
        }
        for (i in n - 1 downTo 0) d.removePage(i)
        built.forEach { d.addPage(it) }
    }

    override fun extractPages(pages: List<Int>, target: File, ownerPassword: String?) {
        require(pages.isNotEmpty()) { "No pages chosen." }
        require(file == null || !sameFile(target, file)) { "Choose a different name: the new file cannot replace this one." }
        require(!copyLimited) { "The person who made this file turned off copying, and this working copy cannot check the owner password. Open the file again with its owner password to save pages from it." }
        val password = file?.let { PdfProtect.requireMayCopy(it, ownerPassword) }.orEmpty()
        val tmp = File(target.path + ".leaf-tmp")
        try {
            Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(current.file), password).use { d ->
                val keepSet = pages.toSet()
                require(keepSet.all { it in 0 until d.numberOfPages }) { "Those pages do not exist." }
                for (p in d.numberOfPages - 1 downTo 0) if (p !in keepSet) d.removePage(p)
                d.documentCatalog.documentOutline = null
                PdfProtect.keepLimits(d, password)
                d.save(tmp)
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    override fun insertPagesFrom(source: File, pages: List<Int>, at: Int, ownerPassword: String?) = editWith(appendable = true) { d, openUntilSaved ->
        require(pages.isNotEmpty()) { "No pages chosen." }
        val before = d.numberOfPages
        require(at in 0..before) { "That place is not in this document." }
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val src = Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(source), password); openUntilSaved += src
        val keepSet = pages.toSet()
        require(keepSet.all { it in 0 until src.numberOfPages }) { "${source.name} has ${src.numberOfPages} pages, so those pages do not fit." }
        for (p in src.numberOfPages - 1 downTo 0) if (p !in keepSet) src.removePage(p)
        org.apache.pdfbox.multipdf.PDFMergerUtility().appendDocument(d, src)
        // appendDocument adds the pages at the end; move them to where they were asked for.
        repeat(d.numberOfPages - before) { k ->
            val page = d.getPage(before + k)
            d.removePage(before + k)
            if (at + k >= d.numberOfPages) d.pages.add(page) else d.pages.insertBefore(page, d.getPage(at + k))
        }
    }

    override fun insertPagesAt(source: File, pages: List<Int>, places: List<Int>, ownerPassword: String?) = editWith(appendable = true) { d, openUntilSaved ->
        require(pages.isNotEmpty()) { "No pages chosen." }
        require(places.isNotEmpty()) { "No place chosen." }
        val before = d.numberOfPages
        require(places.all { it in 0..before }) { "That place is not in this document." }
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val keepSet = pages.toSet()
        // Last place first, so the earlier places still point at the same pages of the original.
        for (at in places.sortedDescending()) {
            val src = Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(source), password); openUntilSaved += src
            require(keepSet.all { it in 0 until src.numberOfPages }) { "${source.name} has ${src.numberOfPages} pages, so those pages do not fit." }
            for (p in src.numberOfPages - 1 downTo 0) if (p !in keepSet) src.removePage(p)
            val end = d.numberOfPages
            org.apache.pdfbox.multipdf.PDFMergerUtility().appendDocument(d, src)
            val added = (end until d.numberOfPages).map { d.getPage(it) }
            for (k in added.indices.reversed()) d.removePage(end + k)
            added.forEachIndexed { k, page -> if (at + k >= d.numberOfPages) d.pages.add(page) else d.pages.insertBefore(page, d.getPage(at + k)) }
        }
    }

    override fun replacePages(replace: List<Int>, source: File, pages: List<Int>, ownerPassword: String?) = editWith { d, openUntilSaved ->
        require(replace.isNotEmpty()) { "Choose the pages to replace first." }
        require(pages.isNotEmpty()) { "No pages chosen." }
        val before = d.numberOfPages
        val out = replace.toSortedSet()
        require(out.all { it in 0 until before }) { "Those pages do not exist." }
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val src = Loader.loadPDF(org.apache.pdfbox.io.RandomAccessReadBufferedFile(source), password); openUntilSaved += src
        val keepSet = pages.toSet()
        require(keepSet.all { it in 0 until src.numberOfPages }) { "${source.name} has ${src.numberOfPages} pages, so those pages do not fit." }
        for (p in src.numberOfPages - 1 downTo 0) if (p !in keepSet) src.removePage(p)
        org.apache.pdfbox.multipdf.PDFMergerUtility().appendDocument(d, src)
        val added = (before until d.numberOfPages).map { d.getPage(it) }
        for (k in added.indices.reversed()) d.removePage(before + k)
        // Take the old pages out (last first, so the numbers still hold), then put the new ones where the first of them was.
        for (p in out.reversed()) d.removePage(p)
        val at = out.first()
        added.forEachIndexed { k, page -> if (at + k >= d.numberOfPages) d.pages.add(page) else d.pages.insertBefore(page, d.getPage(at + k)) }
    }

    override fun addNotes(notes: List<leaf.pdf.Note>) = add { d ->
        require(notes.isNotEmpty()) { "No notes to add." }
        notes.forEach { NoteWriter.add(d, it) }
    }

    override fun noteTextProblem(text: String): String? = try { NoteText.check(text); null } catch (e: IllegalArgumentException) { e.message }

    override fun deleteNote(id: String) = edit { d -> NoteWriter.delete(d, id) }

    override fun moveNote(id: String, rect: leaf.pdf.PageRect) = add { d -> NoteWriter.setRect(d, id, rect) }
    override fun styleTextBox(id: String, sizePt: Float?, colour: Int?) = add { d -> NoteWriter.styleTextBox(d, id, sizePt, colour) }
    override fun turnTextBox(id: String, quarterTurns: Int) = add { d -> NoteWriter.turnTextBox(d, id, quarterTurns) }
    override fun changePicture(id: String, quarterTurns: Int, keep: leaf.pdf.PageRect?) = edit { d -> NoteWriter.changePicture(d, id, quarterTurns, keep) }
    override fun tiltPicture(id: String, degrees: Float) = add { d -> NoteWriter.tiltPicture(d, id, degrees) }

    override fun properties(): leaf.pdf.DocProperties {
        val snap = output
        return Loader.loadPDF(snap.file).use { PdfProperties.read(it, snap.size()) }
    }

    override fun setProperties(title: String, author: String, subject: String, keywords: String): String? {
        var note: String? = null
        edit { d -> note = PdfProperties.write(d, title, author, subject, keywords) }
        return note
    }

    override fun addWatermark(spec: leaf.pdf.WatermarkSpec, pages: List<Int>) = add { d -> PdfMarks.watermark(d, spec, pages) }
    override fun addHeaderFooter(spec: leaf.pdf.HeaderFooterSpec, pages: List<Int>) = add { d -> PdfMarks.headerFooter(d, spec, pages, sourceName) }
    override fun arrangeSheets(spec: leaf.pdf.SheetSpec) = edit { d -> PdfSheets.nup(d, spec) }
    override fun makeBooklet(paper: leaf.pdf.SheetPaper) = edit { d -> PdfSheets.booklet(d, paper) }
    override fun joinIntoOnePage(gapPt: Float) = edit { d -> PdfSheets.onePage(d, gapPt) }
    override fun overlayPdf(other: java.io.File, behind: Boolean, pages: List<Int>, repeat: Boolean) = edit { d -> PdfSheets.overlay(d, other, behind, pages, repeat) }
    override fun changeColours(change: leaf.pdf.ColourChange, pages: List<Int>) = edit { d -> PdfMarks.colour(d, change, pages) }
    override fun addBatesNumbers(spec: leaf.pdf.BatesSpec, pages: List<Int>) = add { d -> PdfMarks.bates(d, spec, pages) }
    override fun addPageNumbers(spec: leaf.pdf.NumberSpec, pages: List<Int>) = add { d -> PdfMarks.numbers(d, spec, pages) }
    override fun pageMarks(): leaf.pdf.PageMarkSurvey {
        val snap = output
        return Loader.loadPDF(snap.file).use { PdfMarks.survey(it) }
    }
    override fun removePageMarks(kinds: Set<leaf.pdf.PageMarkKind>): Int {
        var n = 0
        edit { d -> n = PdfMarks.remove(d, kinds) }
        return n
    }

    override fun eraseText(page: Int, rect: leaf.pdf.PageRect): String {
        var said = ""
        edit { d -> said = PdfErase.eraseText(d, page, rect) }
        return said
    }
    override fun pageImages(page: Int): List<leaf.pdf.PageImage> = Loader.loadPDF(output.file).use { PdfImages.list(it, page) }
    override fun extractImage(page: Int, id: String): leaf.pdf.ExtractedImage = Loader.loadPDF(output.file).use { PdfImages.extract(it, page, id) }
    override fun replaceImage(page: Int, id: String, picture: ByteArray) = edit { d -> PdfImages.replace(d, page, id, picture) }
    override fun deleteImage(page: Int, id: String) = edit { d -> PdfImages.delete(d, page, id) }
    override fun whiteout(page: Int, rect: leaf.pdf.PageRect, colour: Int?) {
        val c = colour ?: PdfErase.paperColour(view, page, rect)
        edit { d -> PdfErase.whiteout(d, page, rect, c) }
    }
    override fun linkSpots(): List<leaf.pdf.LinkSpot> = Loader.loadPDF(output.file).use { LinkEdit.read(it) }
    override fun addLink(page: Int, rect: leaf.pdf.PageRect, uri: String?, destPage: Int?) = add { d -> LinkEdit.add(d, page, rect, uri, destPage) }
    override fun changeLink(id: String, uri: String?, destPage: Int?) = edit { d -> LinkEdit.change(d, id, uri, destPage) }
    override fun deleteLink(id: String) = edit { d -> LinkEdit.delete(d, id) }

    override fun cropPages(margins: leaf.pdf.PageMargins, pages: List<Int>) = add { d -> PdfCrop.crop(d, pages, pages.map { margins }) }
    override fun cropToContent(pages: List<Int>, paddingPt: Float): Int {
        require(pages.isNotEmpty()) { "Choose at least one page." }
        val found = ArrayList<Pair<Int, leaf.pdf.PageMargins>>()
        for (p in pages.distinct().sorted()) PdfContentBounds.margins(view, p, paddingPt)?.let { found += p to it }
        if (found.isNotEmpty()) add { d -> PdfCrop.crop(d, found.map { it.first }, found.map { it.second }) }
        return found.size
    }
    override fun setOutline(items: List<leaf.pdf.OutlineItem>) = edit { d ->
        val n = d.numberOfPages
        fun check(list: List<leaf.pdf.OutlineItem>) { for (i in list) { require(i.pageIndex == null || i.pageIndex!! in 0 until n) { "\"${i.title}\" points at page ${i.pageIndex!! + 1}, but this file has only $n page${if (n == 1) "" else "s"}." }; check(i.children) } }
        check(items)
        fun build(list: List<leaf.pdf.OutlineItem>, into: org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode) {
            for (i in list) {
                val node = org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem()
                node.title = i.title
                i.pageIndex?.let { p -> node.destination = org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination().also { it.page = d.getPage(p) } }
                build(i.children, node)
                into.addLast(node)
                if (i.children.isNotEmpty()) node.openNode()
            }
        }
        if (items.isEmpty()) d.documentCatalog.documentOutline = null
        else {
            val root = org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
            build(items, root); root.openNode()
            d.documentCatalog.documentOutline = root
        }
    }
    override fun blankPages(onProgress: (Int, Int) -> Unit): List<Int> {
        val n = view.pageCount
        val blank = ArrayList<Int>()
        for (p in 0 until n) { if (PdfContentBounds.isBlank(view, p)) blank += p; onProgress(p + 1, n) }
        return blank
    }
    override fun tags(): List<leaf.pdf.TagNode> = Loader.loadPDF(output.file).use { TagEditor.list(it) }
    override fun editTags(edit: leaf.pdf.TagEdit) = this.edit { d -> TagEditor.apply(d, edit) }
    override fun tableGrid(page: Int, area: leaf.pdf.PageRect): leaf.pdf.TableGrid = Loader.loadPDF(output.file).use { TagEditor.grid(it, page, area) }
    override fun autoTag(language: String): Int { var n = 0; edit { d -> n = PdfTagging.tag(d, language) }; return n }
    override fun sidewaysPages(onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): List<leaf.pdf.PageTurn> =
        Loader.loadPDF(output.file).use { PageOrientation.find(it, view, PdfBoxTools.dataDir, onProgress, cancelled) }
    override fun resetCrop(pages: List<Int>): Int {
        var n = 0
        add { d -> n = PdfCrop.reset(d, pages) }
        return n
    }
    override fun croppedPages(): List<Int> {
        val snap = output
        return Loader.loadPDF(snap.file).use { PdfCrop.cropped(it) }
    }
    override fun resizePages(spec: leaf.pdf.ResizeSpec, pages: List<Int>) = add { d -> PdfCrop.resize(d, spec, pages) }

    override fun flattenSurvey(): leaf.pdf.FlattenSurvey {
        val snap = output
        return Loader.loadPDF(snap.file).use { PdfFlatten.survey(it) }
    }

    override fun flatten(notes: Boolean, forms: Boolean): leaf.pdf.FlattenResult {
        var result: leaf.pdf.FlattenResult? = null
        edit { d -> result = PdfFlatten.apply(d, notes, forms) }
        return result!!
    }

    override fun sanitiseSurvey(): leaf.pdf.SanitiseSurvey {
        val snap = output
        return Loader.loadPDF(snap.file).use { leaf.pdf.SanitiseSurvey(PdfSanitise.Run(it, emptySet(), apply = false).go().found) }
    }

    override fun sanitise(items: Set<leaf.pdf.SanitiseItem>): leaf.pdf.SanitiseResult {
        var result: leaf.pdf.SanitiseResult? = null
        edit { d -> result = PdfSanitise.Run(d, items, apply = true).go().let { leaf.pdf.SanitiseResult(it.removed, it.notRemoved) } }
        return result!!
    }

    override fun updateNoteText(id: String, text: String) = edit { d -> NoteWriter.setText(d, id, text) }

    override fun formValueProblem(name: String, values: List<String>): String? =
        try { FormFiller.check(name, values); null } catch (e: IllegalArgumentException) { e.message }

    override fun setFormValue(name: String, values: List<String>) = edit { d -> FormFiller.set(d, name, values) }
    override fun addFormField(spec: leaf.pdf.FieldSpec) = add { d -> PdfFormBuild.add(d, spec) }
    override fun changeFormField(name: String, change: leaf.pdf.FieldChange) = edit { d -> PdfFormBuild.change(d, name, change) }
    override fun moveFormField(name: String, spot: Int, rect: leaf.pdf.PageRect) = add { d -> PdfFormBuild.move(d, name, spot, rect) }
    override fun checkAccessibility(): List<leaf.pdf.AccessCheck> = Loader.loadPDF(output.file).use { PdfAccess.check(it) }
    override fun fixAccessibility(fix: leaf.pdf.AccessFix, value: String) = edit { d -> PdfAccess.fix(d, fix, value) }
    override fun attachments(): List<leaf.pdf.AttachmentInfo> = Loader.loadPDF(output.file).use { PdfAttachments.list(it) }
    override fun attachmentBytes(key: String): ByteArray = Loader.loadPDF(output.file).use { PdfAttachments.bytes(it, key) }
    override fun addAttachment(name: String, data: ByteArray, description: String) = add { d -> PdfAttachments.add(d, name, data, description) }
    override fun pinAttachment(page: Int, x: Float, y: Float, name: String, data: ByteArray, description: String) = add { d -> PdfAttachments.pin(d, page, x, y, name, data, description) }
    override fun removeAttachment(key: String) = edit { d -> PdfAttachments.remove(d, key) }
    override fun detectFormFields(): List<leaf.pdf.FieldSpec> = Loader.loadPDF(output.file).use { PdfFieldDetect.findAll(it) }
    override fun addFormFields(fields: List<leaf.pdf.FieldSpec>) = add { d -> fields.forEach { PdfFormBuild.add(d, it) } }
    override fun deleteFormField(name: String) = edit { d -> PdfFormBuild.delete(d, name) }
    override fun formTabOrder(page: Int): List<String> = Loader.loadPDF(output.file).use { PdfFormBuild.tabNames(it, page) }
    override fun exportFormData(target: java.io.File, format: leaf.pdf.FormDataFormat) { Loader.loadPDF(output.file).use { PdfFormData.export(it, target, format) } }
    override fun importFormData(source: java.io.File): leaf.pdf.FormImportResult {
        var result: leaf.pdf.FormImportResult? = null
        edit { d -> result = PdfFormData.import(d, source) }
        return result!!
    }
    override fun setFormTabOrder(page: Int, names: List<String>) = add { d -> PdfFormBuild.tabOrder(d, page, names) }

    override fun editText(index: Int, runId: String, newText: String, redraw: Boolean) = edit { d -> TextRuns.edit(d, index, runId, newText, redraw) }

    override val hasDraft: Boolean get() = synchronized(lock) { liveBase != null }

    override fun draftText(index: Int, runId: String, newText: String, redraw: Boolean): leaf.pdf.TextEditCheck {
        val (base, previousDraft) = synchronized(lock) { liveBase?.let { it to current } ?: (current to null) }
        val chk = Loader.loadPDF(base.file).use { TextRuns.check(it, index, runId, newText) }
        val shown = chk.kind == leaf.pdf.TextEditKind.SameFont || (redraw && chk.kind == leaf.pdf.TextEditKind.Redraw)
        if (!shown) { cancelDraft(); return chk }
        val nextFile = work.newFile()
        val next = Snapshot(nextFile, owned = true)
        try {
            loadForEdit(base.file).use { d -> TextRuns.edit(d, index, runId, newText, redraw); saveEdited(d, nextFile) }
            val newView = openView(nextFile)
            install(next, newView) {
                if (liveBase == null) {
                    liveBase = base
                    undoStack.addLast(base)
                    redoStack.forEach { it.dispose() }; redoStack.clear()
                    trimHistory()
                }
            }
            previousDraft?.dispose() // the draft it replaced: nothing shows it any more
            return chk
        } catch (t: Throwable) { next.dispose(); throw t }
    }

    override fun commitDraft() { synchronized(lock) { liveBase = null } }

    override fun cancelDraft() {
        if (!hasDraft) return
        stepBack() // back to the version before the draft; the draft lands on the redo stack
        synchronized(lock) { redoStack.removeLastOrNull()?.dispose() } // Redo must not offer a half-typed draft
    }

    /** What is written out: the version before a draft, if one is showing. */
    private val output: Snapshot get() = synchronized(lock) { liveBase ?: current }

    /** Undo while a draft shows takes the draft away (and only that); otherwise one step back. */
    override fun undo() { if (hasDraft) cancelDraft() else stepBack() }

    private fun stepBack() {
        val (prev, cur) = synchronized(lock) { (undoStack.lastOrNull() ?: return) to current }
        val newView = openView(prev.file)
        install(prev, newView) { undoStack.removeLast(); redoStack.addLast(cur); liveBase = null }
    }

    override fun redo() {
        val (next, cur) = synchronized(lock) { (redoStack.lastOrNull() ?: return) to current }
        val newView = openView(next.file)
        install(next, newView) { redoStack.removeLast(); undoStack.addLast(cur); liveBase = null }
    }

    private fun sameFile(a: File, b: File) = a.canonicalFile == b.canonicalFile

    /** Copies [from] next to [target], then swaps it in with one rename, so a crash never leaves half a file. */
    private fun writeAtomic(target: File, from: File, beforeReplace: () -> Unit = {}) {
        val tmp = File(target.parentFile, target.name + ".leaf-tmp")
        try {
            Files.copy(from.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
            beforeReplace()
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { tmp.delete() }
    }

    override fun save() {
        val target = requireNotNull(file) { "This document has no file yet; use Save a copy" }
        if (!dirty) return
        val out = output
        if (out === saved) return // only a draft is unsaved, and a draft is not saved
        check(!sameFile(out.file, target)) { "Nothing to save: the open version is the file itself" }
        writeAtomic(target, out.file) {
            // Older versions that ARE the user's file (the original, still on disk under its own name) must keep their old
            // bytes after the replace. Keep them under another name first: a hard link (instant) or, across drives, a copy.
            // Without this, Undo back to the original would show the saved content, and on Windows a mapped file blocks the replace.
            synchronized(lock) { (undoStack + redoStack + current + saved).distinct() }.filter { sameFile(it.file, target) }.forEach { s ->
                val keep = work.newFile()
                try { Files.createLink(keep.toPath(), target.toPath()) } catch (e: Exception) { Files.copy(target.toPath(), keep.toPath()) }
                s.file = keep; s.owned = true
            }
        }
        synchronized(lock) { saved = out }
    }

    override fun saveCopy(target: File) {
        require(!copyLimited) { "The person who made this file turned off copying, and a copy would lose that limit. Open the file again with its owner password to save a copy." }
        require(file == null || !sameFile(target, file)) { "Save a copy needs a different file" }
        writeAtomic(target, output.file)
    }

    override fun keepCopy(target: File) {
        val from = output.file
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".tmp")
        try {
            tmp.delete()
            try { Files.createLink(tmp.toPath(), from.toPath()) } catch (_: Exception) { Files.copy(from.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    override fun close() {
        if (closed) return
        closed = true
        try { view.close() } finally { work.delete() }
    }

    private companion object {
        const val MAX_HISTORY = 20
        /** Files at least this big get appended versions ([add]); smaller ones are always written whole. The system property leaf.appendFrom (bytes) changes it, for tests. */
        fun appendFrom(): Long = System.getProperty("leaf.appendFrom")?.toLongOrNull() ?: (50L shl 20)
        const val HISTORY_BUDGET = 2L * 1024 * 1024 * 1024
    }
}
