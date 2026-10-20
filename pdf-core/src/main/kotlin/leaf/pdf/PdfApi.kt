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
