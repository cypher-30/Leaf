package leaf.pdf.jvm

import leaf.pdf.RepairResult
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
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
            if (found == 0) fromThePageList(source, target)?.let { return it }
            if (found == 0) throw IllegalArgumentException("Leaf could not find any pages in this file, so there is nothing to rebuild.")
            val lost = ArrayList<Int>(); var removed = 0
            for (i in found - 1 downTo 0) {
                val ok = try { removed += mend(d.getPage(i)); true } catch (_: Exception) { false }
                if (!ok) { runCatching { d.removePage(i) }.onSuccess { lost += i } }
            }
            val kept = d.numberOfPages
            if (kept == 0) throw IllegalArgumentException("None of the pages in this file could be read, so there is nothing to rebuild.")
            target.parentFile?.mkdirs()
            d.save(target)
            // the new file must open and show the same number of pages in the viewer
            if (pagesIn(target) != kept) { target.delete(); return fromThePageList(source, target) ?: throw IllegalArgumentException("Leaf rebuilt the file but could not open the result, so it was not kept.") }
            return RepairResult(found, kept, lost.sorted(), removed)
        }
    }

    private fun pagesIn(f: File): Int = try { Pdf.open(f).use { it.view.pageCount } } catch (_: Exception) { -1 }

    /** Reads everything on [p] (an unreadable part throws) and takes off pictures that cannot be read: the page stays. Returns how many came off. */
    private fun mend(p: PDPage): Int {
        var removed = 0
        if (p.cropBox == null || p.mediaBox == null || p.mediaBox.width <= 0f || p.mediaBox.height <= 0f) p.mediaBox = PDRectangle.LETTER
        p.contentStreams.forEach { IOUtils.toByteArray(it.createInputStream()) }
        p.resources?.let { r ->
            val xo = r.cosObject.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
            for (n in r.xObjectNames.toList()) try { r.getXObject(n) } catch (_: Exception) { xo?.removeItem(n); removed++ }
        }
        p.annotations.size
        return removed
    }

    /**
     * The second try, when the list of pages is itself broken (an entry that is no page, a wrong count; the phone's PDFBox does not mend these
     * by itself): walks the list entry by entry and writes a new one with the pages that can be read. Null when that gives nothing either.
     */
    private fun fromThePageList(source: File, target: File): RepairResult? = try {
        Loader.loadPDF(source).use { d ->
            val given = listOf(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE) // what a page may leave to the list above it
            val good = ArrayList<COSDictionary>(); val lost = ArrayList<Int>(); val seen = HashSet<COSDictionary>()
            var at = 0; var removed = 0
            fun walk(node: Any?, above: Map<COSName, COSBase>, depth: Int) {
                val here = node as? COSDictionary
                if (here == null || depth > MAX_DEPTH || !seen.add(here)) { lost += at++; return }
                val now = above + given.mapNotNull { k -> here.getDictionaryObject(k)?.let { k to it } }
                val kids = here.getDictionaryObject(COSName.KIDS) as? COSArray
                if (kids != null) { for (i in 0 until kids.size()) walk(kids.getObject(i), now, depth + 1); return }
                now.forEach { (k, v) -> here.setItem(k, v) }
                try { removed += mend(PDPage(here)); good += here } catch (_: Exception) { lost += at }
                at++
            }
            val catalog = d.documentCatalog.cosObject
            walk(catalog.getDictionaryObject(COSName.PAGES), emptyMap(), 0)
            if (good.isEmpty()) return@use null
            val list = COSDictionary(); val kids = COSArray()
            good.forEach { it.setItem(COSName.PARENT, list); kids.add(it) }
            list.setItem(COSName.TYPE, COSName.PAGES); list.setItem(COSName.KIDS, kids); list.setInt(COSName.COUNT, good.size)
            catalog.setItem(COSName.PAGES, list)
            target.parentFile?.mkdirs()
            d.save(target)
            if (pagesIn(target) != good.size) { target.delete(); return@use null }
            RepairResult(at, good.size, lost, removed)
        }
    } catch (_: Exception) { target.delete(); null }

    private const val MAX_DEPTH = 50
}
