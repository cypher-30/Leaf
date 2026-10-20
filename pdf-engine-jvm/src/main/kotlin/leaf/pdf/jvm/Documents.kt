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

    /** Open from bytes (tests, recovery). The document has no file, so Save is refused and only Save a copy works. */
    fun open(name: String, bytes: ByteArray): PdfDocument {
        WorkDir.sweepStale()
        val work = WorkDir()
        try {
            val f = work.newFile().also { it.writeBytes(bytes) }
            return LeafDocument(null, Snapshot(f, owned = true), name, work)
        } catch (t: Throwable) { work.delete(); throw t }
    }
}

/** One version of the document, as a file. [owned] files live in the work folder and are deleted when dropped; the user's own file is never deleted. */
internal class Snapshot(var file: File, var owned: Boolean) {
    fun size(): Long = file.length()
    fun dispose() { if (owned) file.delete() }
}

/**
 * Where snapshot files live while a document is open: `<temp>/leaf-work/<pid>-<n>/`. Removed on close; folders left behind by a
 * process that died (crash, power cut) are removed at the next start. Snapshots are files, not byte arrays, so a 400 MB scan
 * and its undo history cost disk space instead of heap.
 */
internal class WorkDir {
    val dir: File = File(root, "${ProcessHandle.current().pid()}-${System.nanoTime()}").also { it.mkdirs() }
    private var n = 0
    fun newFile(): File = File(dir, "snap-${n++}.pdf")
    fun delete() { dir.deleteRecursively() }

    companion object {
        private val root = File(System.getProperty("java.io.tmpdir"), "leaf-work")
        private var swept = false

        @Synchronized fun sweepStale() {
            if (swept) return
            swept = true
            root.listFiles()?.forEach { d ->
                val pid = d.name.substringBefore('-').toLongOrNull() ?: return@forEach
                if (pid != ProcessHandle.current().pid() && ProcessHandle.of(pid).isEmpty) d.deleteRecursively()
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
internal class LeafDocument(private val file: File?, initial: Snapshot, name: String?, private val work: WorkDir) : PdfDocument {
    override val sourceName: String = file?.name ?: name ?: "Untitled.pdf"
    private var current = initial
    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var saved: Snapshot = initial
    private var pdfView: PdfiumView = PdfiumView(initial.file)
    private var closed = false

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
    private fun install(next: Snapshot, newView: PdfiumView, bookkeeping: () -> Unit) {
        val old = synchronized(lock) {
            val o = pdfView
            pdfView = newView; current = next; revisionCount++
            bookkeeping()
            o
        }
        old.close() // outside the lock: waits for PDFium
    }

    private fun edit(change: (PDDocument) -> Unit) {
        val nextFile = work.newFile()
        val next = Snapshot(nextFile, owned = true)
        val before = current
        try {
            Loader.loadPDF(before.file).use { d -> change(d); d.save(nextFile) }
            val newView = PdfiumView(nextFile) // open first: if the edit produced something unreadable we keep the old state
            install(next, newView) {
                undoStack.addLast(before)
                redoStack.forEach { it.dispose() }; redoStack.clear()
                trimHistory()
            }
        } catch (t: Throwable) { next.dispose(); throw t }
    }

    /** Call with [lock] held. */
    private fun trimHistory() {
        fun bytes() = (undoStack + redoStack).filter { it.owned }.sumOf { it.size() }
        while (undoStack.size > MAX_HISTORY || (undoStack.isNotEmpty() && bytes() > HISTORY_BUDGET)) undoStack.removeFirst().dispose()
    }

    override fun rotatePage(index: Int, degrees: Int) = edit { d ->
        val p = d.getPage(index)
        p.rotation = ((p.rotation + degrees) % 360 + 360) % 360
    }

    override fun deletePage(index: Int) {
        require(view.pageCount > 1) { "A PDF needs at least one page" }
        edit { it.removePage(index) }
    }

    override fun movePage(from: Int, to: Int) = edit { d ->
        if (from == to) return@edit
        val page = d.getPage(from)
        d.removePage(from)
        if (to >= d.numberOfPages) d.pages.add(page) else d.pages.insertBefore(page, d.getPage(to))
    }

    override fun undo() {
        val (prev, cur) = synchronized(lock) { (undoStack.lastOrNull() ?: return) to current }
        val newView = PdfiumView(prev.file)
        install(prev, newView) { undoStack.removeLast(); redoStack.addLast(cur) }
    }

    override fun redo() {
        val (next, cur) = synchronized(lock) { (redoStack.lastOrNull() ?: return) to current }
        val newView = PdfiumView(next.file)
        install(next, newView) { redoStack.removeLast(); undoStack.addLast(cur) }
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
        check(!sameFile(current.file, target)) { "Nothing to save: the open version is the file itself" }
        writeAtomic(target, current.file) {
            // Older versions that ARE the user's file (the original, still on disk under its own name) must keep their old
            // bytes after the replace. Keep them under another name first: a hard link (instant) or, across drives, a copy.
            // Without this, Undo back to the original would show the saved content, and on Windows a mapped file blocks the replace.
            synchronized(lock) { (undoStack + redoStack + current + saved).distinct() }.filter { sameFile(it.file, target) }.forEach { s ->
                val keep = work.newFile()
                try { Files.createLink(keep.toPath(), target.toPath()) } catch (e: Exception) { Files.copy(target.toPath(), keep.toPath()) }
                s.file = keep; s.owned = true
            }
        }
        synchronized(lock) { saved = current }
    }

    override fun saveCopy(target: File) {
        require(file == null || !sameFile(target, file)) { "Save a copy needs a different file" }
        writeAtomic(target, current.file)
    }

    override fun close() {
        if (closed) return
        closed = true
        try { view.close() } finally { work.delete() }
    }

    private companion object {
        const val MAX_HISTORY = 20
        const val HISTORY_BUDGET = 2L * 1024 * 1024 * 1024
    }
}
