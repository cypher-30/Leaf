package leaf.pdf.jvm

import leaf.pdf.PdfDocument
import leaf.pdf.PdfView
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object Pdf {
    /** Open a file. Throws if the file is not a readable PDF (the UI shows a plain-language error). */
    fun open(file: File): PdfDocument = LeafDocument(file, file.readBytes())

    /** Open from bytes (tests, recovery). */
    fun open(name: String, bytes: ByteArray): PdfDocument = LeafDocument(null, bytes, name)
}

/**
 * Slice implementation: the current document is a byte snapshot; each edit loads it into PDFBox, changes it,
 * and produces the next snapshot. Undo and redo move between snapshots (at most [MAX_HISTORY] kept).
 * Known limits, to be replaced for big files: whole file in memory, and history stores full copies.
 */
internal class LeafDocument(private val file: File?, initial: ByteArray, name: String? = null) : PdfDocument {
    override val sourceName: String = file?.name ?: name ?: "Untitled.pdf"
    private var current = initial
    private val undoStack = ArrayDeque<ByteArray>()
    private val redoStack = ArrayDeque<ByteArray>()
    private var savedVersion: ByteArray = initial
    private var pdfView: PdfiumView = PdfiumView(initial)

    override val view: PdfView get() = pdfView
    override val canUndo get() = undoStack.isNotEmpty()
    override val canRedo get() = redoStack.isNotEmpty()
    override val dirty get() = current !== savedVersion
    override var revision = 0
        private set

    private fun swap(next: ByteArray) {
        val newView = PdfiumView(next) // open first: if the edit produced something unreadable we keep the old state
        val old = pdfView
        pdfView = newView; current = next; revision++
        old.close()
    }

    private fun edit(change: (PDDocument) -> Unit) {
        val next = Loader.loadPDF(current).use { d ->
            change(d)
            ByteArrayOutputStream().also { d.save(it) }.toByteArray()
        }
        val before = current
        swap(next)
        undoStack.addLast(before)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
    }

    override fun rotatePage(index: Int, degrees: Int) = edit { d ->
        val p = d.getPage(index)
        p.rotation = ((p.rotation + degrees) % 360 + 360) % 360
    }

    override fun deletePage(index: Int) {
        require(pdfView.pageCount > 1) { "A PDF needs at least one page" }
        edit { it.removePage(index) }
    }

    override fun movePage(from: Int, to: Int) = edit { d ->
        if (from == to) return@edit
        val page = d.getPage(from)
        d.removePage(from)
        if (to >= d.numberOfPages) d.pages.add(page) else d.pages.insertBefore(page, d.getPage(to))
    }

    override fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(current)
        swap(prev)
    }

    override fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(current)
        swap(next)
    }

    /** Writes to a temp file next to the target, then replaces the target, so a crash never leaves half a file. */
    private fun writeAtomic(target: File, data: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".leaf-tmp")
        tmp.writeBytes(data)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun save() {
        val f = requireNotNull(file) { "This document has no file yet; use Save a copy" }
        writeAtomic(f, current)
        savedVersion = current
    }

    override fun saveCopy(target: File) {
        require(file == null || target.canonicalFile != file.canonicalFile) { "Save a copy needs a different file" }
        writeAtomic(target, current)
    }

    override fun close() = pdfView.close()

    private companion object { const val MAX_HISTORY = 20 }
}
