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

    /**
     * Writes one new PDF per entry of [pieces] (zero-based pages of [source]) into [folder], named [names] + ".pdf". Never replaces a file
     * that already exists there (a name is made unique) and never changes [source]. Returns the files written. [onProgress] gets (done, total).
     */
    fun split(source: java.io.File, pieces: List<List<Int>>, names: List<String>, folder: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }): List<java.io.File>
}

// ---- Split ----

enum class SplitMode { EveryFewPages, PageRanges, EverySinglePage, OddAndEven, AfterPages }

/** What a split will make: [pieces] are zero-based page lists, one per new file, or a plain-words [problem]. */
class SplitPlan(val pieces: List<List<Int>>, val problem: String?)

const val MAX_SPLIT_FILES = 500

/**
 * Works out the new files for [mode] on a document of [pageCount] pages. [input] is the text the person typed for the mode:
 * the number of pages per file, a list of ranges ("1-3, 5, 7-9": one file each), or the pages to split after ("3, 7").
 */
fun planSplit(mode: SplitMode, input: String, pageCount: Int): SplitPlan {
    fun bad(m: String) = SplitPlan(emptyList(), m)
    val pieces: List<List<Int>> = when (mode) {
        SplitMode.EverySinglePage -> (0 until pageCount).map { listOf(it) }
        SplitMode.OddAndEven -> {
            if (pageCount < 2) return bad("This file has one page, so there is nothing to split into odd and even pages.")
            listOf((0 until pageCount step 2).toList(), (1 until pageCount step 2).toList())
        }
        SplitMode.EveryFewPages -> {
            val n = input.trim().toIntOrNull() ?: return bad("Type how many pages each file should have, for example 5.")
            if (n < 1) return bad("Each file needs at least 1 page.")
            if (n >= pageCount) return bad("This file has $pageCount page${if (pageCount == 1) "" else "s"}, so $n per file would make just one file. Type a smaller number.")
            (0 until pageCount).chunked(n)
        }
        SplitMode.PageRanges -> {
            if (input.isBlank()) return bad("Type the pages for each file, for example 1-3, 5, 7-9. Each comma makes a new file.")
            val out = ArrayList<List<Int>>()
            for (part in input.split(',')) {
                when (val r = parsePageRange(part.trim().ifEmpty { "x" }, pageCount)) {
                    is RangeResult.Problem -> return bad(r.message)
                    is RangeResult.Pages -> out += listOf(r.pages)
                }
            }
            out
        }
        SplitMode.AfterPages -> {
            if (input.isBlank()) return bad("Type the pages to split after, for example 3, 7. A new file starts on the page after each one.")
            val cuts = sortedSetOf<Int>()
            for (part in input.split(',')) {
                val n = part.trim().toIntOrNull() ?: return bad("\"${part.trim()}\" is not a page number. Write pages like 3, 7.")
                if (n < 1 || n >= pageCount) return bad("Splitting after page $n does not work: this file has $pageCount pages, so choose a page from 1 to ${pageCount - 1}.")
                cuts += n
            }
            val out = ArrayList<List<Int>>(); var start = 0
            for (c in cuts) { out += listOf((start until c).toList()); start = c }
            out += listOf((start until pageCount).toList()); out
        }
    }
    if (pieces.size > MAX_SPLIT_FILES) return bad("That would make ${pieces.size} files. Leaf makes up to $MAX_SPLIT_FILES at once; choose fewer.")
    if (pieces.size < 2 && mode != SplitMode.PageRanges) return bad("That would make only one file. Choose a way that makes two or more.")
    return SplitPlan(pieces, null)
}

/** "pages 1-3", "page 4", "pages 1-3, 5" for a list of zero-based pages. */
fun pagesLabel(pages: List<Int>): String {
    if (pages.size == 1) return "page ${pages[0] + 1}"
    val runs = ArrayList<String>(); var i = 0
    while (i < pages.size) {
        var j = i
        while (j + 1 < pages.size && pages[j + 1] == pages[j] + 1) j++
        runs += if (j == i) "${pages[i] + 1}" else if (j == i + 1) "${pages[i] + 1}, ${pages[j] + 1}" else "${pages[i] + 1}-${pages[j] + 1}"
        i = j + 1
    }
    return "pages " + runs.joinToString(", ")
}

/**
 * Names for the new files, without ".pdf". The pieces the person ticked are joined with "-": the original name, the number
 * (padded so the files sort in order: 01, 02, ...) and the pages ("p1-3"). Nothing ticked falls back to the number so names never collide.
 */
fun splitNames(original: String, pieces: List<List<Int>>, useName: Boolean, useNumber: Boolean, usePages: Boolean): List<String> {
    val width = pieces.size.toString().length
    val clean = { s: String -> s.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimEnd('.') }
    val names = pieces.mapIndexed { i, p ->
        val bits = ArrayList<String>()
        if (useName) bits += original
        if (useNumber || (!usePages && !useName)) bits += (i + 1).toString().padStart(width, '0')
        if (usePages) bits += pagesLabel(p).replace("pages ", "p").replace("page ", "p").replace(", ", "_")
        clean(bits.joinToString("-")).ifEmpty { "part" }
    }
    // Two files must never get the same name (a later one would replace an earlier one).
    val seen = HashMap<String, Int>()
    return names.map { n -> val k = n.lowercase(); val c = (seen[k] ?: 0) + 1; seen[k] = c; if (c == 1) n else "$n-$c" }
}
