package leaf.pdf.jvm

import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import leaf.pdf.ShapeKind
import leaf.pdf.lightTint
import leaf.pdf.normaliseLink
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.PDResources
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
    /** The page's /Rotate (0, 90, 180, 270). */
    val turn: Int get() = rotation
    /** Size of the page as displayed, in points (width and height swap on a quarter turn). */
    val displayedWidth: Float get() = if (rotation == 90 || rotation == 270) box.height else box.width
    val displayedHeight: Float get() = if (rotation == 90 || rotation == 270) box.width else box.height
    fun point(p: PagePoint) = displayedToUser(p.x, p.y, box.lowerLeftX, box.lowerLeftY, box.width, box.height, rotation)
    fun point(x: Float, y: Float) = displayedToUser(x, y, box.lowerLeftX, box.lowerLeftY, box.width, box.height, rotation)
    fun fractions(left: Float, bottom: Float, right: Float, top: Float): PageRect =
        normaliseLink(left, bottom, right, top, box.lowerLeftX, box.lowerLeftY, box.width, box.height, rotation, null, null).let { PageRect(it.left, it.top, it.right, it.bottom) }
}

private fun rgb(colour: Int) = PDColor(floatArrayOf(((colour shr 16) and 255) / 255f, ((colour shr 8) and 255) / 255f, (colour and 255) / 255f), PDDeviceRGB.INSTANCE)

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
            is Note.Picture -> NotePicture.stamp(d, f, n)
        }
        a.annotationName = "leaf-" + UUID.randomUUID()
        a.isPrinted = true
        val now = Calendar.getInstance()
        a.setModifiedDate(now)
        (a as? PDAnnotationMarkup)?.creationDate = now
        val list = ArrayList(page.annotations)
        list.add(a)
        page.annotations = list
        if (n !is Note.TextBox && n !is Note.Picture) a.constructAppearances(d) // free text and pictures build their own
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

    /** Moves and resizes a picture or text box note. Other kinds are refused (they keep their place; delete and add again). */
    fun setRect(d: PDDocument, id: String, rect: PageRect) {
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        if (a is PDAnnotationFreeText) {
            NoteText.moveTo(d, page, a, rect)
            a.setModifiedDate(Calendar.getInstance())
            return
        }
        require(a is PDAnnotationRubberStamp && a.name == NotePicture.NAME) { "Only pictures and text boxes can be moved so far. Delete this note and add it again where you want it." }
        NotePicture.place(d, PageFrame(page), a, rect)
        a.setModifiedDate(Calendar.getInstance())
    }

    /** Changes the size and/or colour of a text box; see [leaf.pdf.PdfDocument.styleTextBox]. */
    fun styleTextBox(d: PDDocument, id: String, sizePt: Float?, colour: Int?) {
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        require(a is PDAnnotationFreeText) { "Only text boxes have a size and colour to change." }
        require(sizePt == null || sizePt in 4f..200f) { "That text size is not possible. Use a size between 4 and 200 points." }
        NoteText.rebuild(d, page, a, a.contents ?: "", sizePt, colour)
        a.setModifiedDate(Calendar.getInstance())
    }

    /** Turns a text box a quarter turn at a time; see [leaf.pdf.PdfDocument.turnTextBox]. */
    fun turnTextBox(d: PDDocument, id: String, quarterTurns: Int) {
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        require(a is PDAnnotationFreeText) { "Only text boxes can be turned here. Pictures have their own Turn buttons under Add picture." }
        val q = ((quarterTurns % 4) + 4) % 4
        if (q == 0) return
        NoteText.turn(d, page, a, q)
        a.setModifiedDate(Calendar.getInstance())
    }

    /** Turns and/or crops a picture note; see [leaf.pdf.PdfDocument.changePicture]. */
    fun changePicture(d: PDDocument, id: String, quarterTurns: Int, keep: PageRect?) {
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        require(a is PDAnnotationRubberStamp && a.name == NotePicture.NAME) { "Only pictures can be turned or cropped." }
        val f = PageFrame(page)
        val png = requireNotNull(NotePicture.upright(a, f.turn)) { "Leaf could not find the picture in this note." }
        var img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(png)) ?: throw IllegalArgumentException("Leaf could not read the picture in this note.")
        val r = a.rectangle.let { f.fractions(it.lowerLeftX, it.lowerLeftY, it.upperRightX, it.upperRightY) }
        val pageW = f.displayedWidth; val pageH = f.displayedHeight
        var left = r.left * pageW; var top = r.top * pageH; var w = (r.right - r.left) * pageW; var h = (r.bottom - r.top) * pageH
        if (keep != null) {
            require(keep.left >= 0f && keep.top >= 0f && keep.right <= 1f && keep.bottom <= 1f && keep.right - keep.left >= 0.05f && keep.bottom - keep.top >= 0.05f) { "That crop leaves too little of the picture." }
            val x0 = (keep.left * img.width).toInt(); val y0 = (keep.top * img.height).toInt()
            val x1 = (keep.right * img.width).toInt().coerceAtLeast(x0 + 1); val y1 = (keep.bottom * img.height).toInt().coerceAtLeast(y0 + 1)
            img = copyOf(img.getSubimage(x0, y0, x1.coerceAtMost(img.width) - x0, y1.coerceAtMost(img.height) - y0))
            left += keep.left * w; top += keep.top * h
            w *= keep.right - keep.left; h *= keep.bottom - keep.top
        }
        val turns = ((quarterTurns % 4) + 4) % 4
        if (turns != 0) {
            img = turnClockwise(img, turns)
            if (turns % 2 == 1) { val cx = left + w / 2; val cy = top + h / 2; val nw = h; val nh = w; w = nw; h = nh; left = cx - w / 2; top = cy - h / 2 }
        }
        // a turned or kept picture is never bigger than the page, and stays on it
        val fit = minOf(1f, pageW / w, pageH / h)
        if (fit < 1f) { val cx = left + w / 2; val cy = top + h / 2; w *= fit; h *= fit; left = cx - w / 2; top = cy - h / 2 }
        left = left.coerceIn(0f, pageW - w); top = top.coerceIn(0f, pageH - h)
        NotePicture.restamp(d, f, a, img, PageRect(left / pageW, top / pageH, (left + w) / pageW, (top + h) / pageH))
        a.setModifiedDate(Calendar.getInstance())
    }

    /** See [leaf.pdf.PdfDocument.tiltPicture]. */
    fun tiltPicture(d: PDDocument, id: String, degrees: Float) {
        require(degrees.isFinite() && degrees in -180f..180f && kotlin.math.abs(degrees) >= 0.1f) { "Type an angle between -180 and 180 degrees (not 0)." }
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        require(a is PDAnnotationRubberStamp && a.name == NotePicture.NAME) { "Only pictures can be turned." }
        val f = PageFrame(page)
        val png = requireNotNull(NotePicture.upright(a, f.turn)) { "Leaf could not find the picture in this note." }
        val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(png)) ?: throw IllegalArgumentException("Leaf could not read the picture in this note.")
        val rad = Math.toRadians(degrees.toDouble())
        val cos = kotlin.math.abs(kotlin.math.cos(rad)); val sin = kotlin.math.abs(kotlin.math.sin(rad))
        val nwPx = kotlin.math.ceil(img.width * cos + img.height * sin).toInt(); val nhPx = kotlin.math.ceil(img.width * sin + img.height * cos).toInt()
        require(nwPx.toLong() * nhPx <= 40_000_000L) { "That picture is too big to turn. Make it smaller first." }
        val out = java.awt.image.BufferedImage(nwPx, nhPx, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            translate(nwPx / 2.0, nhPx / 2.0); rotate(rad); translate(-img.width / 2.0, -img.height / 2.0)
            drawImage(img, 0, 0, null); dispose()
        }
        val r = a.rectangle.let { f.fractions(it.lowerLeftX, it.lowerLeftY, it.upperRightX, it.upperRightY) }
        val pageW = f.displayedWidth; val pageH = f.displayedHeight
        val w0 = (r.right - r.left) * pageW; val h0 = (r.bottom - r.top) * pageH
        val cx = (r.left + r.right) / 2 * pageW; val cy = (r.top + r.bottom) / 2 * pageH
        var w = (w0 * cos + h0 * sin).toFloat(); var h = (w0 * sin + h0 * cos).toFloat()
        val fit = minOf(1f, pageW / w, pageH / h); w *= fit; h *= fit
        val left = (cx - w / 2).coerceIn(0f, pageW - w); val top = (cy - h / 2).coerceIn(0f, pageH - h)
        NotePicture.restamp(d, f, a, out, PageRect(left / pageW, top / pageH, (left + w) / pageW, (top + h) / pageH))
        a.setModifiedDate(Calendar.getInstance())
    }

    private fun copyOf(img: java.awt.image.BufferedImage) = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }

    private fun turnClockwise(img: java.awt.image.BufferedImage, turns: Int): java.awt.image.BufferedImage {
        val w = img.width; val h = img.height
        val swap = turns % 2 == 1
        val out = java.awt.image.BufferedImage(if (swap) h else w, if (swap) w else h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) {
            val (nx, ny) = when (turns) { 1 -> (h - 1 - y) to x; 2 -> (w - 1 - x) to (h - 1 - y); else -> y to (w - 1 - x) }
            out.setRGB(nx, ny, img.getRGB(x, y))
        }
        return out
    }

    fun setText(d: PDDocument, id: String, text: String) {
        val (page, a) = requireNotNull(find(d, id)) { "That note is not in the document any more." }
        a.contents = text
        a.setModifiedDate(Calendar.getInstance())
        if (a is PDAnnotationFreeText) NoteText.rebuild(d, page, a, text)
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
        is PDAnnotationRubberStamp -> NoteKind.Picture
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
            val colour = if (a is PDAnnotationFreeText) NoteText.colourOf(a) else try { a.color?.toRGB()?.and(0xFFFFFF) ?: 0 } catch (_: Exception) { 0 }
            val quads = (a as? PDAnnotationTextMarkup)?.quadPoints?.toList()?.chunked(8)?.filter { it.size == 8 }?.map { q ->
                val xs = q.filterIndexed { n, _ -> n % 2 == 0 }; val ys = q.filterIndexed { n, _ -> n % 2 == 1 }
                floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
            } ?: emptyList()
            val info = NoteInfo(id(pageIndex, i, a), pageIndex, kind(a), colour, a.contents ?: "",
                f.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), if (a is PDAnnotationFreeText) NoteText.sizeOf(a) else 0f,
                if (a is PDAnnotationFreeText) NoteText.turnOf(a, f) else 0)
            out += Raw(info, quads)
        }
        return out
    }
}

/**
 * Pictures (signatures): a stamp annotation whose appearance draws the PNG. The picture is turned against the page's /Rotate before it is
 * embedded, so it reads upright as displayed on all four turns.
 */
internal object NotePicture {
    /** The annotation name Leaf gives its pictures; [PictureOverlay] looks for it. */
    const val NAME = "Leaf picture"

    fun stamp(d: PDDocument, f: PageFrame, n: Note.Picture): PDAnnotation {
        require(n.png.isNotEmpty()) { "There is no picture to place." }
        val source = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(n.png)) ?: throw IllegalArgumentException("Leaf could not read that picture.")
        val turned = turnAgainst(source, f.turn)
        val (x1, y1) = f.point(n.rect.left, n.rect.top); val (x2, y2) = f.point(n.rect.right, n.rect.bottom)
        val rect = PDRectangle(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
        require(rect.width > 1f && rect.height > 1f) { "The picture is too small to place." }
        val a = PDAnnotationRubberStamp()
        a.contents = n.label
        a.name = NAME
        draw(d, a, rect, org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, turned))
        return a
    }

    /** Gives [a] the rectangle [rect] and an appearance that draws [image] to fill it. */
    private fun draw(d: PDDocument, a: PDAnnotationRubberStamp, rect: PDRectangle, image: org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject) {
        a.rectangle = rect
        val stream = PDAppearanceStream(d)
        stream.bBox = PDRectangle(rect.width, rect.height)
        stream.resources = PDResources()
        org.apache.pdfbox.pdmodel.PDPageContentStream(d, stream).use { cs -> cs.drawImage(image, 0f, 0f, rect.width, rect.height) }
        val ap = PDAppearanceDictionary()
        ap.setNormalAppearance(stream)
        a.appearance = ap
    }

    /** The picture inside a stamp made by [stamp], or null. */
    private fun imageOf(a: PDAnnotation): org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject? {
        val res = a.appearance?.normalAppearance?.appearanceStream?.resources ?: return null
        return res.xObjectNames.asSequence().mapNotNull { res.getXObject(it) as? org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject }.firstOrNull()
    }

    /** Moves and resizes the picture of [a] to [shown] (page fractions as displayed), keeping the same picture. */
    fun place(d: PDDocument, f: PageFrame, a: PDAnnotationRubberStamp, shown: PageRect) {
        require(shown.right - shown.left > 0.005f && shown.bottom - shown.top > 0.005f) { "The picture is too small to place." }
        val image = imageOf(a) ?: throw IllegalArgumentException("Leaf could not find the picture in this note.")
        val (x1, y1) = f.point(shown.left, shown.top); val (x2, y2) = f.point(shown.right, shown.bottom)
        draw(d, a, PDRectangle(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1)), image)
    }

    /** Gives [a] a new picture ([img], upright as displayed) at [shown] (page fractions as displayed). */
    fun restamp(d: PDDocument, f: PageFrame, a: PDAnnotationRubberStamp, img: java.awt.image.BufferedImage, shown: PageRect) {
        require(shown.right - shown.left > 0.005f && shown.bottom - shown.top > 0.005f) { "The picture is too small to place." }
        val (x1, y1) = f.point(shown.left, shown.top); val (x2, y2) = f.point(shown.right, shown.bottom)
        draw(d, a, PDRectangle(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1)),
            org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, turnAgainst(img, f.turn)))
    }

    /** The picture of [a] as an upright PNG (turned back by the page's [turn]), or null when [a] is not one of Leaf's pictures. */
    fun upright(a: PDAnnotation, turn: Int): ByteArray? {
        if (a !is PDAnnotationRubberStamp || a.name != NAME) return null
        val img = imageOf(a)?.image ?: return null
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(uprightPicture(img, turn), "png", it) }.toByteArray()
    }

    /** [img] turned back by the page's [turn] degrees, so that after the page's own turn it reads upright. */
    private fun turnAgainst(img: java.awt.image.BufferedImage, turn: Int): java.awt.image.BufferedImage {
        if (turn == 0) return img
        val w = img.width; val h = img.height
        val swap = turn == 90 || turn == 270
        val out = java.awt.image.BufferedImage(if (swap) h else w, if (swap) w else h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) {
            // the page turns clockwise by [turn], so the stored picture turns counter-clockwise by it
            val (nx, ny) = when (turn) { 90 -> y to (w - 1 - x); 180 -> (w - 1 - x) to (h - 1 - y); else -> (h - 1 - y) to x }
            out.setRGB(nx, ny, img.getRGB(x, y))
        }
        return out
    }
}

/**
 * Text boxes: PDF free-text annotations drawn by PDFBox's own appearance builder, which wraps the lines. The text is written in the bundled
 * Atkinson Hyperlegible Next (Latin alphabets, with accents), embedded whole: PDFBox's subsetting does not survive its free-text builder
 * (found 2026-10-21: the saved font had no font program, so the text drew in a substitute font with the wrong letters). A document that
 * already holds that font from an earlier text box reuses it, so the cost is paid once per document. Other alphabets (Greek, Cyrillic,
 * Arabic, CJK) get a plain message until a font that covers them is bundled.
 */
internal object NoteText {
    /** Space kept free inside the box on every side, in points. */
    private const val INSET = 2f
    private const val LINE = 1.3f
    private const val FONT_NAME = "AtkinsonHyperlegibleNext-Regular"

    internal val bundledFont: ByteArray get() = bundled
    private val bundled: ByteArray by lazy { NoteText::class.java.getResourceAsStream("/fonts/AtkinsonHyperlegibleNext.ttf")!!.use { it.readBytes() } }
    /** Which characters the bundled font has, read once. */
    private val coverage by lazy { org.apache.fontbox.ttf.TTFParser().parse(org.apache.pdfbox.io.RandomAccessReadBuffer(bundled)).unicodeCmapLookup }

    /** The first character of [text] the font cannot draw, or null when it can draw everything. */
    private fun missing(text: String): Int? = text.codePoints().toArray().firstOrNull { cp -> cp > 32 && coverage.getGlyphId(cp) == 0 }

    /** Throws the plain-words refusal when [text] cannot be written. */
    fun check(text: String) {
        val bad = missing(text) ?: return
        throw IllegalArgumentException("Leaf cannot write the character \"" + String(Character.toChars(bad)) + "\" in a text box yet. English and other Latin-alphabet languages work; other alphabets need a font that Leaf does not include yet.")
    }

    /** A font already embedded by an earlier text box in this document, if there is one. */
    private fun existingFont(d: PDDocument): PDFont? = try {
        d.pages.asSequence().flatMap { it.annotations.asSequence() }.filterIsInstance<PDAnnotationFreeText>().mapNotNull { a ->
            val res = a.appearance?.normalAppearance?.appearanceStream?.resources ?: return@mapNotNull null
            res.fontNames.asSequence().mapNotNull { res.getFont(it) }.firstOrNull { it is PDType0Font && it.isEmbedded && it.name == FONT_NAME }
        }.firstOrNull()
    } catch (_: Exception) { null }

    /** The font that writes [text]: the one already in the document, else the bundled one embedded now. */
    private fun fontFor(d: PDDocument, text: String): PDFont {
        check(text)
        return existingFont(d) ?: PDType0Font.load(d, bundled.inputStream(), false)
    }

    /** The bundled font, embedded as a subset, for words stamped on pages (see [PdfMarks]). Throws the plain-words refusal for a character it lacks. */
    fun stampFont(d: PDDocument, text: String): PDFont { check(text); return PDType0Font.load(d, bundled.inputStream(), true) }

    /** Number of lines [text] takes at [sizePt] in a box [widthPt] wide: words wrap at spaces, a new line starts at each Enter. */
    internal fun lineCount(font: PDFont, text: String, sizePt: Float, widthPt: Float): Int {
        val space = font.getStringWidth(" ") / 1000f * sizePt
        var lines = 0
        for (para in text.split('\n')) {
            var cur = 0f; var started = false
            for (word in para.split(' ')) {
                val w = font.getStringWidth(word) / 1000f * sizePt
                if (!started) { started = true; lines++; cur = w } else if (cur + space + w <= widthPt) cur += space + w else { lines++; cur = w }
                if (w > widthPt && widthPt > 1f) lines += (w / widthPt).toInt() // one very long word breaks over several lines
            }
            if (!started) lines++
        }
        return maxOf(1, lines)
    }

    /** Height in points that [text] needs in a box [widthPt] wide, including the space kept free round it. */
    private fun neededHeight(font: PDFont, text: String, sizePt: Float, widthPt: Float): Float =
        lineCount(font, text, sizePt, widthPt - 2 * INSET) * sizePt * LINE + 2 * INSET

    private fun da(font: org.apache.pdfbox.cos.COSName, sizePt: Float, rgb: Int) =
        "/${font.name} ${sizePt} Tf ${((rgb shr 16) and 255) / 255f} ${((rgb shr 8) and 255) / 255f} ${(rgb and 255) / 255f} rg"

    fun freeText(d: PDDocument, f: PageFrame, n: Note.TextBox): PDAnnotation {
        require(n.text.isNotBlank()) { "Type some text first." }
        val a = PDAnnotationFreeText()
        a.intent = PDAnnotationFreeText.IT_FREE_TEXT
        a.contents = n.text
        a.borderStyle = PDBorderStyleDictionary().also { it.width = 0f }
        a.setRectDifferences(INSET)
        a.cosObject.setInt(org.apache.pdfbox.cos.COSName.ROTATE, f.turn) // the text turns with the page
        val font = fontFor(d, n.text)
        // The box grows downwards when the text needs more room than was asked for, and stops at the page edge.
        a.rectangle = rectOf(f, fit(f, font, n.text, n.sizePt, n.rect, 0))
        build(d, a, font, n.sizePt, n.colour)
        return a
    }

    private val DA_PATTERN = Regex("""([0-9.]+)\s+Tf\s+([0-9.]+)\s+([0-9.]+)\s+([0-9.]+)\s+rg""")
    private fun defaultAppearanceMatch(a: PDAnnotationFreeText) = DA_PATTERN.find(a.defaultAppearance ?: "")

    /** The colour of a text box's words (0xRRGGBB), read from its default appearance; the annotation's own colour is the background and is left empty. */
    fun colourOf(a: PDAnnotationFreeText): Int {
        val m = defaultAppearanceMatch(a) ?: return 0x2B2A26
        val (r, g, b) = m.groupValues.drop(2).map { ((it.toFloatOrNull() ?: 0f) * 255).toInt().coerceIn(0, 255) }
        return (r shl 16) or (g shl 8) or b
    }

    /** The size in points of a text box's words, read from its default appearance. */
    fun sizeOf(a: PDAnnotationFreeText): Float = defaultAppearanceMatch(a)?.groupValues?.get(1)?.toFloatOrNull() ?: 14f

    /** Gives a text box a new place and width (page fractions as displayed) and draws it again there; it grows downwards if its words need more room. */
    fun moveTo(d: PDDocument, page: PDPage, a: PDAnnotationFreeText, rect: PageRect) {
        require(rect.right - rect.left > 0.005f && rect.bottom - rect.top > 0.005f) { "The text box is too small." }
        val f = PageFrame(page)
        val sideways = turnOf(a, f) % 180 != 0
        require(if (sideways) rect.bottom - rect.top > 0.02f else rect.right - rect.left > 0.02f) { "The text box is too small." }
        a.rectangle = rectOf(f, rect)
        rebuild(d, page, a, a.contents ?: "")
    }

    /** Rewrites the appearance of a text box after its words changed (or its size or colour: [newSize], [newRgb]); the box grows if the new text needs it. */
    fun rebuild(d: PDDocument, page: PDPage, a: PDAnnotationFreeText, text: String, newSize: Float? = null, newRgb: Int? = null) {
        require(text.isNotBlank()) { "A text box needs some text. Use Delete to remove it." }
        val size = newSize ?: sizeOf(a)
        val rgb = newRgb ?: colourOf(a)
        val font = fontFor(d, text)
        val f = PageFrame(page)
        val r = a.rectangle
        val shown = f.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY)
        a.rectangle = rectOf(f, fit(f, font, text, size, shown, turnOf(a, f)))
        build(d, a, font, size, rgb)
    }

    /**
     * How far the words of [a] are turned clockwise as shown on screen: 0, 90, 180 or 270. The box's /Rotate (an Acrobat key that PDFBox's
     * drawing honours) turns its words counter-clockwise on the unturned page, and the page's own turn then turns everything clockwise.
     */
    fun turnOf(a: PDAnnotationFreeText, f: PageFrame): Int = (((f.turn - a.cosObject.getInt(org.apache.pdfbox.cos.COSName.ROTATE, 0)) % 360) + 360) % 360 / 90 * 90

    /** Turns the box [quarterTurns] quarter turns clockwise about its middle: the box swaps width and height, stays on the page, and is drawn again. */
    fun turn(d: PDDocument, page: PDPage, a: PDAnnotationFreeText, quarterTurns: Int) {
        val f = PageFrame(page)
        val now = turnOf(a, f)
        val next = (now + quarterTurns * 90) % 360
        a.cosObject.setInt(org.apache.pdfbox.cos.COSName.ROTATE, ((f.turn - next) % 360 + 360) % 360)
        if (quarterTurns % 2 == 1) {
            val r = a.rectangle
            val shown = f.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY)
            val pw = f.displayedWidth; val ph = f.displayedHeight
            val wPt = (shown.right - shown.left) * pw; val hPt = (shown.bottom - shown.top) * ph
            val cx = (shown.left + shown.right) / 2 * pw; val cy = (shown.top + shown.bottom) / 2 * ph
            val nw = minOf(hPt, pw); val nh = minOf(wPt, ph)
            val left = (cx - nw / 2).coerceIn(0f, pw - nw); val top = (cy - nh / 2).coerceIn(0f, ph - nh)
            a.rectangle = rectOf(f, PageRect(left / pw, top / ph, (left + nw) / pw, (top + nh) / ph))
        }
        rebuild(d, page, a, a.contents ?: "")
    }

    /**
     * The box [shown] made big enough for [text]: the lines run along its width (upright or upside down) or its height (turned a quarter), and
     * the box grows in the direction new lines are added: down when upright, left when turned clockwise, up when upside down, right when turned
     * the other way. It stops at the page edge.
     */
    private fun fit(f: PageFrame, font: PDFont, text: String, sizePt: Float, shown: PageRect, turn: Int): PageRect {
        val pw = f.displayedWidth; val ph = f.displayedHeight
        val sideways = turn == 90 || turn == 270
        val need = neededHeight(font, text, sizePt, if (sideways) (shown.bottom - shown.top) * ph else (shown.right - shown.left) * pw)
        return when (turn) {
            90 -> PageRect(minOf(shown.left, shown.right - need / pw).coerceAtLeast(0f), shown.top, shown.right, shown.bottom)
            180 -> PageRect(shown.left, minOf(shown.top, shown.bottom - need / ph).coerceAtLeast(0f), shown.right, shown.bottom)
            270 -> PageRect(shown.left, shown.top, maxOf(shown.right, shown.left + need / pw).coerceAtMost(1f), shown.bottom)
            else -> PageRect(shown.left, shown.top, shown.right, maxOf(shown.bottom, shown.top + need / ph).coerceAtMost(1f))
        }
    }

    private fun rectOf(f: PageFrame, shown: PageRect): PDRectangle {
        val (x1, y1) = f.point(shown.left, shown.top); val (x2, y2) = f.point(shown.right, shown.bottom)
        return PDRectangle(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
    }

    /**
     * PDFBox looks a free-text font up by name in the form's default resources, so the font is put there for the moment of drawing and taken
     * out again (and the form removed if it was only made for this), leaving the document as it was except for the note.
     */
    private fun build(d: PDDocument, a: PDAnnotationFreeText, font: PDFont, sizePt: Float, rgb: Int) {
        val catalog = d.documentCatalog
        val madeForm = catalog.acroForm == null
        val form = catalog.acroForm ?: PDAcroForm(d).also { catalog.acroForm = it }
        val resources = form.defaultResources ?: PDResources().also { form.defaultResources = it }
        val name = resources.add(font)
        try {
            a.defaultAppearance = da(name, sizePt, rgb)
            a.constructAppearances(d)
        } finally {
            resources.cosObject.getDictionaryObject(org.apache.pdfbox.cos.COSName.FONT)?.let { (it as? org.apache.pdfbox.cos.COSDictionary)?.removeItem(name) }
            if (madeForm) catalog.acroForm = null
        }
    }
}
