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

/**
 * A link that can be edited: [id] names it for [PdfDocument.changeLink] and friends (ids change after any edit, so read the list again),
 * [rect] is its box on page [page] (zero-based) as displayed. Exactly one of [uri] and [destPage] is set, or neither when the link goes somewhere Leaf cannot show ([other]).
 */
class LinkSpot(val id: String, val page: Int, val rect: PageRect, val uri: String?, val destPage: Int?, val other: Boolean)

/** A box on a page as fractions (0..1) of the page as displayed, origin top-left. */
class PageRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * What Leaf found out about one signature in a file. [valid]: the signature matches the signed part and the certificate was in date. [coversWholeFile]:
 * nothing was added after it. [laterBytes]: how many bytes follow the signed part. [issuerKnown]: Windows (or, on the phone, Android) trusts who issued the certificate.
 * [problem] is a plain sentence when something is wrong, else null. Revocation (a withdrawn certificate) is never checked: Leaf works offline.
 */
class SignatureCheck(
    val signer: String, val reason: String, val location: String, val signedAt: String?,
    val valid: Boolean, val coversWholeFile: Boolean, val laterBytes: Int, val issuerKnown: Boolean, val problem: String?,
)

/** One place where searched text occurs: a short [snippet] of the words around it (the match is [matchStart] until [matchEnd] in the snippet) and one box per line it covers. */
class TextMatch(val snippet: String, val matchStart: Int, val matchEnd: Int, val rects: List<PageRect>)

/** Result of searching one page. [hasText] is false when the page has no text at all (for example a scanned image). */
class PageSearch(val hasText: Boolean, val matches: List<TextMatch>)

/** A point on a page as fractions (0..1) of the page as displayed, origin top-left. */
class PagePoint(val x: Float, val y: Float)

enum class MarkupKind { Highlight, Underline, Strike }
enum class ShapeKind { Line, Arrow, Rectangle, Ellipse }

/**
 * Colours of the notes Leaf writes into PDFs (0xRRGGBB). They are document content, not interface theme, so they live here and
 * not in the design tokens (decision 2026-10-21). Values are from the Claude Design "Add notes" screens 04 and 39.
 */
object NoteColours {
    val markers = listOf(0xF5E27A, 0x9AD3A0, 0x9CC8F0, 0xF0B7C8)
    val pens = listOf(0x2B2A26, 0x5F5B52, 0x2F7A4A, 0x1F5C99, 0xB4372B, 0x7A4FA0)
}

/** A note to add to a page. Everything is in page fractions (see [PagePoint]); [colour] is 0xRRGGBB; sizes are in points. */
sealed class Note(val page: Int, val colour: Int) {
    /** Highlight, underline or strikethrough over [lines] (one box per line of text). */
    class Markup(page: Int, colour: Int, val kind: MarkupKind, val lines: List<PageRect>) : Note(page, colour)
    /** A pop-up comment pinned at [at]. */
    class Comment(page: Int, colour: Int, val at: PagePoint, val text: String) : Note(page, colour)
    /** Freehand strokes, each a list of points. */
    class Ink(page: Int, colour: Int, val strokes: List<List<PagePoint>>, val widthPt: Float) : Note(page, colour)
    /** A line, arrow, rectangle or ellipse dragged from [from] to [to]. [filled] adds a light version of the colour inside. */
    class Shape(page: Int, colour: Int, val kind: ShapeKind, val from: PagePoint, val to: PagePoint, val widthPt: Float, val filled: Boolean) : Note(page, colour)
    /** Typed text in a box. */
    class TextBox(page: Int, colour: Int, val rect: PageRect, val text: String, val sizePt: Float) : Note(page, colour)
    /** A picture (a signature, say) filling [rect]. [png] is a PNG, usually with a see-through background; it is shown upright on the page whatever the page's turn. */
    class Picture(page: Int, val rect: PageRect, val png: ByteArray, val label: String) : Note(page, 0)
}

enum class NoteKind { Highlight, Underline, Strike, Comment, Drawing, Line, Arrow, Rectangle, Ellipse, Text, Picture, Other }

/**
 * A note found in a PDF (made by Leaf or by another program). [id] stays valid for one document version and is what delete and edit take.
 * [text] is the comment, or for a highlight/underline/strikethrough the words it covers. [bounds] is where to jump to.
 */
/** [turn]: for a text box, how far its words are turned clockwise as shown (0, 90, 180 or 270); 0 for other notes. */
class NoteInfo(val id: String, val page: Int, val kind: NoteKind, val colour: Int, val text: String, val bounds: PageRect, val sizePt: Float = 0f, val turn: Int = 0)

/** The words used for a kind of note in a summary. */
fun NoteKind.summaryLabel(): String = when (this) {
    NoteKind.Highlight -> "Highlight"; NoteKind.Underline -> "Underline"; NoteKind.Strike -> "Struck out"; NoteKind.Comment -> "Comment"
    NoteKind.Drawing -> "Drawing"; NoteKind.Line -> "Line"; NoteKind.Arrow -> "Arrow"; NoteKind.Rectangle -> "Rectangle"; NoteKind.Ellipse -> "Ellipse"
    NoteKind.Text -> "Text"; NoteKind.Picture -> "Picture"; NoteKind.Other -> "Note"
}

/**
 * A plain-text summary of [notes] for sharing: a heading, a count, then each page that has notes with one line per note (its kind and its words).
 * Pictures and shapes with no words are counted but only named. Notes are listed in page order, and in reading order (top to bottom) within a page.
 */
fun summariseNotes(title: String, notes: List<NoteInfo>): String {
    val sb = StringBuilder()
    sb.append("Notes in ").append(title).append('\n')
    if (notes.isEmpty()) return sb.append("\nThis PDF has no notes.\n").toString()
    sb.append(notes.size).append(if (notes.size == 1) " note" else " notes").append(" on ").append(notes.map { it.page }.distinct().size).append(if (notes.map { it.page }.distinct().size == 1) " page" else " pages").append('\n')
    for ((page, list) in notes.groupBy { it.page }.toSortedMap()) {
        sb.append("\nPage ").append(page + 1).append('\n')
        for (n in list.sortedBy { it.bounds.top }) {
            val words = n.text.trim().replace(Regex("\\s+"), " ")
            sb.append("- ").append(n.kind.summaryLabel()).append(if (words.isEmpty()) "" else ": $words").append('\n')
        }
    }
    return sb.toString()
}

/** A unit for measuring on a page (F008). [pointsPer] is how many PDF points make one of it (a point is 1/72 inch). */
enum class MeasureUnit(val label: String, val short: String, val pointsPer: Double) {
    Millimetres("Millimetres", "mm", 72.0 / 25.4), Centimetres("Centimetres", "cm", 72.0 / 2.54), Inches("Inches", "in", 72.0), Points("Points", "pt", 1.0);

    /** [points] written in this unit, with sensible decimals ("12.5 mm"). */
    fun length(points: Double): String = number(points / pointsPer) + " " + short
    /** [squarePoints] written as an area in this unit ("6.4 cm2"). */
    fun area(squarePoints: Double): String = number(squarePoints / (pointsPer * pointsPer)) + " " + short + "\u00B2"
    private fun number(v: Double): String = if (v >= 100) "%.0f".format(v) else if (v >= 10) "%.1f".format(v) else "%.2f".format(v)
}

/** The straight-line distance in points between two places given as page fractions on a page [widthPt] by [heightPt] as shown. */
fun distancePoints(x1: Float, y1: Float, x2: Float, y2: Float, widthPt: Float, heightPt: Float): Double =
    Math.hypot(((x2 - x1) * widthPt).toDouble(), ((y2 - y1) * heightPt).toDouble())

/** [Signature] is an empty box where someone signs with a certificate later (F034); it is never filled in like the others. */
enum class FieldKind { Text, Check, Radio, Dropdown, List, Signature }

/**
 * A form field to make. [name] is what the field is called in the file (no full stops). For a radio button, [name] is the group and the first of
 * [options] is this button's own choice (a later button with the same name joins the group). For a drop-down or list, [options] are the choices.
 * [defaultValue] is what the field holds to begin with: text, a choice, or any non-empty text to start a tick box ticked.
 */
class FieldSpec(
    val kind: FieldKind, val name: String, val page: Int, val rect: PageRect,
    val options: List<String> = emptyList(), val multiline: Boolean = false, val multiSelect: Boolean = false,
    val required: Boolean = false, val defaultValue: String = "",
)

/** What to change about an existing field: only the parts that are not null. An empty [defaultValue] clears the starting value. */
class FieldChange(
    val newName: String? = null, val required: Boolean? = null, val options: List<String>? = null,
    val multiline: Boolean? = null, val multiSelect: Boolean? = null, val defaultValue: String? = null,
)

/** One place on a page where a form field is drawn. [choice] is the value this spot stands for in a check box or radio group, else null. */
class FormSpot(val page: Int, val bounds: PageRect, val choice: String?)

/**
 * A fill-in field. [name] is the field's full name and is what [PdfDocument.setFormValue] takes. [values] is what is filled in now
 * (empty for blank; a text field has at most one; a multi-select list may have several; a check box has its on-value or nothing).
 * [options] are the choices of a dropdown or list, as shown. [spots] is every place it appears (a radio group has one per choice).
 */
class FormField(
    val name: String, val label: String, val kind: FieldKind, val values: List<String>, val options: List<String>,
    val multiline: Boolean, val multiSelect: Boolean, val readOnly: Boolean, val required: Boolean, val spots: List<FormSpot>,
)

/**
 * The characters of one page: [codes] are code points, [boxes] one box per character as page fractions (white space may have an empty box),
 * and [lines] the line each character belongs to (counting from 0; -1 for white space). Lines are worked out in the page's own space,
 * so text on a turned page still groups into lines.
 */
class PageChars(val codes: IntArray, val boxes: List<PageRect>, val lines: IntArray) {
    val count: Int get() = codes.size
}

/**
 * One line of text (or the part of a line in one font, size and colour) that Leaf can show and change (F019). [id] names it for
 * [PdfView.checkTextEdit] and [PdfDocument.editText] and only holds for this version of the file. [rect] is where it sits on the page
 * as fractions. When [editable] is false, [why] says in plain words why Leaf cannot change it.
 */
class TextRun(
    val id: String, val page: Int, val rect: PageRect, val text: String, val fontName: String, val fontSize: Float,
    val editable: Boolean, val why: String?, val align: TextAlign = TextAlign.Left,
)

/** How a line sits against the lines around it, guessed from the page. A change keeps this: centred text stays centred. */
enum class TextAlign { Left, Centre, Right }

/** How a change to a [TextRun] can be made. */
enum class TextEditKind {
    /** The PDF's own font has every letter needed: the text changes in place and keeps its look. */
    SameFont,
    /** The PDF's font lacks some letters: the whole line is drawn again in [TextEditCheck.replacementFont] and the old text is removed. */
    Redraw,
    /** It cannot be done; [TextEditCheck.message] says why. */
    Impossible,
}

/** What would happen if [PdfDocument.editText] were called with this text. [message] is plain words for the user; [missing] lists the letters the PDF's font lacks. */
class TextEditCheck(val kind: TextEditKind, val message: String, val replacementFont: String?, val missing: String, val tooWide: Boolean, val align: TextAlign = TextAlign.Left)

/** What a PDF says about itself. The first four can be edited; the rest is read-only. Dates are milliseconds since 1970, or null when the file has none. */
class DocProperties(
    val title: String, val author: String, val subject: String, val keywords: String,
    val madeWith: String, val producer: String, val createdMillis: Long?, val changedMillis: Long?,
    val pdfVersion: String, val pageCount: Int, val firstPageWidthPt: Float, val firstPageHeightPt: Float,
    val fileBytes: Long, val hasForm: Boolean, val hasNotes: Boolean, val hasBookmarks: Boolean,
)

/** What "Remove hidden details" can take out of a PDF. [onByDefault] is false for things people often want to keep. */
enum class SanitiseItem(val label: String, val help: String, val warning: String?, val onByDefault: Boolean) {
    Details("Title, author and other details", "The name of the author, the program that made the file and similar facts. Other people can read them in the file's properties.", null, true),
    Scripts("Scripts that run by themselves", "JavaScript: small programs inside the PDF that can run when it opens or when something on a page is clicked.", null, true),
    FieldScripts("Scripts in form fields", "Small programs that check or add up what is typed into a form.", "Form totals and number formatting will stop working.", false),
    Attachments("Attached files", "Other files tucked inside the PDF. They stay out of sight until someone looks for them.", null, true),
    Launch("Links that open files or send data", "Links that start another file or program, or send form answers somewhere. Ordinary web links are kept.", null, true),
    HiddenLayers("Hidden layers", "Parts of the page that are switched off, so nobody sees them, but are still in the file.", null, true),
    Leftovers("Page pictures and program data", "Small preview pictures of the pages, and notes the program that made the file left for itself.", null, true),
    Notes("Notes and comments", "Highlights, comments, drawings and pictures that were added on top of the pages. People can see these, so they are not ticked for you.", null, false),
}

/** How many of each [SanitiseItem] a file holds. */
class SanitiseSurvey(val found: Map<SanitiseItem, Int>) {
    fun count(item: SanitiseItem): Int = found[item] ?: 0
    val total: Int get() = found.values.sum()
}

/** What [PdfDocument.sanitise] took out, and how many places it could not safely clean (so it left them as they were). */
class SanitiseResult(val removed: Map<SanitiseItem, Int>, val notRemoved: Int)

/** The kinds of mark Leaf puts on pages, and can take off again. */
/** Space to cut from each side of a page, as the page is shown, in points (1 point = 1/72 inch). */
class PageMargins(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    val isEmpty: Boolean get() = left <= 0f && top <= 0f && right <= 0f && bottom <= 0f
}

/** Paper sizes people ask for, upright, in points. */
enum class PaperSize(val label: String, val widthPt: Float, val heightPt: Float) {
    A3("A3", 841.89f, 1190.55f), A4("A4", 595.28f, 841.89f), A5("A5", 419.53f, 595.28f), Letter("Letter", 612f, 792f), Legal("Legal", 612f, 1008f);
    val mmLabel: String get() = "${Math.round(widthPt * 25.4f / 72f)} x ${Math.round(heightPt * 25.4f / 72f)} mm"
}

/** What happens to a page's contents when the paper changes size. */
enum class ResizeFit(val label: String, val help: String) {
    Fit("Make the contents fit", "The page's contents grow or shrink, in proportion, to fill the new paper, and sit in the middle."),
    Keep("Keep the contents the same size", "The contents stay as big as they are and sit in the middle. Extra paper stays empty; on smaller paper the edges are cut off.")
}

/**
 * The new paper for [resizePages]. With [matchDirection] a page that is wider than it is tall gets the size turned sideways too, so a landscape page
 * stays landscape; without it every page gets exactly [widthPt] by [heightPt].
 */
class ResizeSpec(val widthPt: Float, val heightPt: Float, val fit: ResizeFit = ResizeFit.Fit, val matchDirection: Boolean = true) {
    /** The size, as shown, that a page now [shownWidth] by [shownHeight] points gets (turned sideways when its direction is to be kept). */
    fun sizeFor(shownWidth: Float, shownHeight: Float): Pair<Float, Float> {
        val turned = matchDirection && shownWidth != shownHeight && ((shownWidth > shownHeight) != (widthPt > heightPt))
        return if (turned) heightPt to widthPt else widthPt to heightPt
    }
}

/** Millimetres to points (1 point = 1/72 inch). */
fun mmToPoints(mm: Float): Float = mm * 72f / 25.4f

/** Points to millimetres. */
fun pointsToMm(pt: Float): Float = pt * 25.4f / 72f

enum class PageMarkKind(val label: String) { Watermark("Watermark"), Header("Header"), Footer("Footer"), Numbers("Page numbers"), Bates("Bates numbers"), Colour("Colour change") }

/** Where a page number goes. */
enum class MarkPlace(val label: String, val top: Boolean) {
    TopLeft("Top left", true), TopCentre("Top middle", true), TopRight("Top right", true),
    BottomLeft("Bottom left", false), BottomCentre("Bottom middle", false), BottomRight("Bottom right", false),
}

/** How a page number reads. [pattern] uses {page} and {pages}. */
enum class NumberStyle(val label: String, val pattern: String) {
    Plain("3", "{page}"), Page("Page 3", "Page {page}"), PageOf("Page 3 of 10", "Page {page} of {pages}"), Slash("3 / 10", "{page} / {pages}"),
}

/** A watermark: big, light text across the page. [scale] is 0.5..1 of the largest size that fits; [opacity] 0.05..1; [colour] is 0xRRGGBB; [diagonal] false means straight across. [behind] puts it under the page's own content. */
class WatermarkSpec(val text: String, val scale: Float = 0.8f, val opacity: Float = 0.25f, val colour: Int = 0x7A7A7A, val diagonal: Boolean = true, val behind: Boolean = false)

/**
 * Words at the top and bottom of each page, in three places each. Blank places are left out. {page}, {pages}, {date} and {file} are replaced
 * on each page. [marginPt] is the distance from the page edge.
 */
class HeaderFooterSpec(
    val headerLeft: String = "", val headerCentre: String = "", val headerRight: String = "",
    val footerLeft: String = "", val footerCentre: String = "", val footerRight: String = "",
    val sizePt: Float = 10f, val colour: Int = 0x5F5B52, val marginPt: Float = 28f,
) { val isEmpty: Boolean get() = listOf(headerLeft, headerCentre, headerRight, footerLeft, footerCentre, footerRight).all { it.isBlank() } }

/** Page numbers: the first chosen page gets [startAt], the next one more, and so on. */
class NumberSpec(val place: MarkPlace = MarkPlace.BottomCentre, val style: NumberStyle = NumberStyle.PageOf, val startAt: Int = 1, val sizePt: Float = 10f, val colour: Int = 0x5F5B52, val marginPt: Float = 28f)

/**
 * Bates numbers: a running reference such as "ACME-000123" stamped on every chosen page (law offices use them to name every page of a case).
 * [prefix] and [suffix] are optional words around the number; [digits] (1..9) is how many digits it is padded to with zeros; the first chosen page gets [startAt].
 */
class BatesSpec(val prefix: String = "", val digits: Int = 6, val startAt: Int = 1, val suffix: String = "", val place: MarkPlace = MarkPlace.BottomRight, val sizePt: Float = 10f, val colour: Int = 0x5F5B52, val marginPt: Float = 28f) {
    /** The text for the [n]th number (the first is [startAt]). */
    fun label(n: Int): String = prefix + (startAt + n).toString().padStart(digits, '0') + suffix
}

/** A change to every colour on a page: all greys, or every colour turned to its opposite (white paper becomes black). Words and drawings stay as they are underneath. */
enum class ColourChange(val label: String, val help: String) {
    Grey("Greys only", "Every colour becomes a shade of grey, as if printed on a black and white printer."),
    Invert("Opposite colours", "Every colour turns to its opposite: white paper becomes black and black words become white. Handy for reading at night."),
}

/** The paper of a sheet that holds several pages. [Same] is the size of the first page. */
enum class SheetPaper(val label: String) { A4("A4"), Letter("US Letter"), Same("Same size as page 1") }

/** Several pages on each sheet: [cols] across and [rows] down, on [paper] (turned sideways when [landscape]). [marginPt] is the empty edge of the sheet, [gapPt] the space between pages, [border] a thin line round each page. */
class SheetSpec(val cols: Int = 2, val rows: Int = 1, val paper: SheetPaper = SheetPaper.A4, val landscape: Boolean = true, val marginPt: Float = 14f, val gapPt: Float = 10f, val border: Boolean = true)

// ---- Helper programs: fast web view, PDF/A, other formats, spelling (F060, F058, F056, F009, F026) ----

/** What making a PDF/A copy did: the [part] made, how many [droppedAnnotations] (notes that are not allowed in PDF/A) were left out, and any other [warnings] the converter gave. */
class PdfAResult(val part: Int, val droppedAnnotations: Int, val warnings: List<String>)

/** A family of files Leaf can turn into PDF: [label] says which, [extensions] are lower-case without the dot, [tool] is the program that does it and [available] whether it can run now. [missingHelp] says how to get it. */
class DocumentKind(val label: String, val extensions: List<String>, val tool: String, val available: Boolean, val missingHelp: String)

/** A language Leaf can check spelling in. [code] is what the checker is told ("en_GB"). */
class SpellLanguage(val code: String, val name: String)

// ---- Repair (F060) ----

/**
 * What repairing a damaged file found: [pagesFound] it could count, [pagesKept] in the new copy, the zero-based [lostPages] that could not be read and were left out,
 * and [removedParts] unreadable pictures or other page parts that were taken off pages that were otherwise kept.
 */
class RepairResult(val pagesFound: Int, val pagesKept: Int, val lostPages: List<Int>, val removedParts: Int = 0)

// ---- Accessibility check (F072) ----

enum class AccessStatus { Pass, Warn, Fail }

/** A change Leaf can make for you to improve accessibility. */
enum class AccessFix { Language, TitleBar, TabOrder, ClaimUa }

/** One line of the accessibility report: [title] says what was looked at, [detail] says what was found in plain words, [fix] is a change Leaf can make, if any. */
class AccessCheck(val id: String, val title: String, val status: AccessStatus, val detail: String, val fix: AccessFix? = null, val tag: String? = null)

/**
 * F072: one part of a file's reading structure (a tag), as listed in the tag editor. [id] is its place in the tree ("0.3.1") and stays
 * valid until the next change. [text] is what a screen reader would read; [page] and [bounds] say where it is drawn.
 */
class TagNode(val id: String, val depth: Int, val type: String, val text: String, val page: Int?, val bounds: PageRect?, val alt: String?, val language: String?, val hasParts: Boolean)

/** The plain words for a tag type. */
fun tagLabel(type: String): String = when (type) {
    "Document" -> "Document"; "P" -> "Paragraph"; "L" -> "List"; "LI" -> "List item"; "LBody" -> "List item text"; "Lbl" -> "List mark"
    "Figure" -> "Picture"; "Caption" -> "Caption"; "Table" -> "Table"; "TR" -> "Table row"; "TH" -> "Header cell"; "TD" -> "Cell"
    "Link" -> "Link"; "Form" -> "Form field"; "Annot" -> "Note"; "BlockQuote" -> "Quotation"; "Code" -> "Code"; "Formula" -> "Formula"
    "Span" -> "Part of a line"; "Sect" -> "Section"; "Part" -> "Part"; "Div" -> "Group"; "TOC" -> "Contents list"; "TOCI" -> "Contents entry"
    else -> if (type.matches(Regex("H[1-6]"))) "Heading ${type.drop(1)}" else if (type == "H") "Heading" else type
}

/** Types a tag without parts inside can be changed to. */
val TAG_TYPES = listOf("H1", "H2", "H3", "H4", "H5", "H6", "P", "Figure", "Caption", "BlockQuote", "Code", "Formula")

/** F072: a change to the tags; each is one undo step. */
sealed class TagEdit {
    class Retype(val id: String, val type: String) : TagEdit()
    class Move(val id: String, val up: Boolean) : TagEdit()
    class JoinNext(val id: String) : TagEdit()
    class Split(val id: String) : TagEdit()
    /** The words a screen reader says instead of the picture (alternative text); empty takes it away. */
    class Describe(val id: String, val text: String) : TagEdit()
    class Language(val id: String, val language: String) : TagEdit()
    /** Not read aloud: the content becomes decoration (an artifact) and the tag goes. */
    class Decoration(val id: String) : TagEdit()
    /**
     * The tagged text inside [area] of [page] becomes a table: [rows] and [columns] are the inner edges (fractions of the page),
     * the first [headerRows] rows and [headerColumns] columns are header cells.
     */
    class Table(val page: Int, val area: PageRect, val rows: List<Float>, val columns: List<Float>, val headerRows: Int, val headerColumns: Int) : TagEdit()
}

/** A suggested grid for a table: inner row and column edges as fractions of the page. */
class TableGrid(val rows: List<Float>, val columns: List<Float>)

// ---- Attachments (F016) ----

/** A file carried inside a PDF. [key] names it for [PdfDocument.attachmentBytes] and [PdfDocument.removeAttachment]; [name] is what to show. */
class AttachmentInfo(val key: String, val name: String, val sizeBytes: Int, val description: String)

// ---- Compare two PDFs (F067) ----

/** One place where the words differ: [removed] is what the first file has there and the second does not, [added] the other way round (either may be empty). */
class WordChange(val removed: String, val added: String)

/**
 * How page [page] (zero-based, in the first file) differs from page [pageB] of the second ([pageB] is null when the second file has no such page).
 * [removedWords] and [addedWords] count words only in the first and only in the second; [changes] are the first few places; [pictureDifference] is the share (0 to 1) of
 * the page's pixels that look different when both pages are drawn.
 */
class PageComparison(val page: Int, val pageB: Int?, val removedWords: Int, val addedWords: Int, val changes: List<WordChange>, val pictureDifference: Float) {
    val identical: Boolean get() = removedWords == 0 && addedWords == 0 && pictureDifference < 0.001f
}

/** The result of comparing two files: how many pages each has and a [PageComparison] for every page of the longer one. */
class ComparisonResult(val pagesA: Int, val pagesB: Int, val pages: List<PageComparison>) {
    val different: List<PageComparison> get() = pages.filter { !it.identical }
}

/**
 * Compares two lists of words and returns the places where they differ, in order. Matching words are kept; each stretch between matches
 * that differs becomes one [WordChange].
 */
fun diffWords(a: List<String>, b: List<String>): List<WordChange> {
    // trim the shared start and end first: most pages are nearly the same
    var lo = 0; while (lo < a.size && lo < b.size && a[lo] == b[lo]) lo++
    var ea = a.size; var eb = b.size; while (ea > lo && eb > lo && a[ea - 1] == b[eb - 1]) { ea--; eb-- }
    val x = a.subList(lo, ea); val y = b.subList(lo, eb)
    if (x.isEmpty() && y.isEmpty()) return emptyList()
    if (x.isEmpty() || y.isEmpty() || x.size.toLong() * y.size > 25_000_000L) return listOf(WordChange(x.joinToString(" "), y.joinToString(" ")))
    // longest common subsequence
    val l = Array(x.size + 1) { IntArray(y.size + 1) }
    for (i in x.size - 1 downTo 0) for (j in y.size - 1 downTo 0) l[i][j] = if (x[i] == y[j]) l[i + 1][j + 1] + 1 else maxOf(l[i + 1][j], l[i][j + 1])
    val out = ArrayList<WordChange>(); var i = 0; var j = 0
    val rem = ArrayList<String>(); val add = ArrayList<String>()
    fun flush() { if (rem.isNotEmpty() || add.isNotEmpty()) { out += WordChange(rem.joinToString(" "), add.joinToString(" ")); rem.clear(); add.clear() } }
    while (i < x.size || j < y.size) {
        when {
            i < x.size && j < y.size && x[i] == y[j] -> { flush(); i++; j++ }
            j < y.size && (i == x.size || l[i][j + 1] >= l[i + 1][j]) -> { add += y[j]; j++ }
            else -> { rem += x[i]; i++ }
        }
    }
    flush()
    return out
}

/** The kinds of answers file: FDF (Adobe's own) and XFDF (the same in plain XML text). */
enum class FormDataFormat(val label: String, val extension: String) { Fdf("FDF", "fdf"), Xfdf("XFDF (plain text)", "xfdf") }

/** What filling a form from an answers file did: how many answers went in, the field names the file had that this form does not, and fields that refused an answer (with the reason). */
class FormImportResult(val filled: Int, val missing: List<String>, val refused: List<String>)

/** How many marks Leaf added are on the pages, by kind (one per page it was put on). */
class PageMarkSurvey(val counts: Map<PageMarkKind, Int>) {
    fun count(kind: PageMarkKind) = counts[kind] ?: 0
    val total: Int get() = counts.values.sum()
}

/** What "Make part of the page" would act on: [notes] that can be drawn into the page, [notesLeft] that cannot (no picture of their own, or they must stay upright), and [formFields] with their answers. */
class FlattenSurvey(val notes: Int, val notesLeft: Int, val formFields: Int)

/** A picture drawn on a page: where it sits ([rect], fractions of the shown page), its size in pixels and kind. [cannotEdit] is the plain reason it can only be saved, or null when it can also be swapped and taken off. */
class PageImage(val id: String, val page: Int, val rect: PageRect, val pixelsWide: Int, val pixelsHigh: Int, val format: String, val cannotEdit: String?)

/** A picture taken out of a PDF as the bytes of a file, with its file ending ("jpg" or "png"). */
class ExtractedImage(val bytes: ByteArray, val extension: String)

/** What [PdfDocument.flatten] did: notes and form fields drawn into the pages, and notes it left as they were. */
class FlattenResult(val notes: Int, val notesLeft: Int, val formFields: Int)

/** A page size in plain words, such as "A4 (210 x 297 mm)", for a page [widthPt] x [heightPt] points (either way up). */
fun pageSizeLabel(widthPt: Float, heightPt: Float): String {
    val mm = { pt: Float -> pt * 25.4f / 72f }
    val w = minOf(widthPt, heightPt); val h = maxOf(widthPt, heightPt)
    val known = listOf("A3" to (842f to 1191f), "A4" to (595f to 842f), "A5" to (420f to 595f), "Letter" to (612f to 792f), "Legal" to (612f to 1008f))
    val name = known.firstOrNull { (_, s) -> kotlin.math.abs(w - s.first) <= 3f && kotlin.math.abs(h - s.second) <= 3f }?.first
    val size = "${mm(w).let { Math.round(it) }} x ${mm(h).let { Math.round(it) }} mm"
    return if (name != null) "$name ($size)" else size
}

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
    /** Every character of page [index] with its box, for selecting text. Empty when the page has no text. Blocks; call off the UI thread. */
    fun chars(index: Int): PageChars
    /** Notes (not links, form fields or pop-ups) on page [index]. Blocks; call off the UI thread. */
    fun notes(index: Int): List<NoteInfo>
    /** Every note in the document, in page order, reading the file once. Blocks; call off the UI thread. */
    fun allNotes(): List<NoteInfo>
    /** The picture of note [id] (a signature or other picture) as an upright PNG, or null if that note is not a picture. Blocks; call off the UI thread. */
    fun notePicture(id: String): ByteArray?
    /** Every fill-in field of the document in page order (empty if it has no form). Reads the file once. Blocks; call off the UI thread. */
    fun formFields(): List<FormField>
    /** Every certificate signature box of the document ([FieldKind.Signature]); [FormField.values] holds the signer's name once it is signed, else it is empty. Blocks; call off the UI thread. */
    fun signatureBoxes(): List<FormField>
    /** The lines of text on page [index] that can be shown for editing (empty for a scan with no text). Reads the file. Blocks; call off the UI thread. */
    fun textRuns(index: Int): List<TextRun>
    /** What would happen if run [runId] of page [index] became [newText]: same font, redraw in another font, or not possible. Blocks; call off the UI thread. */
    fun checkTextEdit(index: Int, runId: String, newText: String): TextEditCheck
}

/**
 * An open document with editing and history. Every edit is undoable until the document is closed.
 * [save] overwrites the source file; [saveCopy] writes elsewhere and leaves the source untouched.
 */
/** Said when a change is made to a file with limits before its owner password was given ([PdfDocument.unlockForEditing]). */
const val EDIT_LIMITED = "The person who made this file limited what can be done with it. Type its owner password to change it; the changed file keeps the same limits."

interface PdfDocument : AutoCloseable {
    val view: PdfView
    val sourceName: String
    /** True when the file this was opened from limits copying its words and pictures and it was opened without the owner password: Save a copy would drop that limit, so it is refused. */
    val copyLimited: Boolean get() = false
    /**
     * Gives the owner password of a file with limits (no copying, no printing...), so it can be changed: every version keeps the same
     * limits and owner password. Returns false when [ownerPassword] is not the owner's. Until then a change is refused with [EDIT_LIMITED].
     */
    fun unlockForEditing(ownerPassword: String): Boolean = true
    val canUndo: Boolean
    val canRedo: Boolean
    /** True when the document differs from what is on disk. */
    val dirty: Boolean
    /** Increases after every edit/undo/redo so the UI knows to refresh. */
    val revision: Int
    fun rotatePage(index: Int, degrees: Int)
    fun deletePage(index: Int)
    fun movePage(from: Int, to: Int)
    /** Replaces the page list with [specs] in one undoable step: reorder, delete, duplicate, turn and new blank pages are all this. */
    fun arrange(specs: List<PageSpec>)
    /** Writes just [pages] (zero-based, document order) of the open version, including unsaved edits, to a new file. */
    /** A file whose owner turned off copying needs [ownerPassword] (see [PdfTools.copyLimited]); a working copy opened without it is refused. */
    fun extractPages(pages: List<Int>, target: java.io.File, ownerPassword: String? = null)
    /** Adds [pages] (zero-based) of another PDF so they start at page index [at] (the count puts them last). One undoable step. [ownerPassword] as for [extractPages], for [source]. */
    fun insertPagesFrom(source: java.io.File, pages: List<Int>, at: Int, ownerPassword: String? = null)
    /** Adds a copy of [pages] (zero-based) of [source] at each of [places] (see [insertPlaces]) in one undoable step. */
    fun insertPagesAt(source: java.io.File, pages: List<Int>, places: List<Int>, ownerPassword: String? = null)
    /**
     * F038: takes out [replace] (zero-based pages of this document) and puts [pages] (zero-based) of [source] where the first of them was,
     * in one undoable step. The counts need not match. [ownerPassword] as for [insertPagesFrom].
     */
    fun replacePages(replace: List<Int>, source: java.io.File, pages: List<Int>, ownerPassword: String? = null)
    /** Adds [notes] in one undoable step. */
    fun addNotes(notes: List<Note>)
    /** A plain-words reason why [text] cannot be written in a text box (for example a script Leaf has no font for), or null when it can. */
    fun noteTextProblem(text: String): String?
    /** Removes the note [id] (from [PdfView.notes]) in one undoable step. */
    fun deleteNote(id: String)
    /**
     * Moves and resizes picture or text box note [id] to [rect] (page fractions) in one undoable step. A text box keeps its words, size and colour and
     * is drawn again at the new width; it grows downwards if the words need more room than [rect] gives. Other kinds of note are refused in plain words.
     */
    fun moveNote(id: String, rect: PageRect)
    /** Changes the size ([sizePt], in points) and/or colour (0xRRGGBB) of text box note [id] in one undoable step; null leaves that as it is. */
    fun styleTextBox(id: String, sizePt: Float?, colour: Int?)
    /**
     * F020: turns text box note [id] [quarterTurns] quarter turns clockwise (negative turns the other way) about its middle, in one undoable step.
     * The box swaps width and height and stays on the page; its words, size and colour stay. Moving, resizing and restyling keep the turn.
     */
    fun turnTextBox(id: String, quarterTurns: Int)
    /**
     * Turns and/or crops picture note [id] in one undoable step. [keep] is the part of the picture to keep, in fractions of the picture
     * (null keeps all of it); the kept part stays where it was on the page, at the same size. Then the picture is turned [quarterTurns]
     * quarter turns clockwise (negative turns the other way) about its centre, and pulled back onto the page if that put it over the edge.
     * Other kinds of note are refused in plain words.
     */
    fun changePicture(id: String, quarterTurns: Int, keep: PageRect?)
    /**
     * F020: turns a picture note by any angle ([degrees], clockwise, -180..180) about its middle, at the same size; the box grows to hold the
     * turned corners (the new corners are see-through). Shrunk only if it would no longer fit on the page. One undo step.
     */
    fun tiltPicture(id: String, degrees: Float)
    /** The details of the open version (including unsaved changes). Reads the file; blocks, so call off the UI thread. */
    fun properties(): DocProperties
    /**
     * Sets the title, author, subject and keywords (blank clears one) and the "changed" date in one undoable step. Returns a plain sentence when
     * the file's second copy of these details (XMP) could not be brought in line, else null.
     */
    fun setProperties(title: String, author: String, subject: String, keywords: String): String?
    /** Puts a watermark on [pages] (zero-based) in one undoable step. Refuses, in plain words, text Leaf has no font for. */
    fun addWatermark(spec: WatermarkSpec, pages: List<Int>)
    /** Puts the header and footer words on [pages] in one undoable step. Refuses text that is too wide for the page. */
    fun addHeaderFooter(spec: HeaderFooterSpec, pages: List<Int>)
    /** Numbers [pages] in one undoable step. */
    fun addPageNumbers(spec: NumberSpec, pages: List<Int>)
    /** Stamps a Bates number on each of [pages]. Throws IllegalArgumentException with a plain sentence when the settings cannot work. */
    fun addBatesNumbers(spec: BatesSpec, pages: List<Int>)
    /** Changes how every colour on each of [pages] shows. The pages keep their words and drawings; the change can be taken off with [removePageMarks]. */
    fun changeColours(change: ColourChange, pages: List<Int>)
    /** Puts several pages on each sheet. All the document's pages are replaced by the sheets (one undo step); links, bookmarks and form fields of the combined pages are not kept. */
    fun arrangeSheets(spec: SheetSpec)
    /** Reorders the pages onto sheets for a folded booklet: two pages on each side of a sheet, blank pages filling up to a multiple of 4; one undo step. */
    fun makeBooklet(paper: SheetPaper)
    /** F043: every page, top to bottom, on one long page (for reading on screen or a long print); [gapPt] between pages. Shrunk only if it would pass the 200-inch limit PDF readers keep to. One undo step. */
    fun joinIntoOnePage(gapPt: Float = 0f)
    /** Puts the pages of [other] (a PDF file) on top of ([behind] false) or under the chosen [pages], first onto first; when [repeat] the pages of [other] start again once used up. */
    fun overlayPdf(other: java.io.File, behind: Boolean, pages: List<Int>, repeat: Boolean)
    /** The marks Leaf added to the open version. Reads the file; blocks, so call off the UI thread. */
    fun pageMarks(): PageMarkSurvey
    /** Takes off every mark of the given kinds that Leaf added, in one undoable step; returns how many it took off. Marks made by other programs are not touched. */
    fun removePageMarks(kinds: Set<PageMarkKind>): Int
    /**
     * Hides the edges of [pages] (zero-based): [margins] are cut from each side of the page as it is shown, in one undoable step. Nothing is deleted
     * from the file (the page keeps what is outside the new edge), so it can be brought back with [resetCrop]. Refuses margins that leave less than 20 points.
     */
    fun cropPages(margins: PageMargins, pages: List<Int>)
    /** Crops each of [pages] to its own printed area plus [paddingPt] of white on every side, in one undoable step; returns how many pages were cropped (a blank page is left alone). Blocks; call off the UI thread. */
    fun cropToContent(pages: List<Int>, paddingPt: Float): Int
    /**
     * Replaces the contents list (bookmarks) with [items] in one undoable step. Every item jumps to the top of its page ("fit page"); an item with no
     * page is kept as a heading that goes nowhere. An empty list removes the contents list. Pages outside the file are refused with a plain sentence.
     */
    fun setOutline(items: List<OutlineItem>)
    /** The pages (zero-based, in order) that show nothing but paper: no printing, notes or drawing once tiny specks and scanner edge lines are ignored. Looks at the pages as drawn; blocks, so call off the UI thread. [onProgress] gets (pages checked, pages). */
    fun blankPages(onProgress: (Int, Int) -> Unit = { _, _ -> }): List<Int>
    /**
     * F042: the pages that show sideways or upside down, each with the clockwise turn that makes it read upright. Text pages are judged by
     * the direction their letters run; pages without text (scans) are drawn and read by Tesseract's orientation model. Turns nothing.
     * Blocks; call off the UI thread. [onProgress] gets (pages checked, pages).
     */
    /**
     * F072: gives a file with no tags a reading structure: headings (by size), paragraphs, lists, pictures as figures, running heads,
     * page numbers and lines as decoration; links, fields and notes tagged; the language, a title and the window title set.
     * Refuses a file that already has tags and one with no text. Pictures still need descriptions (see the tag list). One undo step.
     * Returns how many parts were tagged.
     */
    fun autoTag(language: String): Int
    /** F072: the reading structure as a flat list in reading order (empty when the file has no tags). Reads the file; call off the UI thread. */
    fun tags(): List<TagNode>
    /** F072: changes the tags; one undo step. Refuses what cannot be done with a plain sentence. */
    fun editTags(edit: TagEdit)
    /** F072: rows and columns suggested from where the words inside [area] of [page] sit. */
    fun tableGrid(page: Int, area: PageRect): TableGrid
    fun sidewaysPages(onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }): List<PageTurn>
    /** Every clickable link box in the file that is a real link in the file (not a web address Leaf merely spotted in the text). Reads the file; blocks, so call off the UI thread. */
    fun linkSpots(): List<LinkSpot>

    /**
     * Cuts the letters whose middle is inside [rect] out of the page's own text on [page] (zero-based), keeping the rest of each line where it was.
     * Returns the words that were taken out. Throws with a plain sentence, changing nothing, when there were none (text that is part of a picture,
     * a form or a Type 3 font is not touched). One undoable step.
     */
    fun eraseText(page: Int, rect: PageRect): String

    /** The pictures page [page] (zero-based) draws, in drawing order. Reads the file; blocks, so call off the UI thread. Ids are good until the next change. */
    fun pageImages(page: Int): List<PageImage>

    /** The picture [id] of [page] as a file: the original JPEG when the page holds one, otherwise a PNG. Reads the file; blocks. */
    fun extractImage(page: Int, id: String): ExtractedImage

    /**
     * Swaps picture [id] on [page] for [picture] (the bytes of a PNG, JPG, BMP, GIF or TIFF file), keeping its place and shape: the new picture is
     * fitted inside the old box, not stretched. Only this page changes, even when other pages draw the same picture. One undoable step.
     * Throws with a plain sentence for a picture that can only be saved (inside a form, or inline) or a file that is not a picture.
     */
    fun replaceImage(page: Int, id: String, picture: ByteArray)

    /** Takes picture [id] off [page]. Other pages that draw the same picture keep it. One undoable step; same refusals as [replaceImage]. */
    fun deleteImage(page: Int, id: String)

    /**
     * Paints a filled box over [rect] on [page]: [colour] (0xRRGGBB), or the paper colour under it when null. The words under it stay in the
     * file and can still be found and copied; only Redact removes them. One undoable step.
     */
    fun whiteout(page: Int, rect: PageRect, colour: Int? = null)
    /** Adds a link box on [page] (zero-based) to a web or email address ([uri]) or to another page ([destPage], zero-based), in one undoable step. Refuses, in plain words, an address Leaf will not link to and a page the file does not have. */
    fun addLink(page: Int, rect: PageRect, uri: String?, destPage: Int?)
    /** Points the link [id] somewhere else, in one undoable step. Same refusals as [addLink]. */
    fun changeLink(id: String, uri: String?, destPage: Int?)
    /** Takes the link [id] off its page, in one undoable step. The words or picture under it are not touched. */
    fun deleteLink(id: String)
    /** Brings back everything outside the edges of [pages], in one undoable step; returns how many pages were cropped before. */
    fun resetCrop(pages: List<Int>): Int
    /** The pages (zero-based) whose edges are currently hidden. Reads the file; blocks, so call off the UI thread. */
    fun croppedPages(): List<Int>
    /** Gives [pages] a new paper size in one undoable step: the page is made [ResizeSpec.widthPt] by [ResizeSpec.heightPt] and its contents (notes, form fields and links too) are moved to suit. */
    fun resizePages(spec: ResizeSpec, pages: List<Int>)
    /** What [flatten] would act on. Reads the file; blocks, so call off the UI thread. */
    fun flattenSurvey(): FlattenSurvey
    /**
     * Draws the notes ([notes]) and/or form answers ([forms]) into the pages exactly as they look now and removes them as notes and fields, in
     * one undoable step. A note that has no picture of its own, or that must stay upright on a turned page, is left as it is and counted in [FlattenResult.notesLeft].
     */
    fun flatten(notes: Boolean, forms: Boolean): FlattenResult
    /** What hidden details the open version holds. Reads the file; blocks, so call off the UI thread. */
    fun sanitiseSurvey(): SanitiseSurvey
    /**
     * Takes the chosen kinds of hidden detail out in one undoable step. Never makes a page look different: a hidden layer is only removed
     * when every place that uses it could be cleaned, otherwise it stays (still hidden) and is counted in [SanitiseResult.notRemoved].
     */
    fun sanitise(items: Set<SanitiseItem>): SanitiseResult
    /** Changes the comment or text of note [id] in one undoable step. */
    fun updateNoteText(id: String, text: String)
    /** A plain-words reason why [values] cannot be put in field [name], or null when they can. */
    fun formValueProblem(name: String, values: List<String>): String?
    /** Fills in field [name] in one undoable step. An empty list clears it; a check box takes its on-value or nothing; a radio group takes one choice. */
    fun setFormValue(name: String, values: List<String>)
    /** Saves every answer in the form (as it is now, unsaved changes included) to [target]. Throws IllegalArgumentException with a plain sentence when the file has no form. */
    fun exportFormData(target: java.io.File, format: FormDataFormat)
    /** Fills the form from an FDF or XFDF file in one undo step. Answers that cannot be used are reported, not fatal; throws IllegalArgumentException when nothing can be read or the file has no form. */
    fun importFormData(source: java.io.File): FormImportResult

    /** Makes a form field (see [FieldSpec]) in one undoable step. Refusals are plain sentences and change nothing. */
    fun addFormField(spec: FieldSpec)
    /** Changes field [name] (see [FieldChange]) in one undoable step. */
    fun changeFormField(name: String, change: FieldChange)
    /** Moves or resizes where field [name] is drawn; [spot] counts a radio group's buttons from 0. One undoable step. */
    fun moveFormField(name: String, spot: Int, rect: PageRect)
    /** Takes field [name] out of the form, with every place it is drawn (a whole radio group). One undoable step. */
    fun deleteFormField(name: String)
    /** Looks at every page for places that seem meant to be filled in (underscore runs, lines beside a label, empty squares) and returns suggestions that nothing has been added for yet; changes nothing. Slow for long files: call off the UI thread. */
    fun detectFormFields(): List<FieldSpec>
    /** The files carried inside this PDF (the document's attachment list and file notes on pages). Reads the current version. */
    fun attachments(): List<AttachmentInfo>
    /** Looks at the current version of the file for the basics of accessibility and says what it finds. Changes nothing. Slow for long files: call off the UI thread. */
    fun checkAccessibility(): List<AccessCheck>
    /** Makes one accessibility improvement (one undo step). [value] is the language code for [AccessFix.Language] (like "en-GB"). A plain-words [IllegalArgumentException] if it cannot. */
    fun fixAccessibility(fix: AccessFix, value: String = "")
    /** The contents of one attached file. */
    fun attachmentBytes(key: String): ByteArray
    /** Carries [data] inside the PDF under [name] (renamed "name (2)" if taken). One undo step. */
    fun addAttachment(name: String, data: ByteArray, description: String = "")
    /** F016: pins [data] to [page] as a paperclip note near ([x], [y]) (fractions of the page as shown, the clip's top left). Opening the note in a reader offers the file. One undo step. */
    fun pinAttachment(page: Int, x: Float, y: Float, name: String, data: ByteArray, description: String = "")
    /** Takes an attached file out of the PDF. One undo step. */
    fun removeAttachment(key: String)
    /** Adds all of [fields] in one undo step. If one cannot be added (a clashing name, say) nothing is added and the plain reason is thrown. */
    fun addFormFields(fields: List<FieldSpec>)
    /** Sets the order the Tab key goes through the fields of [page] (zero-based) to [names]. One undoable step. */
    fun setFormTabOrder(page: Int, names: List<String>)
    /** The names of the fields on [page] (zero-based) in Tab order, a radio group once. Reads the file; blocks, so call off the UI thread. */
    fun formTabOrder(page: Int): List<String>
    /**
     * Changes run [runId] of page [index] to [newText] in one undoable step. When [PdfView.checkTextEdit] says [TextEditKind.Redraw] this
     * only happens if [redraw] is true (the user agreed); [TextEditKind.Impossible] is refused in plain words.
     */
    fun editText(index: Int, runId: String, newText: String, redraw: Boolean)
    /**
     * A live preview of [editText]: every call is applied to the version from before the first one, so [runId] stays the one that was picked, and
     * it replaces the previous call's result instead of adding a step. [commitDraft] keeps the last result as ONE undo step; [cancelDraft] goes
     * back. Any other change, Undo or Redo ends the draft (another change keeps it, Undo drops it). Save, Save a copy and the safety copy always
     * write the version from before the draft: a draft is not part of the file until it is kept.
     * Returns how the change can be made. When it cannot be shown (impossible, or a redraw that [redraw] did not allow) the page goes back
     * to the version before the draft.
     */
    fun draftText(index: Int, runId: String, newText: String, redraw: Boolean): TextEditCheck
    /** True while a draft from [draftText] is showing. */
    val hasDraft: Boolean
    fun commitDraft()
    fun cancelDraft()
    fun undo()
    fun redo()
    fun save()
    fun saveCopy(target: java.io.File)
    /**
     * Keeps a copy of the open version (including unsaved changes) at [target], replacing what is there. Instant on the same drive (a hard
     * link to the version Leaf already holds), a normal copy otherwise. Used for the safety copies that let work survive a crash.
     */
    fun keepCopy(target: java.io.File)
}

/**
 * Reads page ranges the way people write them: "all" or blank for every page, "3" for one, "2-5" for a run, "1,4,7-9" for a mix.
 * Returns zero-based pages in document order without repeats, or a plain-words problem.
 */
sealed class RangeResult {
    class Pages(val pages: List<Int>) : RangeResult()
    class Problem(val message: String) : RangeResult()
}

/** The other way round: zero-based [pages] as people write them, "page 3" or "pages 3-5, 8". */
fun pageListText(pages: Collection<Int>): String {
    val s = pages.toSortedSet().toList()
    if (s.isEmpty()) return "no pages"
    if (s.size == 1) return "page ${s[0] + 1}"
    val runs = ArrayList<String>()
    var i = 0
    while (i < s.size) {
        var j = i
        while (j + 1 < s.size && s[j + 1] == s[j] + 1) j++
        runs += if (j == i) "${s[i] + 1}" else "${s[i] + 1}-${s[j] + 1}"
        i = j + 1
    }
    return "pages " + runs.joinToString(", ")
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

/**
 * One file going into a merge, with the zero-based pages to take from it (document order). [ownerPassword] is needed only when the file's
 * owner turned off copying (see [PdfTools.copyLimited]).
 */
class MergeInput(val file: java.io.File, val pages: List<Int>, val ownerPassword: String? = null)

class MergeOptions(
    /** Adds one bookmark per file (named after the file) pointing at its first page, so the result has a clickable outline. */
    val bookmarkPerFile: Boolean = true,
    /** When set, exactly two files are woven together page by page instead of joined (no per-file bookmarks, they would point into the middle). */
    val mix: MixOptions? = null,
    /** Every page gets the size of the first page, keeping its direction. */
    val samePageSize: Boolean = false,
    /** A page at the front listing the files with their page numbers, each a link. Not when mixing. */
    val contentsPage: Boolean = false,
    /** Each file's name and the page number at the bottom of its pages. Not when mixing. */
    val footer: Boolean = false,
    /** Form answers become part of the page, so forms from different files cannot clash. */
    val flattenForms: Boolean = false,
)

/** How two files are woven: [takeEach] pages from the first, then [takeEach] from the second, and so on; leftovers go at the end. */
class MixOptions(
    val takeEach: Int = 1,
    /** The second file's pages are taken last to first (a stack scanned one side at a time comes out with the backs reversed). */
    val reverseSecond: Boolean = false,
)

/** The order of a mix as positions in "first file's pages followed by second file's pages" (0 until a is the first file, a until a+b the second). */
fun mixOrder(a: Int, b: Int, mix: MixOptions): List<Int> {
    val each = mix.takeEach.coerceAtLeast(1)
    val first = (0 until a).toList()
    val second = (a until a + b).toList().let { if (mix.reverseSecond) it.reversed() else it }
    val out = ArrayList<Int>(a + b)
    var i = 0; var j = 0
    while (i < first.size || j < second.size) {
        repeat(each) { if (i < first.size) out += first[i++] }
        repeat(each) { if (j < second.size) out += second[j++] }
    }
    return out
}

/** Paper sizes for a new blank PDF, in points (1/72 inch), portrait. */
enum class BlankPaper(val label: String, val widthPt: Float, val heightPt: Float) {
    A4("A4", 595f, 842f),
    Letter("US Letter", 612f, 792f),
}

/** Operations that make a new file from other files. They never change the files they read. */
interface PdfTools {
    /** Page count of [file], or throws if it is not a readable PDF. */
    fun pageCount(file: java.io.File): Int
    /** Writes a new PDF of [pages] empty pages of [paper] to [target] (which must not exist). Writes a temporary file first, so a failure leaves nothing half-written. */
    fun blankPdf(paper: BlankPaper, pages: Int, target: java.io.File)
    /**
     * Joins [inputs] in order into [target] (which must not be one of the inputs). Writes to a temporary file first and renames it,
     * so a failure never leaves a half-written [target]. Returns the number of pages written. [onProgress] gets (files done, files total).
     */
    fun merge(inputs: List<MergeInput>, options: MergeOptions, target: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int

    /**
     * Writes one new PDF per entry of [pieces] (zero-based pages of [source]) into [folder], named [names] + ".pdf". Never replaces a file
     * that already exists there (a name is made unique) and never changes [source]. Returns the files written. [onProgress] gets (done, total).
     */
    /** What could be shrunk in [file] (its pictures). Blocks; reads the file's structure only, not the pictures. */
    fun survey(file: java.io.File): CompressSurvey
    /**
     * Writes a smaller copy of [source] to [target] (never [source] itself) by redrawing oversized pictures and packing the file's structure.
     * Text, links, notes and forms are left as they are. If the copy would not be at least a little smaller, nothing is written and
     * [CompressResult.written] is false. [onProgress] gets (step, steps).
     */
    fun compress(source: java.io.File, preset: CompressPreset, target: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }, ownerPassword: String? = null): CompressResult

    /**
     * Saves each of the zero-based [pages] of [source] as a picture inside [folder], which must not exist yet (Leaf makes it). Files are
     * named "<name> page 01.png". [onProgress] gets (pages done, pages to do); [cancelled] is checked between pages. When it fails or is
     * stopped the folder is removed again. Never changes [source].
     */
    fun pdfToPictures(source: java.io.File, pages: List<Int>, format: PictureFormat, detail: PictureDetail, folder: java.io.File,
                      onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }, ownerPassword: String? = null): PicturesResult
    /** The printers on this PC, the default one first. Can take a moment, so call it off the screen thread. */
    fun printers(): List<PrinterInfo>
    /**
     * Sends the chosen pages of [source] to the printer. Leaf hands the job to Windows, which owns it from there (it shows in the print
     * queue). [onProgress] gets (pages sent, pages in the job); [cancelled] is checked between pages and cancels the job. Never changes [source].
     */
    fun print(source: java.io.File, options: PrintOptions, onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false })

    /**
     * Writes a copy of [source] to [target] (which must not exist) with every box in [boxes] blacked out for good. Pages with a box become
     * pictures, so the covered text, pictures, notes and form answers are really gone from the file, not just hidden. Pages without a box
     * are untouched. Never changes [source]. [onProgress] gets (pages done, pages to do); [cancelled] is checked between pages.
     */
    fun redact(source: java.io.File, boxes: List<RedactBox>, options: RedactOptions, target: java.io.File,
               onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }): RedactResult

    /** Whether [file] needs a password to open, only has limits, or is not protected. Throws if it is not a readable PDF. */
    fun protection(file: java.io.File): Protection
    /**
     * Writes a protected copy of [source] to [target] (which must not exist) using AES-256. [openPassword] is needed to open it (it may be
     * empty when [permissions] limit something); [ownerPassword] is needed to change the limits and must differ from the open password
     * when [permissions] limit something. Refuses a [source] that is already protected. Never changes [source].
     */
    fun addPassword(source: java.io.File, openPassword: String, ownerPassword: String, permissions: PdfPermissions, target: java.io.File)
    /**
     * Writes an unprotected copy of [source] to [target] (which must not exist), given its [password]. When the file has limits, only its
     * owner password removes them; the password to open is refused with a plain explanation. Never changes [source].
     */
    fun removePassword(source: java.io.File, password: String, target: java.io.File)

    /** Whether [password] opens [file]. */
    fun passwordWorks(file: java.io.File, password: String): Boolean

    /**
     * True when the owner of [file] switched off "Allow copying text" (Protect) and [ownerPassword] is not the owner password, so Leaf must not
     * take the file's words or pictures out. False for an unprotected file, a file with no such limit, or one that needs a password to open at all.
     */
    fun copyLimited(file: java.io.File, ownerPassword: String = ""): Boolean

    /** Makes a certificate for [name] that only Leaf vouches for and saves it as [out] (.pfx), protected by [password]. Throws IllegalArgumentException with a plain sentence for a bad name or password. */
    fun makeCertificate(name: String, password: String, out: java.io.File)

    /** The name a certificate file ([pfx]) belongs to. Throws IllegalArgumentException with a plain sentence when the file or password is wrong. */
    fun certificateOwner(pfx: java.io.File, password: String): String

    /**
     * Writes a signed copy of [input] as [output] (a different file). The original bytes stay as they were and the signature follows them.
     * [rect] (fractions of the page as shown) puts a visible box on [page] (zero-based); null signs invisibly. No time stamp: Leaf works offline.
     * [field] names an empty signature box already in the file to sign into instead ([page] and [rect] are then ignored).
     * Throws IllegalArgumentException with a plain sentence when the certificate, password or box is wrong. Slow for big files: call off the UI thread.
     */
    fun signFile(input: java.io.File, output: java.io.File, pfx: java.io.File, password: String, page: Int, rect: PageRect?, reason: String, location: String, field: String? = null)

    /** The signatures in [file], oldest first, empty when there are none. Call off the UI thread. */
    fun checkSignatures(file: java.io.File): List<SignatureCheck>

    /** Whether [file] has a certificate signature, without checking it (lighter than [checkSignatures]); false when the file cannot be read. Call off the UI thread. */
    fun hasSignatures(file: java.io.File): Boolean

    /** The words Tesseract reads in one picture ([picture] is the bytes of a picture file), in reading order, or "" when it finds none. Slow: call off the UI thread. */
    fun readPictureText(picture: ByteArray, languages: List<String>): String

    /**
     * Saves the words of [pages] (zero-based) of [source] to the new file [target] (which must not exist) as [format]: headings, paragraphs, lists,
     * bold and italic are rebuilt from the page layout, so tables and columns come out as plain lines. Never changes [source]; nothing is left behind
     * when it fails or is stopped. Pages without text are listed in the result; when none of the chosen pages has text it is refused in plain words.
     * [onProgress] gets (pages done, total).
     */
    fun pdfToText(source: java.io.File, pages: List<Int>, format: TextFormat, options: TextExportOptions, target: java.io.File,
                  onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }, ownerPassword: String? = null): TextExportResult

    /** Sets the words of a text, Markdown or web page file ([WordsFile.EXTENSIONS]) on new pages. Pictures and page design are left out. */
    fun wordsToPdf(source: java.io.File, paper: BlankPaper, target: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }): WordsPdfResult

    /**
     * Makes one page per picture in [pictures] (in that order) in [target], which must not exist. Returns the page count. A picture that
     * cannot be read stops the run with its name in the message, and nothing is written. [onProgress] gets (pictures done, total).
     */
    fun picturesToPdf(pictures: List<java.io.File>, fit: PageFit, target: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }): Int

    /** The languages that can be read. Reads Leaf's language folder; Leaf's own languages are copied there on first use. */
    fun ocrLanguages(): List<OcrLanguage>
    /** How many pages of [file] already have text. Blocks; reads the file's text, not the pictures. */
    fun ocrSurvey(file: java.io.File): OcrSurvey
    /**
     * Writes a searchable copy of [source] to [target]: each scanned page is read and its words are added as invisible text exactly where they
     * are on the page, so the page looks the same but can be searched and copied from. Runs on several processor cores. With
     * [skipPagesWithText] pages that already have text are left alone. [onProgress] gets (pages done, pages to do); [cancelled] is checked
     * between pages and stops the work (nothing is written). Never changes [source].
     */
    fun ocr(source: java.io.File, languages: List<String>, quality: OcrQuality, skipPagesWithText: Boolean, target: java.io.File,
            onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }, ownerPassword: String? = null): OcrResult

    fun split(source: java.io.File, pieces: List<List<Int>>, names: List<String>, folder: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }, ownerPassword: String? = null): List<java.io.File>

    /** Every bookmark of [source], in the order of the file, with how deep it sits and the page it goes to. Empty when the file has none. Blocks; call off the UI thread. */
    fun bookmarks(source: java.io.File): List<BookmarkEntry>

    /** The words of every page of [source], one string per page (empty for a page with none), for splitting where words are found. Blocks; call off the UI thread. */
    fun pageTexts(source: java.io.File): List<String>

    /**
     * Writes a clean copy of the damaged PDF [source] to [target]: the index is rebuilt, pages that cannot be read are left out, and the result is checked to open.
     * The original is not changed. Throws a plain-words [IllegalArgumentException] if nothing can be saved. Slow for long files: call off the UI thread.
     */
    fun repair(source: java.io.File, target: java.io.File): RepairResult

    /** Writes a copy of [source] in "fast web view" form (the first page can show before the rest has arrived) to [target] with qpdf. The original is not changed. Plain-words [IllegalArgumentException] on failure. */
    fun makeFastWebCopy(source: java.io.File, target: java.io.File)

    /** Writes a PDF/A archive copy ([part] 1, 2 or 3) of [source] to [target] with Ghostscript. Fonts are embedded and colours become RGB; notes that PDF/A does not allow are left out and counted. The copies of the sample files pass veraPDF (PdfAValidationTest); a copy is not validated as it is made. */
    fun makePdfA(source: java.io.File, target: java.io.File, part: Int, cancelled: () -> Boolean = { false }): PdfAResult

    /** The families of files [convertDocument] can read and whether each one's program is available now. */
    fun documentKinds(): List<DocumentKind>

    /** Turns an Office, web, text, XPS, DjVu or e-book file into a PDF at [target] and returns the name of the program that did it. Plain-words [IllegalArgumentException] on failure. Slow: call off the UI thread. */
    fun convertDocument(source: java.io.File, target: java.io.File, cancelled: () -> Boolean = { false }): String

    /** The languages spelling can be checked in. Empty if the checker is missing. */
    fun spellLanguages(): List<SpellLanguage>

    /** The words in [text] that are not in the [language] dictionary (a [SpellLanguage.code]), each once. Nothing leaves the computer. */
    fun misspelledWords(text: String, language: String): List<String>

    /**
     * Compares [a] with [b] page by page (page 1 with page 1 and so on): the words that differ and how different the pages look. Neither file is changed.
     * Slow for long files: call off the UI thread. [cancelled] is checked between pages and stops the work with a cancellation exception.
     */
    fun comparePdfs(a: java.io.File, b: java.io.File, onProgress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }): ComparisonResult

    /**
     * Works out where to cut [source] so that each new file is no bigger than [maxBytes], by building the candidate files and measuring them (the size of a
     * file is not the sum of its pages: fonts and pictures shared by pages are saved again in every file). A page that is bigger than [maxBytes] on its own
     * gets a file of its own and is listed in [SizeSplitPlan.tooBig]. [cancelled] is checked often and stops the work with a cancellation exception. Blocks.
     */
    fun planSplitBySize(source: java.io.File, maxBytes: Long, cancelled: () -> Boolean = { false }): SizeSplitPlan
}

// ---- Compress ----

/** How hard to squeeze the pictures in a PDF: pictures drawn sharper than [dpi] dots per inch are redrawn at [dpi] and saved as JPEG at [quality] (0 to 1). */
enum class CompressPreset(val label: String, val help: String, val dpi: Int, val quality: Float) {
    Light("Light", "Keeps pictures sharp. Makes a smaller file, but not by much.", 220, 0.82f),
    Balanced("Balanced", "A good size for email. Pictures stay clear on screen and on paper.", 150, 0.65f),
    Strong("Strong", "The smallest file. Pictures look softer, fine for reading on screen.", 100, 0.5f),
}

/** What is in a PDF that compressing could shrink: its [images] (counted once each) take [imageBytes] of the file's [fileBytes]. */
class CompressSurvey(val pages: Int, val images: Int, val imageBytes: Long, val fileBytes: Long)

/** What a compression did. When [written] is false nothing was saved because the copy would not have been smaller. */
class CompressResult(val beforeBytes: Long, val afterBytes: Long, val imagesChanged: Int, val imagesTotal: Int, val written: Boolean) {
    val savedPercent: Int get() = if (beforeBytes <= 0 || !written) 0 else (100 - (100.0 * afterBytes / beforeBytes)).toInt().coerceIn(0, 100)
}

/** A file size in plain words: "812 KB", "4.3 MB", "1.2 GB". */
fun sizeLabel(bytes: Long): String = when {
    bytes < 1024 * 1024 -> "${maxOf(1, (bytes + 512) / 1024)} KB"
    bytes < 1024L * 1024 * 1024 -> "${"%.1f".format(bytes / 1048576.0)} MB"
    else -> "${"%.1f".format(bytes / 1073741824.0)} GB"
}

// ---- Print ----

/** How a page is sized onto the paper. */
enum class PrintFit(val label: String, val help: String) {
    Shrink("Shrink big pages to fit", "Pages that are bigger than the paper are made smaller so nothing is cut off. Smaller pages keep their size. Recommended."),
    Fit("Fit to the paper", "Every page is made as big as the paper allows, bigger or smaller."),
    Actual("Actual size", "Pages print at their real size. A page bigger than the paper is cut off at the edge."),
}

/** Printing on one or both sides of the paper. */
enum class PrintSides(val label: String) {
    One("One side"), LongEdge("Both sides, turn on the long edge"), ShortEdge("Both sides, turn on the short edge"),
}

/** A printer Windows knows about. [canTwoSided] and [canBlackAndWhite] say whether Leaf may ask it for those. */
class PrinterInfo(val name: String, val isDefault: Boolean, val canTwoSided: Boolean, val canBlackAndWhite: Boolean)

/** What to print: zero-based [pages] in the order given, [copies] of the lot, on [printer] (its exact name). */
class PrintOptions(
    val printer: String, val pages: List<Int>, val copies: Int = 1, val fit: PrintFit = PrintFit.Shrink,
    val sides: PrintSides = PrintSides.One, val blackAndWhite: Boolean = false, val jobName: String = "Leaf",
)

// ---- Redact (black out private details for good) ----

/** One area to black out: zero-based [page] and the box in page fractions (0..1, origin top-left, as the page is shown). */
class RedactBox(val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * How a redaction is done. Every page with a box is redrawn as a picture at [dpi] with the boxes painted black, so nothing underneath
 * (text, pictures, notes, form answers) can be recovered. With [keepSearchableText] those pages are read again (OCR in [languages]) so they
 * can still be searched; the black areas are not read. With [clearDetails] the file's title, author and other details are removed.
 */
class RedactOptions(val dpi: Int = 200, val keepSearchableText: Boolean = true, val languages: List<String> = listOf("eng"), val clearDetails: Boolean = true)

/** What a redaction did: [pages] redrawn, [boxes] blacked out and [wordsKept] words read back so the redrawn pages stay searchable. */
class RedactResult(val pages: Int, val boxes: Int, val wordsKept: Int)

// ---- Protect (passwords and limits) ----

/** What protects a PDF: nothing, a password needed to open it, or only limits (it opens freely but may forbid printing, copying and so on). */
enum class Protection { None, NeedsPassword, Restricted }

/** What people may do with a protected PDF. A PDF app that follows the rules honours these; they are weaker than a password to open. */
class PdfPermissions(val print: Boolean = true, val copyText: Boolean = true, val edit: Boolean = true, val fillForms: Boolean = true) {
    val limited: Boolean get() = !(print && copyText && edit && fillForms)
}

/** Passwords shorter than this get a plain "this is easy to guess" hint (it is advice, never a block). */
const val SHORT_PASSWORD = 8

// ---- Convert (pictures) ----

/** The picture type pages are saved as. */
enum class PictureFormat(val label: String, val extension: String, val help: String) {
    Png("PNG", "png", "Sharp and exact. Best for text and drawings. Bigger files."),
    Jpeg("JPG", "jpg", "Smaller files. Best for photos. Tiny blurs around text."),
}

/** How sharp the pictures are: pages are drawn at [dpi] dots per inch (a letter page is about 8.5 inches wide). */
/** The files a PDF's words can be saved as. */
enum class TextFormat(val label: String, val help: String, val extension: String) {
    Text("Plain text (.txt)", "Just the words, in reading order. Opens in Notepad or any editor. Headings and lists become plain lines.", "txt"),
    Markdown("Markdown (.md)", "Words with simple marks for headings, bold, italic and lists. Good for note apps and web publishing.", "md"),
    Web("Web page (.html)", "A page that opens in a browser, with headings, lists and web links. Pictures are not included.", "html"),
}

/** Choices for saving a PDF's words. [pageMarkers] says where each page starts; [dropRunningText] leaves out page numbers and headers or footers that repeat on every page; [keepLineBreaks] (plain text only) keeps every line as it is in the PDF instead of joining lines into paragraphs. */
class TextExportOptions(val pageMarkers: Boolean = true, val dropRunningText: Boolean = true, val keepLineBreaks: Boolean = false)

/** What was written: how many [pages] were read, [words] saved, and which of the chosen pages (zero-based) had no text of their own (pictures of text, such as scans). */
class TextExportResult(val pages: Int, val words: Int, val pagesWithoutText: List<Int>)

enum class PictureDetail(val label: String, val help: String, val dpi: Int) {
    Small("Small", "About 800 pixels across. Good for email and the web.", 96),
    Normal("Normal", "About 1,250 pixels across. Good for most uses.", 150),
    Sharp("Sharp", "About 2,500 pixels across. Good for printing. Biggest files.", 300),
}

/** What a PDF-to-pictures run made: the new [folder], how many [files] it holds and their total [bytes]. */
class PicturesResult(val folder: java.io.File, val files: Int, val bytes: Long)

/** How pictures are placed on the pages of a PDF made from them. */
enum class PageFit(val label: String, val help: String) {
    PictureSize("Same size as the picture", "Each page is exactly as big as its picture. Nothing is cropped or shrunk."),
    A4("A4 pages", "Each picture is shrunk to fit a standard A4 page, centred with a small margin."),
    Letter("Letter pages", "Each picture is shrunk to fit a US Letter page, centred with a small margin."),
}

/** Picture file types Leaf can turn into pages. */
val PICTURE_EXTENSIONS = listOf("png", "jpg", "jpeg", "bmp", "gif", "tif", "tiff")

// ---- OCR (scan to text) ----

/** A language Leaf can read. [bundled] ones ship with Leaf; others were added by the user to the language folder. */
class OcrLanguage(val code: String, val name: String, val bundled: Boolean)

/** How carefully a scan is read: pages are drawn at [dpi] dots per inch for Tesseract. More dots read small print better but take longer. */
enum class OcrQuality(val label: String, val help: String, val dpi: Int, val secondsPerPage: Int) {
    Fast("Fast", "Good for clean, large print. Quickest.", 150, 1),
    Standard("Standard", "A good balance for most scans.", 200, 2),
    Careful("Careful", "Best for small print and poor scans. Slowest.", 300, 3),
}

/** What is in a PDF that scanning to text cares about: how many of its [pages] already have [pagesWithText]. */
class OcrSurvey(val pages: Int, val pagesWithText: Int)

/** What a scan to text did. When [written] is false nothing was saved (no page needed it, or no words were found). */
class OcrResult(val pagesRead: Int, val pagesSkipped: Int, val words: Int, val written: Boolean)

// ---- Split ----

enum class SplitMode { EveryFewPages, PageRanges, EverySinglePage, OddAndEven, AfterPages, ByBookmark, BySize, ByText }

/** One bookmark: [level] 1 is the top of the list, 2 sits inside a level 1 bookmark and so on; [page] is zero-based, or null when it goes nowhere. */
class BookmarkEntry(val level: Int, val title: String, val page: Int?)

/** Where to cut for a size limit: the pages of each new file, their measured [sizes] in bytes, and which of the files ([tooBig], zero-based) are one page that is over the limit on its own. */
class SizeSplitPlan(val pieces: List<List<Int>>, val sizes: List<Long>, val tooBig: List<Int>)

/** What a split will make: [pieces] are zero-based page lists, one per new file, or a plain-words [problem]. */
class SplitPlan(
    val pieces: List<List<Int>>, val problem: String?,
    /** A name for each file taken from the file itself (a bookmark's title), or null for a piece without one. */
    val titles: List<String?>? = null,
    /** A short note shown beside each file in the preview (its size), or null. */
    val notes: List<String>? = null,
    /** True while the plan is still being worked out: [problem] is then a "please wait" and not an error. */
    val pending: Boolean = false,
)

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
        SplitMode.ByBookmark, SplitMode.BySize, SplitMode.ByText -> return bad("This way of splitting needs the file's bookmarks or sizes, which are read from the file.")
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

/** How many bookmarks sit at each depth: index 0 is level 1. */
fun bookmarkLevels(entries: List<BookmarkEntry>): List<Int> {
    val deepest = entries.maxOfOrNull { it.level } ?: return emptyList()
    return (1..deepest).map { l -> entries.count { it.level == l && it.page != null } }
}

/**
 * Splits a document of [pageCount] pages where a bookmark starts: a new file begins on the page of each bookmark at [level] (1 is the top of the list;
 * 0 means bookmarks of every depth) whose title matches [pattern]. [pattern] is empty for every bookmark; otherwise a file starts only where the title
 * contains it, ignoring capital letters, and it may be a pattern such as "^Chapter \\d+". Pages before the first match make a file of their own, so no page
 * is lost. Several bookmarks on one page make one file named after the first.
 */
fun planSplitByBookmarks(entries: List<BookmarkEntry>, level: Int, pattern: String, pageCount: Int): SplitPlan {
    fun bad(m: String) = SplitPlan(emptyList(), m)
    if (entries.none { it.page != null }) return bad("This file has no bookmarks, so there is nothing to split at. Try another way of splitting.")
    val regex = if (pattern.isBlank()) null else try { Regex(pattern.trim(), RegexOption.IGNORE_CASE) } catch (e: Exception) {
        return bad("\"${pattern.trim()}\" is not a valid pattern. Type plain words such as Chapter, or fix the pattern.")
    }
    val chosen = entries.filter { it.page != null && it.page in 0 until pageCount && (level == 0 || it.level == level) && (regex == null || regex.containsMatchIn(it.title)) }
    if (chosen.isEmpty()) {
        val where = if (level == 0) "" else " at level $level"
        return bad(if (regex == null) "This file has no bookmarks$where. Choose another level." else "No bookmark$where has a title with \"${pattern.trim()}\" in it.")
    }
    val starts = LinkedHashMap<Int, String>()
    for (e in chosen.sortedBy { it.page }) starts.putIfAbsent(e.page!!, e.title.trim())
    val pieces = ArrayList<List<Int>>(); val titles = ArrayList<String?>()
    val firsts = starts.keys.toList()
    if (firsts.first() > 0) { pieces += (0 until firsts.first()).toList(); titles += null }
    firsts.forEachIndexed { i, from -> pieces += (from until (firsts.getOrNull(i + 1) ?: pageCount)).toList(); titles += starts[from] }
    if (pieces.size > MAX_SPLIT_FILES) return bad("That would make ${pieces.size} files. Leaf makes up to $MAX_SPLIT_FILES at once; choose a higher level or a narrower title.")
    if (pieces.size < 2) return bad("That would make only one file: the only bookmark that fits is on page 1. Choose another level or title.")
    return SplitPlan(pieces, null, titles)
}

/**
 * Splits where words are found: a new file starts on each page whose words contain [pattern] (capital letters do not matter; a pattern such as
 * "^Invoice \\d+" works too). [pageTexts] is the words of each page, in order. Pages before the first match make a file of their own, so no page is lost.
 * A page with no words (a scan) never matches; [pagesWithoutWords] says how many there were so the screen can tell the person.
 */
fun planSplitByText(pageTexts: List<String>, pattern: String): SplitPlan {
    fun bad(m: String) = SplitPlan(emptyList(), m)
    if (pattern.isBlank()) return bad("Type the words a page starts with, for example Invoice. A new file begins on each page that has them.")
    val regex = try { Regex(pattern.trim(), setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)) } catch (e: Exception) {
        return bad("\"${pattern.trim()}\" is not a valid pattern. Type plain words such as Invoice, or fix the pattern.")
    }
    if (pageTexts.all { it.isBlank() }) return bad("This file has no words Leaf can search (it may be a scan). Run OCR on it first to make the words searchable.")
    val starts = pageTexts.indices.filter { regex.containsMatchIn(pageTexts[it]) }
    if (starts.isEmpty()) return bad("No page has \"${pattern.trim()}\" on it. Check the spelling, or try fewer words.")
    val pieces = ArrayList<List<Int>>()
    if (starts.first() > 0) pieces += (0 until starts.first()).toList()
    starts.forEachIndexed { i, from -> pieces += (from until (starts.getOrNull(i + 1) ?: pageTexts.size)).toList() }
    if (pieces.size > MAX_SPLIT_FILES) return bad("That would make ${pieces.size} files. Leaf makes up to $MAX_SPLIT_FILES at once; use words that fewer pages have.")
    if (pieces.size < 2) return bad("That would make only one file: only page 1 has those words. Try other words.")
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
fun splitNames(original: String, pieces: List<List<Int>>, useName: Boolean, useNumber: Boolean, usePages: Boolean, titles: List<String?>? = null, useTitle: Boolean = false): List<String> {
    val width = pieces.size.toString().length
    val clean = { s: String -> s.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimEnd('.') }
    val names = pieces.mapIndexed { i, p ->
        val bits = ArrayList<String>()
        if (useName) bits += original
        if (useNumber || (!usePages && !useName)) bits += (i + 1).toString().padStart(width, '0')
        if (usePages) bits += pagesLabel(p).replace("pages ", "p").replace("page ", "p").replace(", ", "_")
        if (useTitle) titles?.getOrNull(i)?.let { t -> clean(t.replace(Regex("\\s+"), " ")).take(60).trim().takeIf { it.isNotEmpty() }?.let { bits += it } }
        clean(bits.joinToString("-")).ifEmpty { "part" }
    }
    // Two files must never get the same name (a later one would replace an earlier one).
    val seen = HashMap<String, Int>()
    return names.map { n -> val k = n.lowercase(); val c = (seen[k] ?: 0) + 1; seen[k] = c; if (c == 1) n else "$n-$c" }
}

/** What can stand in a pattern for file names, and what it becomes. */
val NAME_PARTS = listOf("{name}" to "the file's name", "{number}" to "01, 02, 03…", "{pages}" to "for example p1-3", "{title}" to "the bookmark's title", "{date}" to "today, as 2026-12-24")

/** What is wrong with a [pattern] for file names, in plain words, or null when it can be used. */
fun namePatternProblem(pattern: String): String? {
    val unknown = Regex("\\{[^}]*\\}?").findAll(pattern).map { it.value }.firstOrNull { p -> NAME_PARTS.none { it.first == p } }
    return when {
        pattern.isBlank() -> "Type a pattern, for example {name} part {number}."
        unknown != null -> "Leaf does not know $unknown. Use {name}, {number}, {pages}, {title} or {date}."
        pattern.any { it in "\\/:*?\"<>|" } -> "A file name cannot have any of these: \\ / : * ? \" < > |"
        else -> null
    }
}

/** Names for the new files made from [pattern] ([NAME_PARTS]), without ".pdf"; never two the same. */
fun splitNamesFrom(pattern: String, original: String, pieces: List<List<Int>>, titles: List<String?>? = null, date: String = java.time.LocalDate.now().toString()): List<String> {
    val width = pieces.size.toString().length
    val taken = HashSet<String>()
    return pieces.mapIndexed { i, p ->
        val number = (i + 1).toString().padStart(width, '0')
        val parts = mapOf("{name}" to original, "{number}" to number, "{pages}" to pagesLabel(p).replace("pages ", "p").replace("page ", "p").replace(", ", "_"), "{title}" to (titles?.getOrNull(i)?.replace(Regex("\\s+"), " ")?.trim()?.take(60) ?: ""), "{date}" to date)
        val base = Regex("\\{[a-z]+\\}").replace(pattern) { m -> parts[m.value] ?: m.value }.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120).trimEnd('.', ' ').ifEmpty { "part $number" }
        var n = base; var k = 2
        while (!taken.add(n.lowercase())) n = "$base-${k++}"
        n
    }
}

// ---- Organise pages ----

/**
 * One page of the new page list. [source] is a zero-based page of the current document, or null for a new blank page
 * (sized like page [like]). [turn] is extra clockwise degrees (a multiple of 90) added to the page's own turn.
 */
class PageSpec(val source: Int?, val turn: Int = 0, val like: Int = 0)

/** F042: page [page] reads upright after turning [degrees] clockwise (90, 180, 270). [sure] is 0..1 for text pages (share of letters) and Tesseract's confidence for scans ([fromScan]). */
class PageTurn(val page: Int, val degrees: Int, val sure: Float, val fromScan: Boolean)

/** The new page list and which pages (zero-based, in the new list) should be selected afterwards. */
class ArrangePlan(val specs: List<PageSpec>, val selectAfter: Set<Int>)

/** Where pages taken from another PDF go (F047). */
sealed class InsertPlace {
    /** Just after zero-based page [index] - 1, so 0 is the very start and the page count is the end. */
    data class At(val index: Int) : InsertPlace()
    /** After every [every] pages of this file: after page N, 2N, 3N... including the last page when the count divides evenly. */
    data class Every(val every: Int) : InsertPlace()
}

/**
 * The zero-based places (in the file as it is before anything is added) where a copy of the added pages goes, smallest first. A file of
 * [pageCount] pages with [InsertPlace.Every] of 3 gets places 3, 6, 9... Null with a plain reason when the place does not fit.
 */
fun insertPlaces(pageCount: Int, place: InsertPlace): Result<List<Int>> = when (place) {
    is InsertPlace.At -> if (place.index in 0..pageCount) Result.success(listOf(place.index)) else Result.failure(IllegalArgumentException("This file has $pageCount pages, so there is no page ${place.index} to add after."))
    is InsertPlace.Every -> when {
        place.every < 1 -> Result.failure(IllegalArgumentException("Type how many pages go between each copy, 1 or more."))
        place.every > pageCount -> Result.failure(IllegalArgumentException("This file has only $pageCount pages, so \"every ${place.every} pages\" would add nothing."))
        pageCount / place.every > 500 -> Result.failure(IllegalArgumentException("That would add the pages ${pageCount / place.every} times. Leaf adds them at most 500 times."))
        else -> Result.success((1..pageCount / place.every).map { it * place.every })
    }
}

object Arrange {
    private fun keep(n: Int) = (0 until n).map { PageSpec(it) }

    fun rotate(n: Int, sel: Set<Int>, degrees: Int): ArrangePlan =
        ArrangePlan((0 until n).map { PageSpec(it, if (it in sel) degrees else 0) }, sel)

    /** F042: turns each listed page by its own amount (page to clockwise degrees), as one step; the turned pages are chosen afterwards. */
    fun turnEach(n: Int, turns: Map<Int, Int>): ArrangePlan =
        ArrangePlan((0 until n).map { PageSpec(it, turns[it] ?: 0) }, turns.keys.filter { it in 0 until n }.toSet())

    /** Null when that would remove every page (a PDF needs at least one). */
    fun delete(n: Int, sel: Set<Int>): ArrangePlan? {
        val left = (0 until n).filter { it !in sel }
        if (left.isEmpty()) return null
        return ArrangePlan(left.map { PageSpec(it) }, emptySet())
    }

    /** Each selected page gets a copy right after it; the copies are selected afterwards. */
    fun duplicate(n: Int, sel: Set<Int>): ArrangePlan {
        val specs = ArrayList<PageSpec>(); val after = sortedSetOf<Int>()
        for (i in 0 until n) { specs += PageSpec(i); if (i in sel) { after += specs.size; specs += PageSpec(i) } }
        return ArrangePlan(specs, after)
    }

    /** Moves the selected pages, keeping their order, so they sit just before page [before] of the original list ([n] = at the end). */
    fun move(n: Int, sel: Set<Int>, before: Int): ArrangePlan {
        val moving = sel.sorted()
        val rest = (0 until n).filter { it !in sel }
        val at = rest.count { it < before }
        val order = rest.take(at) + moving + rest.drop(at)
        return ArrangePlan(order.map { PageSpec(it) }, (at until at + moving.size).toSet())
    }

    /** One step earlier (-1) or later (+1) for the selection as a block; pages already at the edge stay. */
    fun nudge(n: Int, sel: Set<Int>, step: Int): ArrangePlan {
        val order = (0 until n).toMutableList()
        val idx = if (step < 0) order.indices else order.indices.reversed()
        for (i in idx) {
            if (order[i] !in sel) continue
            val j = i + step
            if (j in order.indices && order[j] !in sel) { val t = order[i]; order[i] = order[j]; order[j] = t }
        }
        return ArrangePlan(order.map { PageSpec(it) }, order.withIndex().filter { it.value in sel }.map { it.index }.toSet())
    }

    fun reverse(n: Int): ArrangePlan = ArrangePlan((n - 1 downTo 0).map { PageSpec(it) }, emptySet())

    /** A blank page after page [after] (-1 puts it first), the same size as the page before it (or the first page). */
    fun blankAfter(n: Int, after: Int): ArrangePlan {
        val specs = keep(n).toMutableList()
        specs.add(after + 1, PageSpec(null, 0, like = after.coerceAtLeast(0).coerceAtMost(n - 1)))
        return ArrangePlan(specs, setOf(after + 1))
    }
}

/** Sizes of things Leaf writes into pages, shared by the writer and the screen so a pending note and the saved one match. */
object NoteLayout {
    /** Side of the comment icon, in points. */
    const val COMMENT_ICON_PT = 20f
}
