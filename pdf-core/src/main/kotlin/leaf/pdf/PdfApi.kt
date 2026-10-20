package leaf.pdf

/** A rendered page: bytes are R,G,B,A in memory order as PDFium returns them (verified on coloured test PDFs); opaque. The property is still called bgra for now. */
class PageBitmap(val width: Int, val height: Int, val bgra: ByteArray)

class PageSize(val widthPt: Float, val heightPt: Float)

class OutlineItem(val title: String, val pageIndex: Int?, val children: List<OutlineItem>)

/**
 * A clickable area on a page, as fractions (0..1) of the page as displayed (rotation and crop applied), origin top-left.
 * Exactly one of [uri] (a web or other address) and [destPage] (a zero-based page in this document) is set.
 */
class PageLink(val left: Float, val top: Float, val right: Float, val bottom: Float, val uri: String?, val destPage: Int?)

/** A box on a page as fractions (0..1) of the page as displayed, origin top-left. */
class PageRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** One place where searched text occurs: a short [snippet] of the words around it (the match is [matchStart] until [matchEnd] in the snippet) and one box per line it covers. */
class TextMatch(val snippet: String, val matchStart: Int, val matchEnd: Int, val rects: List<PageRect>)

/** Result of searching one page. [hasText] is false when the page has no text at all (for example a scanned image). */
class PageSearch(val hasText: Boolean, val matches: List<TextMatch>)

/** Read side of a document. Implementations own native resources and must be closed. */
interface PdfView : AutoCloseable {
    val pageCount: Int
    fun pageSize(index: Int): PageSize
    /** Render page [index] so that it is [widthPx] pixels wide. Blocks; call off the UI thread. */
    fun render(index: Int, widthPx: Int): PageBitmap
    fun text(index: Int): String
    fun outline(): List<OutlineItem>
    /** Links on page [index]. Blocks; call off the UI thread. */
    fun links(index: Int): List<PageLink>
    /** Finds [query] on page [index] (case and line breaks do not matter). Blocks; call off the UI thread. */
    fun search(index: Int, query: String): PageSearch
}

/**
 * An open document with editing and history. Every edit is undoable until the document is closed.
 * [save] overwrites the source file; [saveCopy] writes elsewhere and leaves the source untouched.
 */
interface PdfDocument : AutoCloseable {
    val view: PdfView
    val sourceName: String
    val canUndo: Boolean
    val canRedo: Boolean
    /** True when the document differs from what is on disk. */
    val dirty: Boolean
    /** Increases after every edit/undo/redo so the UI knows to refresh. */
    val revision: Int
    fun rotatePage(index: Int, degrees: Int)
    fun deletePage(index: Int)
    fun movePage(from: Int, to: Int)
    fun undo()
    fun redo()
    fun save()
    fun saveCopy(target: java.io.File)
}

/**
 * Reads page ranges the way people write them: "all" or blank for every page, "3" for one, "2-5" for a run, "1,4,7-9" for a mix.
 * Returns zero-based pages in document order without repeats, or a plain-words problem.
 */
sealed class RangeResult {
    class Pages(val pages: List<Int>) : RangeResult()
    class Problem(val message: String) : RangeResult()
}

fun parsePageRange(text: String, pageCount: Int): RangeResult {
    val t = text.trim()
    if (t.isEmpty() || t.equals("all", ignoreCase = true)) return RangeResult.Pages((0 until pageCount).toList())
    val out = sortedSetOf<Int>()
    for (raw in t.split(',')) {
        val part = raw.trim()
        if (part.isEmpty()) return RangeResult.Problem("There is an extra comma. Write pages like 1-3, 5.")
        val bits = part.split('-').map { it.trim() }
        val nums = bits.map { it.toIntOrNull() }
        if (bits.size > 2 || nums.any { it == null }) return RangeResult.Problem("\"$part\" is not a page or a range. Write pages like 1-3, 5.")
        val a = nums[0]!!; val b = nums.getOrNull(1) ?: a
        if (a < 1 || b < 1) return RangeResult.Problem("Pages start at 1.")
        if (a > b) return RangeResult.Problem("\"$part\" runs backwards. Write the smaller page first, like ${b}-${a}.")
        if (b > pageCount) return RangeResult.Problem("This file has only $pageCount page${if (pageCount == 1) "" else "s"}, so \"$part\" is too far.")
        for (p in a..b) out += p - 1
    }
    return RangeResult.Pages(out.toList())
}

/** One file going into a merge, with the zero-based pages to take from it (document order). */
class MergeInput(val file: java.io.File, val pages: List<Int>)

class MergeOptions(
    /** Adds one bookmark per file (named after the file) pointing at its first page, so the result has a clickable outline. */
    val bookmarkPerFile: Boolean = true,
)

/** Operations that make a new file from other files. They never change the files they read. */
interface PdfTools {
    /** Page count of [file], or throws if it is not a readable PDF. */
    fun pageCount(file: java.io.File): Int
    /**
     * Joins [inputs] in order into [target] (which must not be one of the inputs). Writes to a temporary file first and renames it,
     * so a failure never leaves a half-written [target]. Returns the number of pages written. [onProgress] gets (files done, files total).
     */
    fun merge(inputs: List<MergeInput>, options: MergeOptions, target: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int
}
