package leaf.pdf.jvm

import leaf.pdf.ComparisonResult
import leaf.pdf.PageComparison
import leaf.pdf.PdfTools
import leaf.pdf.WordChange
import leaf.pdf.diffWords
import java.io.File
import java.util.concurrent.CancellationException

/** Compares two PDFs page by page: the words (through the text stripper) and how the drawn pages look (through PDFium) (F067). */
internal object PdfCompare {
    private fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun pictureDifference(a: leaf.pdf.PdfView, ia: Int, b: leaf.pdf.PdfView, ib: Int): Float {
        val w = 500
        val pa = a.render(ia, w); val pb = b.render(ib, w)
        val h = minOf(pa.height, pb.height)
        // pages of different shape differ wholly
        if (kotlin.math.abs(pa.height - pb.height) > pa.height / 20) return 1f
        var diff = 0L
        val n = w * h
        for (p in 0 until n) {
            val o = p * 4
            if (kotlin.math.abs((pa.bgra[o].toInt() and 255) - (pb.bgra[o].toInt() and 255)) > 40 ||
                kotlin.math.abs((pa.bgra[o + 1].toInt() and 255) - (pb.bgra[o + 1].toInt() and 255)) > 40 ||
                kotlin.math.abs((pa.bgra[o + 2].toInt() and 255) - (pb.bgra[o + 2].toInt() and 255)) > 40) diff++
        }
        return diff.toFloat() / n
    }

    fun compare(a: File, b: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): ComparisonResult {
        val ta = try { PdfBoxTools.pageTexts(a) } catch (e: Exception) { throw IllegalArgumentException("Leaf could not read ${a.name}. It may be damaged or protected with a password.") }
        val tb = try { PdfBoxTools.pageTexts(b) } catch (e: Exception) { throw IllegalArgumentException("Leaf could not read ${b.name}. It may be damaged or protected with a password.") }
        val total = maxOf(ta.size, tb.size)
        val out = ArrayList<PageComparison>()
        Pdf.open(a).use { da -> Pdf.open(b).use { db ->
            for (i in 0 until total) {
                if (cancelled()) throw CancellationException("Stopped")
                onProgress(i, total)
                val wa = if (i < ta.size) words(ta[i]) else emptyList()
                val wb = if (i < tb.size) words(tb[i]) else emptyList()
                val changes = diffWords(wa, wb)
                val removed = changes.sumOf { words(it.removed).size }; val added = changes.sumOf { words(it.added).size }
                val pic = if (i < ta.size && i < tb.size) pictureDifference(da.view, i, db.view, i) else 1f
                out += PageComparison(i, if (i < tb.size) i else null, removed, added, changes.take(5), pic)
            }
        } }
        onProgress(total, total)
        return ComparisonResult(ta.size, tb.size, out)
    }
}
