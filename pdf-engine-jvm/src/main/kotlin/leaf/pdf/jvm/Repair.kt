package leaf.pdf.jvm

import leaf.pdf.RepairResult
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File

/**
 * Makes a clean copy of a damaged PDF (F060): reads it as forgivingly as PDFBox can (rebuilding a missing or broken index by scanning the whole file),
 * leaves out pages that cannot be read, and writes everything fresh. The original is never changed.
 */
internal object PdfRepair {
    fun repair(source: File, target: File): RepairResult {
        val doc: PDDocument = try { Loader.loadPDF(source) }
        catch (_: InvalidPasswordException) { throw IllegalArgumentException("This file needs a password to be read at all, so Leaf cannot repair it. Remove the password first.") }
        catch (_: Exception) { throw IllegalArgumentException("Leaf could not rebuild this file. It may be too damaged, or it may not be a PDF.") }
        doc.use { d ->
            if (d.isEncrypted) throw IllegalArgumentException("This file is protected, so Leaf cannot repair it. Remove the protection first.")
            val found = try { d.numberOfPages } catch (_: Exception) { 0 }
            if (found == 0) throw IllegalArgumentException("Leaf could not find any pages in this file, so there is nothing to rebuild.")
            val lost = ArrayList<Int>(); var removed = 0
            for (i in found - 1 downTo 0) {
                val ok = try {
                    val p = d.getPage(i)
                    if (p.cropBox == null || p.mediaBox == null || p.mediaBox.width <= 0f || p.mediaBox.height <= 0f) p.mediaBox = PDRectangle.LETTER
                    p.contentStreams.forEach { IOUtils.toByteArray(it.createInputStream()) }   // every content stream must be readable
                    p.resources?.let { r ->
                        val xo = r.cosObject.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
                        for (n in r.xObjectNames.toList()) try { r.getXObject(n) } catch (_: Exception) { xo?.removeItem(n); removed++ }   // an unreadable picture comes off, the page stays
                    }
                    p.annotations.size
                    true
                } catch (_: Exception) { false }
                if (!ok) { runCatching { d.removePage(i) }.onSuccess { lost += i } }
            }
            val kept = d.numberOfPages
            if (kept == 0) throw IllegalArgumentException("None of the pages in this file could be read, so there is nothing to rebuild.")
            target.parentFile?.mkdirs()
            d.save(target)
            // the new file must open and show the same number of pages in the viewer
            val back = try { Pdf.open(target).use { it.view.pageCount } } catch (_: Exception) { -1 }
            if (back != kept) { target.delete(); throw IllegalArgumentException("Leaf rebuilt the file but could not open the result, so it was not kept.") }
            return RepairResult(found, kept, lost.sorted(), removed)
        }
    }
}
