package leaf.pdf.jvm

import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import leaf.pdf.ShapeKind
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.color.PDColor
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import org.apache.pdfbox.pdmodel.interactive.annotation.*
import java.util.Calendar
import java.util.UUID

/**
 * The reverse of [normaliseLink]: a point as fractions (0..1) of the displayed page, origin top-left, back to PDF user space.
 * Every note is written through this, so it is tested on all four quarter turns with a crop box that does not start at the origin.
 */
internal fun displayedToUser(
    fx: Float, fy: Float, cropX: Float, cropY: Float, cropW: Float, cropH: Float, rotation: Int,
): Pair<Float, Float> {
    // Undo the turn: forward is 90 -> (1 - y, x), 180 -> (1 - x, 1 - y), 270 -> (y, 1 - x).
    val (x, y) = when (rotation) {
        90 -> fy to (1 - fx)
        180 -> (1 - fx) to (1 - fy)
        270 -> (1 - fy) to fx
        else -> fx to fy
    }
    return (cropX + x * cropW) to (cropY + cropH - y * cropH)
}

/** Where a page's displayed fractions land in user space. */
internal class PageFrame(page: PDPage) {
    private val box = page.cropBox
    private val rotation = ((page.rotation % 360) + 360) % 360
    fun point(p: PagePoint) = displayedToUser(p.x, p.y, box.lowerLeftX, box.lowerLeftY, box.width, box.height, rotation)
    fun point(x: Float, y: Float) = displayedToUser(x, y, box.lowerLeftX, box.lowerLeftY, box.width, box.height, rotation)
    fun fractions(left: Float, bottom: Float, right: Float, top: Float): PageRect =
        normaliseLink(left, bottom, right, top, box.lowerLeftX, box.lowerLeftY, box.width, box.height, rotation, null, null).let { PageRect(it.left, it.top, it.right, it.bottom) }
}

private fun rgb(colour: Int) = PDColor(floatArrayOf(((colour shr 16) and 255) / 255f, ((colour shr 8) and 255) / 255f, (colour and 255) / 255f), PDDeviceRGB.INSTANCE)

/** A light version of [colour] (a quarter of it, the rest white) for the inside of a filled shape. */
internal fun lightTint(colour: Int): Int {
    fun mix(c: Int) = (c * 0.25f + 255 * 0.75f).toInt().coerceIn(0, 255)
    return (mix((colour shr 16) and 255) shl 16) or (mix((colour shr 8) and 255) shl 8) or mix(colour and 255)
}

private fun border(width: Float) = PDBorderStyleDictionary().also { it.width = width }

private fun boundsOf(points: List<Pair<Float, Float>>, grow: Float): PDRectangle {
    val l = points.minOf { it.first } - grow; val r = points.maxOf { it.first } + grow
    val b = points.minOf { it.second } - grow; val t = points.maxOf { it.second } + grow
    return PDRectangle(l, b, r - l, t - b)
}

internal object NoteWriter {
    /** Adds [n] to its page with an appearance stream (so every reader draws it) and a unique name. The author is left empty on purpose. */
    fun add(d: PDDocument, n: Note) {
        require(n.page in 0 until d.numberOfPages) { "Page ${n.page + 1} does not exist." }
        val page = d.getPage(n.page)
        val f = PageFrame(page)
        val a: PDAnnotation = when (n) {
            is Note.Markup -> markup(f, n)
            is Note.Comment -> comment(f, n)
            is Note.Ink -> ink(f, n)
            is Note.Shape -> shape(f, n)
            is Note.TextBox -> NoteText.freeText(d, f, n)
        }
        a.annotationName = "leaf-" + UUID.randomUUID()
        a.isPrinted = true
        val now = Calendar.getInstance()
        a.setModifiedDate(now)
        (a as? PDAnnotationMarkup)?.creationDate = now
        val list = ArrayList(page.annotations)
        list.add(a)
        page.annotations = list
        if (n !is Note.TextBox) a.constructAppearances(d) // free text builds its own
    }

    private fun markup(f: PageFrame, n: Note.Markup): PDAnnotation {
        require(n.lines.isNotEmpty()) { "Nothing is selected." }
        val a = when (n.kind) {
            MarkupKind.Highlight -> PDAnnotationHighlight()
            MarkupKind.Underline -> PDAnnotationUnderline()
            MarkupKind.Strike -> PDAnnotationStrikeout()
        }
        val quads = ArrayList<Float>()
        val all = ArrayList<Pair<Float, Float>>()
        for (r in n.lines) {
            // Acrobat's order: top-left, top-right, bottom-left, bottom-right of the line as displayed.
            val corners = listOf(f.point(r.left, r.top), f.point(r.right, r.top), f.point(r.left, r.bottom), f.point(r.right, r.bottom))
            corners.forEach { quads += it.first; quads += it.second }
            all += corners
        }
        a.quadPoints = quads.toFloatArray()
        a.rectangle = boundsOf(all, 0f)
        a.color = rgb(n.colour)
        return a
    }

    private fun comment(f: PageFrame, n: Note.Comment): PDAnnotation {
        val a = PDAnnotationText()
        a.name = PDAnnotationText.NAME_COMMENT
        a.contents = n.text
        a.open = false
        val (x, y) = f.point(n.at)
        a.rectangle = PDRectangle(x, y - COMMENT_ICON, COMMENT_ICON, COMMENT_ICON)
        a.color = rgb(n.colour)
        return a
    }

    private fun ink(f: PageFrame, n: Note.Ink): PDAnnotation {
        val strokes = n.strokes.filter { it.isNotEmpty() }
        require(strokes.isNotEmpty()) { "Nothing was drawn." }
        val a = PDAnnotationInk()
        val user = strokes.map { s -> s.map { f.point(it) } }
        a.inkList = user.map { s -> s.flatMap { listOf(it.first, it.second) }.toFloatArray() }.toTypedArray()
        a.rectangle = boundsOf(user.flatten(), n.widthPt)
        a.color = rgb(n.colour)
        a.borderStyle = border(n.widthPt)
        return a
    }

    private fun shape(f: PageFrame, n: Note.Shape): PDAnnotation {
        val p = f.point(n.from); val q = f.point(n.to)
        return when (n.kind) {
            ShapeKind.Line, ShapeKind.Arrow -> PDAnnotationLine().also { a ->
                a.line = floatArrayOf(p.first, p.second, q.first, q.second)
                if (n.kind == ShapeKind.Arrow) a.endPointEndingStyle = PDAnnotationLine.LE_OPEN_ARROW
                a.rectangle = boundsOf(listOf(p, q), n.widthPt * 4)
                a.color = rgb(n.colour); a.borderStyle = border(n.widthPt)
            }
            ShapeKind.Rectangle, ShapeKind.Ellipse -> (if (n.kind == ShapeKind.Rectangle) PDAnnotationSquare() else PDAnnotationCircle()).also { a ->
                a.rectangle = boundsOf(listOf(p, q), n.widthPt / 2)
                a.color = rgb(n.colour); a.borderStyle = border(n.widthPt)
                if (n.filled) a.interiorColor = rgb(lightTint(n.colour))
            }
        }
    }

    /** The page annotation named by [id] (see [NoteReader.id]), or null if it is not there any more. */
    fun find(d: PDDocument, id: String): Pair<PDPage, PDAnnotation>? {
        if (id.startsWith("nm:")) {
            val name = id.removePrefix("nm:")
            for (p in d.pages) p.annotations.firstOrNull { it.annotationName == name }?.let { return p to it }
            return null
        }
        val parts = id.split(':')
        if (parts.size != 3 || parts[0] != "ix") return null
        val page = parts[1].toIntOrNull()?.takeIf { it in 0 until d.numberOfPages } ?: return null
        val p = d.getPage(page)
        return p.annotations.getOrNull(parts[2].toIntOrNull() ?: return null)?.let { p to it }
    }

    fun delete(d: PDDocument, id: String) {
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        page.annotations = ArrayList(page.annotations).also { l -> l.removeAll { it.cosObject === a.cosObject } }
    }

    fun setText(d: PDDocument, id: String, text: String) {
        val (_, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        a.contents = text
        a.setModifiedDate(Calendar.getInstance())
        if (a is PDAnnotationFreeText) NoteText.rebuild(d, a, text)
    }

    /** Side of the comment icon in points. */
    const val COMMENT_ICON = leaf.pdf.NoteLayout.COMMENT_ICON_PT
}

/** Notes found on a page, in the shape the interface wants. */
internal object NoteReader {
    /** Link boxes, form fields and pop-ups are not notes. */
    private fun isNote(a: PDAnnotation) = !(a is PDAnnotationLink || a is PDAnnotationWidget || a is PDAnnotationPopup) && a.subtype != null

    fun id(page: Int, index: Int, a: PDAnnotation): String =
        a.annotationName?.takeIf { it.isNotBlank() }?.let { "nm:$it" } ?: "ix:$page:$index"

    fun kind(a: PDAnnotation): NoteKind = when (a) {
        is PDAnnotationHighlight -> NoteKind.Highlight
        is PDAnnotationUnderline -> NoteKind.Underline
        is PDAnnotationStrikeout -> NoteKind.Strike
        is PDAnnotationText -> NoteKind.Comment
        is PDAnnotationInk -> NoteKind.Drawing
        is PDAnnotationLine -> if (a.endPointEndingStyle != PDAnnotationLine.LE_NONE || a.startPointEndingStyle != PDAnnotationLine.LE_NONE) NoteKind.Arrow else NoteKind.Line
        is PDAnnotationSquare -> NoteKind.Rectangle
        is PDAnnotationCircle -> NoteKind.Ellipse
        is PDAnnotationFreeText -> NoteKind.Text
        else -> NoteKind.Other
    }

    /** One entry per note; markup text is filled in by the caller from the page's characters (it needs PDFium), see [quadBoxes]. */
    class Raw(val info: NoteInfo, val quads: List<FloatArray>)

    fun read(page: PDPage, pageIndex: Int): List<Raw> {
        val f = PageFrame(page)
        val out = ArrayList<Raw>()
        page.annotations.forEachIndexed { i, a ->
            if (!isNote(a)) return@forEachIndexed
            val r = a.rectangle ?: return@forEachIndexed
            val colour = try { a.color?.toRGB()?.and(0xFFFFFF) ?: 0 } catch (_: Exception) { 0 }
            val quads = (a as? PDAnnotationTextMarkup)?.quadPoints?.toList()?.chunked(8)?.filter { it.size == 8 }?.map { q ->
                val xs = q.filterIndexed { n, _ -> n % 2 == 0 }; val ys = q.filterIndexed { n, _ -> n % 2 == 1 }
                floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
            } ?: emptyList()
            val info = NoteInfo(id(pageIndex, i, a), pageIndex, kind(a), colour, a.contents ?: "",
                f.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY))
            out += Raw(info, quads)
        }
        return out
    }
}

/** Text boxes (free text). Step 4 of the annotate plan fills this in; until then adding one says so plainly. */
internal object NoteText {
    fun freeText(d: PDDocument, f: PageFrame, n: Note.TextBox): PDAnnotation = throw UnsupportedOperationException("Text boxes are not in Leaf yet.")
    fun rebuild(d: PDDocument, a: PDAnnotationFreeText, text: String) {}
}
