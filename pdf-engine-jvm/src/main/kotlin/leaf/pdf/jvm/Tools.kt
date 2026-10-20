package leaf.pdf.jvm

import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.PdfTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.multipdf.PDFMergerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Make-a-new-file operations on PDFBox. */
object PdfBoxTools : PdfTools {
    override fun pageCount(file: File): Int = Loader.loadPDF(file).use { it.numberOfPages }

    override fun merge(inputs: List<MergeInput>, options: MergeOptions, target: File, onProgress: (Int, Int) -> Unit): Int {
        require(inputs.isNotEmpty()) { "Nothing to merge." }
        val targetPath = target.canonicalFile
        require(inputs.none { it.file.canonicalFile == targetPath }) { "The new file cannot replace one of the files being merged. Choose a different name." }
        val tmp = File(target.path + ".leaf-tmp")
        val opened = ArrayList<PDDocument>()
        try {
            val dest = PDDocument()
            opened += dest
            val merger = PDFMergerUtility()
            val outline = PDDocumentOutline()
            var written = 0
            inputs.forEachIndexed { i, input ->
                val src = Loader.loadPDF(input.file)
                opened += src
                val keep = input.pages.toSet()
                require(keep.isNotEmpty()) { "${input.file.name}: no pages chosen." }
                require(keep.all { it in 0 until src.numberOfPages }) { "${input.file.name} has ${src.numberOfPages} pages, so the chosen pages do not fit." }
                for (p in src.numberOfPages - 1 downTo 0) if (p !in keep) src.removePage(p)
                val firstIndex = dest.numberOfPages
                merger.appendDocument(dest, src)
                if (options.bookmarkPerFile) {
                    val item = PDOutlineItem()
                    item.title = input.file.name.removeSuffix(".pdf").removeSuffix(".PDF")
                    item.destination = PDPageFitDestination().also { it.page = dest.getPage(firstIndex) }
                    outline.addLast(item)
                }
                written += keep.size
                onProgress(i + 1, inputs.size)
            }
            // Bookmarks copied from the sources can point at pages that were left out, so the result gets only Leaf's own (or none).
            if (options.bookmarkPerFile) { outline.openNode(); dest.documentCatalog.documentOutline = outline } else dest.documentCatalog.documentOutline = null
            dest.save(tmp)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return written
        } finally {
            opened.forEach { runCatching { it.close() } }
            if (tmp.exists()) tmp.delete()
        }
    }
}
