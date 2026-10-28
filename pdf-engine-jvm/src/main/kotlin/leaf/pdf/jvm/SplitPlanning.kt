package leaf.pdf.jvm

import leaf.pdf.BookmarkEntry
import leaf.pdf.SizeSplitPlan
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.File
import java.io.OutputStream
import java.util.concurrent.CancellationException

/** What Split needs to know about a file before it cuts it: where its bookmarks go, and how big the new files would be. */
internal object PdfSplitPlanning {
    private const val MAX_BOOKMARKS = 20_000
    private const val MAX_DEPTH = 40

    fun bookmarks(source: File): List<BookmarkEntry> = Loader.loadPDF(source).use { d ->
        val outline = d.documentCatalog.documentOutline ?: return@use emptyList()
        val pageIndex = HashMap<Any, Int>(); for (i in 0 until d.numberOfPages) pageIndex[d.getPage(i).cosObject] = i
        val out = ArrayList<BookmarkEntry>()
        fun walk(node: PDOutlineNode, level: Int) {
            if (level > MAX_DEPTH) return
            var item: PDOutlineItem? = node.firstChild
            val seen = HashSet<Any>()
            while (item != null && out.size < MAX_BOOKMARKS && seen.add(item.cosObject)) {
                val page = try { item.findDestinationPage(d)?.let { pageIndex[it.cosObject] } } catch (_: Exception) { null }
                out += BookmarkEntry(level, (item.title ?: "").trim(), page)
                walk(item, level + 1)
                item = item.nextSibling
            }
        }
        walk(outline, 1)
        out
    }

    /** Counts the bytes of what is written to it and keeps nothing. */
    private class Counter : OutputStream() {
        var count = 0L
        override fun write(b: Int) { count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { count += len }
    }

    /** The size of a file holding just [pages] of [source], built the way Split builds it. */
    private fun measure(source: File, pages: Set<Int>): Long = Loader.loadPDF(source).use { d ->
        PdfSplitPrune.keepOnly(d, pages)
        Counter().also { d.save(it) }.count
    }

    fun bySize(source: File, maxBytes: Long, cancelled: () -> Boolean): SizeSplitPlan {
        require(maxBytes >= 20_000) { "Choose a size of at least 20 KB." }
        val n = Loader.loadPDF(source).use { it.numberOfPages }
        val average = (source.length() / n.coerceAtLeast(1)).coerceAtLeast(1)
        val pieces = ArrayList<List<Int>>(); val sizes = ArrayList<Long>(); val tooBig = ArrayList<Int>()
        var start = 0
        fun check() { if (cancelled()) throw CancellationException("Stopped.") }
        while (start < n) {
            val remaining = n - start
            // lo pages are known to fit, hi pages are known not to; start from a guess from the average page
            var lo = 0; var loSize = 0L; var hi = remaining + 1
            var guess = (maxBytes / average).toInt().coerceIn(1, remaining)
            while (hi - lo > 1) {
                check()
                val g = guess.coerceIn(lo + 1, hi - 1)
                val size = measure(source, (start until start + g).toSet())
                if (size <= maxBytes) { lo = g; loSize = size } else hi = g
                guess = if (lo > 0 && hi <= remaining) (lo + hi) / 2 else if (hi <= remaining) hi * 3 / 4 else maxOf(lo + 1, (lo * 5) / 4)
            }
            if (lo == 0) { // one page alone is over the limit: it gets its own file and is listed
                check(); loSize = measure(source, setOf(start)); lo = 1; tooBig += pieces.size
            }
            pieces += (start until start + lo).toList(); sizes += loSize
            start += lo
            if (pieces.size > leaf.pdf.MAX_SPLIT_FILES) break // far too many files: the answer is "too many", no need to measure the rest
        }
        return SizeSplitPlan(pieces, sizes, tooBig)
    }
}
