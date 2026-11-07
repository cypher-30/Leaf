package leaf.pdf.jvm

import leaf.pdf.HeaderFooterSpec
import leaf.pdf.MarkPlace
import leaf.pdf.NumberSpec
import leaf.pdf.PageMarkKind
import leaf.pdf.PageMarkSurvey
import leaf.pdf.WatermarkSpec
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.apache.pdfbox.util.Matrix
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Watermarks, headers, footers and page numbers. Each mark is drawn as an "Artifact" (page furniture, which screen readers skip) whose property
 * list carries /Leaf with the kind, so Leaf can find and take off exactly what it added. Words are upright as displayed, whatever the page's turn.
 */
internal object PdfMarks {
    private val ARTIFACT = COSName.getPDFName("Artifact")
    private val LEAF = COSName.getPDFName("Leaf")
    private val PROPERTIES = COSName.getPDFName("Properties")
    private const val GAP = 8f

    private fun kindValue(k: PageMarkKind) = k.name.lowercase()

    private fun pagesOf(d: PDDocument, pages: List<Int>): List<Int> {
        require(pages.isNotEmpty()) { "Choose at least one page." }
        require(pages.all { it in 0 until d.numberOfPages }) { "One of the chosen pages is not in this document." }
        return pages.distinct().sorted()
    }

    private fun rgb(c: Int) = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)

    private fun open(d: PDDocument, page: PDPage, behind: Boolean) =
        if (behind) PDPageContentStream(d, page, PDPageContentStream.AppendMode.PREPEND, true)
        else PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true)

    private fun begin(cs: PDPageContentStream, kind: PageMarkKind, subtype: String) {
        val dict = COSDictionary().apply { setName(COSName.TYPE, "Pagination"); setName(COSName.getPDFName("Subtype"), subtype); setString(LEAF, kindValue(kind)) }
        cs.saveGraphicsState()
        cs.beginMarkedContent(ARTIFACT, PDPropertyList.create(dict))
    }
    private fun end(cs: PDPageContentStream) { cs.endMarkedContent(); cs.restoreGraphicsState() }

    private fun width(font: PDFont, text: String, size: Float) = font.getStringWidth(text) / 1000f * size

    /** Draws [text] with its baseline starting at the displayed point ([x], [y]) (points from the top-left of the page), upright whatever the page's turn. */
    private fun write(cs: PDPageContentStream, frame: PageFrame, font: PDFont, size: Float, colour: Int, text: String, x: Float, y: Float) {
        val (ux, uy) = frame.point(x / frame.displayedWidth, y / frame.displayedHeight)
        val a = Math.toRadians(frame.turn.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        cs.beginText(); cs.setFont(font, size); val k = rgb(colour); cs.setNonStrokingColor(k[0], k[1], k[2])
        cs.setTextMatrix(Matrix(c, s, -s, c, ux, uy)); cs.showText(text); cs.endText()
    }

    private fun expand(template: String, page: Int, pages: Int, file: String): String =
        template.replace("{page}", page.toString()).replace("{pages}", pages.toString())
            .replace("{date}", LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)))
            .replace("{file}", file.removeSuffix(".pdf").removeSuffix(".PDF"))

    fun watermark(d: PDDocument, spec: WatermarkSpec, pages: List<Int>) {
        val text = spec.text.trim().replace('\n', ' ')
        require(text.isNotEmpty()) { "Type the words for the watermark." }
        val chosen = pagesOf(d, pages)
        val font = NoteText.stampFont(d, text)
        val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = spec.opacity.coerceIn(0.05f, 1f) }
        for (i in chosen) {
            val page = d.getPage(i); val frame = PageFrame(page)
            val w = frame.displayedWidth; val h = frame.displayedHeight
            val perPt = width(font, text, 1f)
            // the largest size whose turned word (width, and about 0.75 of the size for the letter height) still fits inside 90% of the page
            val shownAngle = if (spec.diagonal) Math.toRadians(45.0) else 0.0
            val ca = cos(shownAngle).toFloat(); val sa = sin(shownAngle).toFloat()
            val fit = min(w * 0.9f / (perPt * ca + 0.75f * sa), h * 0.9f / (perPt * sa + 0.75f * ca))
            val size = (fit * spec.scale.coerceIn(0.3f, 1f)).coerceAtLeast(8f)
            val shown = if (spec.diagonal) 45.0 else 0.0
            val phi = Math.toRadians(shown + frame.turn); val cs = cos(phi).toFloat(); val sn = sin(phi).toFloat()
            val tw = perPt * size
            val (cx, cy) = frame.point(0.5f, 0.5f)
            val ox = cx - (tw / 2) * cs + (size * 0.35f) * sn
            val oy = cy - (tw / 2) * sn - (size * 0.35f) * cs
            open(d, page, spec.behind).use { c ->
                begin(c, PageMarkKind.Watermark, "Watermark")
                c.setGraphicsStateParameters(gs)
                c.beginText(); c.setFont(font, size); val k = rgb(spec.colour); c.setNonStrokingColor(k[0], k[1], k[2])
                c.setTextMatrix(Matrix(cs, sn, -sn, cs, ox, oy)); c.showText(text); c.endText()
                end(c)
            }
        }
    }

    fun headerFooter(d: PDDocument, spec: HeaderFooterSpec, pages: List<Int>, file: String) {
        require(!spec.isEmpty) { "Type words for at least one of the six places." }
        require(spec.sizePt in 5f..48f) { "Choose a text size between 5 and 48 points." }
        val chosen = pagesOf(d, pages)
        val font = NoteText.stampFont(d, listOf(spec.headerLeft, spec.headerCentre, spec.headerRight, spec.footerLeft, spec.footerCentre, spec.footerRight).joinToString(" "))
        val total = d.numberOfPages
        for (i in chosen) {
            val page = d.getPage(i); val frame = PageFrame(page)
            val w = frame.displayedWidth; val h = frame.displayedHeight
            fun row(left: String, centre: String, right: String, top: Boolean, subtype: String, kind: PageMarkKind, c: PDPageContentStream) {
                val parts = listOf(left, centre, right).map { expand(it, i + 1, total, file).trim() }
                if (parts.all { it.isEmpty() }) return
                val widths = parts.map { width(font, it, spec.sizePt) }
                val xs = listOf(spec.marginPt, (w - widths[1]) / 2, w - spec.marginPt - widths[2])
                val used = parts.indices.filter { parts[it].isNotEmpty() }
                for ((a, b) in used.zipWithNext()) require(xs[a] + widths[a] + GAP <= xs[b]) { "The ${kind.label.lowercase()} words are too wide for page ${i + 1}: the parts would run into each other. Shorten them or choose a smaller size." }
                require(used.all { xs[it] >= 0f && xs[it] + widths[it] <= w }) { "The ${kind.label.lowercase()} words are wider than page ${i + 1}. Shorten them or choose a smaller size." }
                val y = if (top) spec.marginPt + spec.sizePt else h - spec.marginPt
                begin(c, kind, subtype)
                for (p in used) write(c, frame, font, spec.sizePt, spec.colour, parts[p], xs[p], y)
                end(c)
            }
            if (listOf(spec.headerLeft, spec.headerCentre, spec.headerRight).any { it.isNotBlank() } || listOf(spec.footerLeft, spec.footerCentre, spec.footerRight).any { it.isNotBlank() }) {
                open(d, page, false).use { c ->
                    row(spec.headerLeft, spec.headerCentre, spec.headerRight, true, "Header", PageMarkKind.Header, c)
                    row(spec.footerLeft, spec.footerCentre, spec.footerRight, false, "Footer", PageMarkKind.Footer, c)
                }
            }
        }
    }

    fun numbers(d: PDDocument, spec: NumberSpec, pages: List<Int>) {
        require(spec.sizePt in 5f..48f) { "Choose a text size between 5 and 48 points." }
        require(spec.startAt in 0..99999) { "Start the numbers at a whole number from 0 to 99999." }
        val chosen = pagesOf(d, pages)
        val font = NoteText.stampFont(d, spec.style.pattern)
        val last = spec.startAt + chosen.size - 1
        for ((n, i) in chosen.withIndex()) {
            val page = d.getPage(i); val frame = PageFrame(page)
            val w = frame.displayedWidth; val h = frame.displayedHeight
            val text = expand(spec.style.pattern, spec.startAt + n, last, "")
            val tw = width(font, text, spec.sizePt)
            val x = when (spec.place) { MarkPlace.TopLeft, MarkPlace.BottomLeft -> spec.marginPt; MarkPlace.TopCentre, MarkPlace.BottomCentre -> (w - tw) / 2; else -> w - spec.marginPt - tw }
            require(x >= 0f && x + tw <= w) { "The page number does not fit on page ${i + 1}. Choose a smaller size." }
            val y = if (spec.place.top) spec.marginPt + spec.sizePt else h - spec.marginPt
            open(d, page, false).use { c ->
                begin(c, PageMarkKind.Numbers, if (spec.place.top) "Header" else "Footer")
                write(c, frame, font, spec.sizePt, spec.colour, text, x, y)
                end(c)
            }
        }
    }

    fun bates(d: PDDocument, spec: leaf.pdf.BatesSpec, pages: List<Int>) {
        require(spec.sizePt in 5f..48f) { "Choose a text size between 5 and 48 points." }
        require(spec.digits in 1..9) { "Use between 1 and 9 digits." }
        require(spec.startAt in 0..999_999_999) { "Start at a whole number from 0 to 999999999." }
        require(spec.prefix.length <= 30 && spec.suffix.length <= 30) { "Keep the words before and after the number to 30 letters or fewer." }
        val chosen = pagesOf(d, pages)
        val last = spec.label(chosen.size - 1)
        val font = NoteText.stampFont(d, spec.prefix + spec.suffix + "0123456789")
        for ((n, i) in chosen.withIndex()) {
            val page = d.getPage(i); val frame = PageFrame(page)
            val w = frame.displayedWidth; val h = frame.displayedHeight
            val text = spec.label(n)
            val tw = width(font, text, spec.sizePt)
            val x = when (spec.place) { MarkPlace.TopLeft, MarkPlace.BottomLeft -> spec.marginPt; MarkPlace.TopCentre, MarkPlace.BottomCentre -> (w - tw) / 2; else -> w - spec.marginPt - tw }
            require(x >= 0f && x + tw <= w) { "The number $last does not fit on page ${i + 1}. Use fewer digits, shorter words or a smaller size." }
            val y = if (spec.place.top) spec.marginPt + spec.sizePt else h - spec.marginPt
            open(d, page, false).use { c ->
                begin(c, PageMarkKind.Bates, if (spec.place.top) "Header" else "Footer")
                write(c, frame, font, spec.sizePt, spec.colour, text, x, y)
                end(c)
            }
        }
    }

    /** A full-page rectangle drawn last with a blend mode: Saturation with grey takes the colour out, Difference with white turns every colour to its opposite. */
    fun colour(d: PDDocument, change: leaf.pdf.ColourChange, pages: List<Int>) {
        val chosen = pagesOf(d, pages)
        val gs = PDExtendedGraphicsState().apply {
            setBlendMode(if (change == leaf.pdf.ColourChange.Grey) org.apache.pdfbox.pdmodel.graphics.blend.BlendMode.SATURATION else org.apache.pdfbox.pdmodel.graphics.blend.BlendMode.DIFFERENCE)
        }
        for (i in chosen) {
            val page = d.getPage(i); val box = page.mediaBox
            open(d, page, false).use { c ->
                begin(c, PageMarkKind.Colour, "Watermark")
                c.setGraphicsStateParameters(gs)
                if (change == leaf.pdf.ColourChange.Grey) c.setNonStrokingColor(0.5f) else c.setNonStrokingColor(1f)
                c.addRect(box.lowerLeftX - 1f, box.lowerLeftY - 1f, box.width + 2f, box.height + 2f); c.fill()
                end(c)
            }
        }
    }

    // ---- Finding and taking off ----

    /** The kind of Leaf mark that the marked-content block starting at [tokens][i] (a BDC) is, or null when it is not one of ours. */
    private fun markKind(tokens: List<Any?>, i: Int, props: COSDictionary?): PageMarkKind? {
        val t = tokens[i]
        if (t !is Operator || t.name != "BDC" || i < 2 || tokens[i - 2] != ARTIFACT) return null
        val name = tokens[i - 1] as? COSName ?: return null
        val v = (props?.getDictionaryObject(name) as? COSDictionary)?.getString(LEAF) ?: return null
        return PageMarkKind.entries.firstOrNull { kindValue(it) == v }
    }

    /** The index of the EMC that closes the block opened at [open], or -1. */
    private fun close(tokens: List<Any?>, open: Int): Int {
        var depth = 0
        for (j in open + 1 until tokens.size) { val o = tokens[j]; if (o is Operator) when (o.name) { "BMC", "BDC" -> depth++; "EMC" -> { if (depth == 0) return j; depth-- } } }
        return -1
    }

    private fun propsOf(page: PDPage) = page.resources?.cosObject?.getDictionaryObject(PROPERTIES) as? COSDictionary
    private fun tokensOf(page: PDPage): List<Any?>? = if (page.hasContents()) PDFStreamParser(page.contents.use { it.readBytes() }).parse() else null

    fun survey(d: PDDocument): PageMarkSurvey {
        val counts = java.util.EnumMap<PageMarkKind, Int>(PageMarkKind::class.java)
        for (page in d.pages) {
            val tokens = tokensOf(page) ?: continue; val props = propsOf(page) ?: continue
            for (i in tokens.indices) markKind(tokens, i, props)?.let { counts.merge(it, 1, Int::plus) }
        }
        return PageMarkSurvey(counts)
    }

    fun remove(d: PDDocument, kinds: Set<PageMarkKind>): Int {
        var removed = 0
        for (page in d.pages) {
            val tokens = tokensOf(page) ?: continue; val props = propsOf(page) ?: continue
            val drop = BooleanArray(tokens.size); val names = HashSet<COSName>()
            var i = 0
            while (i < tokens.size) {
                val k = markKind(tokens, i, props)
                if (k != null && k in kinds) {
                    val j = close(tokens, i)
                    if (j > i) { for (x in i - 2..j) drop[x] = true; names += tokens[i - 1] as COSName; removed++; i = j + 1; continue }
                }
                i++
            }
            if (names.isEmpty()) continue
            val kept = tokens.filterIndexed { x, _ -> !drop[x] }
            val ns = PDStream(d)
            ns.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(kept) }
            page.setContents(ns)
            val stillUsed = kept.indices.filter { kept[it] is Operator && (kept[it] as Operator).name == "BDC" && it >= 1 }.mapNotNull { kept[it - 1] as? COSName }.toSet()
            for (n in names) if (n !in stillUsed) props.removeItem(n)
        }
        return removed
    }
}
