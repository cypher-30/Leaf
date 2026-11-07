package leaf.pdf.jvm

import leaf.pdf.FieldKind
import leaf.pdf.FieldSpec
import leaf.pdf.PageRect
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.graphics.image.PDImage
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.awt.geom.Point2D
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Finds places on a flat page that look meant to be filled in: runs of underscores, long thin lines beside a label, and small empty squares (F031).
 * It looks only at what is drawn and written; it can be wrong, so the person sees every suggestion before anything is added.
 */
internal object PdfFieldDetect {
    /** One character of the page in displayed points from the top-left. */
    private class Ch(val c: String, val x: Float, val y: Float, val w: Float, val h: Float)
    private class Rect(val l: Float, val t: Float, val r: Float, val b: Float, val stroked: Boolean, val filled: Boolean, val whiteFill: Boolean)
    private class HLine(val x1: Float, val x2: Float, val y: Float)

    private class Collect(page: PDPage, val frame: PageFrame) : PDFGraphicsStreamEngine(page) {
        val rects = ArrayList<Rect>(); val lines = ArrayList<HLine>()
        private val pts = ArrayList<Point2D>(); private var rectPts: ArrayList<List<Point2D>> = ArrayList(); private var cur = Point2D.Float()
        private fun disp(p: Point2D): Pair<Float, Float> {
            // user space -> displayed points from the top-left (inverse of PageFrame.point)
            val f = frame; val w = f.displayedWidth; val h = f.displayedHeight
            val a = f.fractions(p.x.toFloat(), p.y.toFloat(), p.x.toFloat(), p.y.toFloat())
            return a.left * w to a.top * h
        }
        private fun addRect(r: List<Point2D>, stroked: Boolean, filled: Boolean) {
            val d = r.map { disp(it) }
            val l = d.minOf { it.first }; val rr = d.maxOf { it.first }; val t = d.minOf { it.second }; val b = d.maxOf { it.second }
            val white = filled && runCatching { val c = graphicsState.nonStrokingColor.toRGB(); (c shr 16 and 255) > 235 && (c shr 8 and 255) > 235 && (c and 255) > 235 }.getOrDefault(false)
            if (filled && !stroked && (b - t) <= 1.8f && (rr - l) >= 30f) lines += HLine(l, rr, (t + b) / 2) else rects += Rect(l, t, rr, b, stroked, filled, white)
        }
        private fun finish(stroked: Boolean, filled: Boolean) {
            for (r in rectPts) addRect(r, stroked, filled)
            if (stroked && rectPts.isEmpty() && pts.size == 2) {
                val a = disp(pts[0]); val b = disp(pts[1])
                if (abs(a.second - b.second) < 0.8f && abs(a.first - b.first) >= 30f) lines += HLine(min(a.first, b.first), max(a.first, b.first), (a.second + b.second) / 2)
            }
            pts.clear(); rectPts = ArrayList()
        }
        override fun appendRectangle(p0: Point2D, p1: Point2D, p2: Point2D, p3: Point2D) { rectPts.add(listOf(p0, p1, p2, p3)) }
        override fun drawImage(pdImage: PDImage) {}
        override fun clip(windingRule: Int) {}
        override fun moveTo(x: Float, y: Float) { cur = Point2D.Float(x, y); pts.clear(); pts += Point2D.Float(x, y) }
        override fun lineTo(x: Float, y: Float) { cur = Point2D.Float(x, y); pts += Point2D.Float(x, y) }
        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { cur = Point2D.Float(x3, y3); pts += Point2D.Float(x3, y3); pts += Point2D.Float(x3, y3) }
        override fun getCurrentPoint(): Point2D = cur
        override fun closePath() {}
        override fun endPath() { pts.clear(); rectPts = ArrayList() }
        override fun strokePath() = finish(true, false)
        override fun fillPath(windingRule: Int) = finish(false, true)
        override fun fillAndStrokePath(windingRule: Int) = finish(true, true)
        override fun shadingFill(shadingName: org.apache.pdfbox.cos.COSName) {}
    }

    private fun chars(d: PDDocument, index: Int): List<Ch> {
        val out = ArrayList<Ch>()
        val s = object : PDFTextStripper() {
            override fun processTextPosition(t: TextPosition) { out += Ch(t.unicode ?: "", t.xDirAdj, t.yDirAdj, t.widthDirAdj, t.heightDir) }
        }
        s.startPage = index + 1; s.endPage = index + 1; s.getText(d)
        return out
    }

    private fun label(chars: List<Ch>, left: Float, top: Float, bottom: Float): String {
        // words on the same line (their baseline inside the box's height) that end before [left]
        val line = chars.filter { it.y in (top - 4f)..(bottom + 3f) && it.x + it.w <= left + 2f }.sortedBy { it.x }
        if (line.isEmpty()) return ""
        // keep the words nearest the box: the last run without a wide gap
        val kept = ArrayList<Ch>(); var next = left
        for (c in line.asReversed()) { if (next - (c.x + c.w) > c.h * 1.6f && kept.isNotEmpty()) break; if (next - (c.x + c.w) > 60f && kept.isEmpty()) break; kept += c; next = c.x }
        return kept.asReversed().joinToString("") { it.c }.trim().trimEnd(':', '.', '_', '-', ' ').take(40).replace(Regex("\\s+"), " ")
    }

    private fun usable(name: String) = name.isNotBlank() && !name.contains('.') && name.all { it.code in 32..255 }

    /** Suggestions for page [index]; [taken] are names already in use (widened with each name given). */
    fun find(d: PDDocument, index: Int, taken: MutableSet<String>): List<FieldSpec> {
        val page = d.getPage(index); val frame = PageFrame(page); val w = frame.displayedWidth; val h = frame.displayedHeight
        val ch = chars(d, index)
        val eng = Collect(page, frame).also { it.processPage(page) }
        val existing = page.annotations.filterIsInstance<PDAnnotationWidget>().map { val r = it.rectangle; val f = frame.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY); listOf(f.left * w, f.top * h, f.right * w, f.bottom * h) }
        fun overlapsExisting(l: Float, t: Float, r: Float, b: Float) = existing.any { e -> l < e[2] && r > e[0] && t < e[3] && b > e[1] }
        class Found(val kind: FieldKind, val box: List<Float>, val label: String, val loose: Boolean)
        val found = ArrayList<Found>() // loose: may be kept without a label (an underscore run says plainly it is a blank)

        // 1. underscore runs
        var i = 0
        while (i < ch.size) {
            if (ch[i].c == "_") {
                var j = i; while (j + 1 < ch.size && ch[j + 1].c == "_" && abs(ch[j + 1].y - ch[i].y) < 1.5f) j++
                if (j - i + 1 >= 4) { val l = ch[i].x; val r = ch[j].x + ch[j].w; val base = ch[i].y; val hh = max(ch[i].h, 9f); found += Found(FieldKind.Text, listOf(l, base - hh * 1.2f, r, base + 2f), label(ch, l, base - hh, base), true) }
                i = j + 1
            } else i++
        }
        // 2. long thin lines (not an underline of words and not a table border)
        for (ln in eng.lines) {
            val len = ln.x2 - ln.x1
            if (len < 40f || len > w * 0.7f) continue
            val under = ch.count { it.c.isNotBlank() && it.c != "_" && it.y in (ln.y - 8f)..(ln.y + 1.5f) && it.x + it.w / 2 in ln.x1..ln.x2 }
            if (under >= 3) continue
            if (eng.lines.count { abs(it.y - ln.y) < 1f && it !== ln } > 3) continue
            val box = listOf(ln.x1, ln.y - 17f, ln.x2, ln.y - 1f)
            if (found.any { f -> f.box[0] < box[2] && f.box[2] > box[0] && f.box[1] < box[3] && f.box[3] > box[1] }) continue
            found += Found(FieldKind.Text, box, label(ch, ln.x1, ln.y - 16f, ln.y), false)
        }
        // 3. small empty squares are tick boxes; wider empty outlines are text boxes
        val outlines = eng.rects.filter { it.stroked && (!it.filled || it.whiteFill) }
        val textBoxes = outlines.filter { val rw = it.r - it.l; val rh = it.b - it.t; rw >= 60f && rh in 14f..60f && rw <= w * 0.75f }
        val tableLike = textBoxes.size > 12
        for (r in outlines) {
            val rw = r.r - r.l; val rh = r.b - r.t
            val inside = ch.any { it.c.isNotBlank() && it.x + it.w / 2 in r.l..r.r && it.y - it.h / 2 in r.t..r.b }
            if (inside) continue
            if (rw in 6f..16f && rh in 6f..16f && abs(rw - rh) <= 3f) {
                val right = ch.filter { it.y in (r.t - 2f)..(r.b + 6f) && it.x >= r.r - 1f }.sortedBy { it.x }
                var lab = ""; var next = r.r
                for (c in right) { if (c.x - next > c.h * 1.2f && lab.isNotEmpty()) break; if (c.x - next > 24f) break; lab += c.c; next = c.x + c.w }
                found += Found(FieldKind.Check, listOf(r.l, r.t, r.r, r.b), lab.trim().take(40), true)
            } else if (!tableLike && r in textBoxes) found += Found(FieldKind.Text, listOf(r.l, r.t, r.r, r.b), label(ch, r.l, r.t, r.b), false)
        }

        val out = ArrayList<FieldSpec>()
        for (fd in found.sortedWith(compareBy({ it.box[1] }, { it.box[0] }))) {
            val kind = fd.kind; val b = fd.box; val lab = fd.label
            if (!fd.loose && lab.isBlank()) continue   // a line or box with nothing beside it to say what it is for is more likely a rule or a cell
            if (ch.any { it.c.isNotBlank() && it.c != "_" && it.x + it.w / 2 in b[0]..b[2] && it.y - it.h * 0.3f in b[1]..b[3] }) continue   // words already written there
            val l = b[0].coerceIn(0f, w); val t = b[1].coerceIn(0f, h); val r = b[2].coerceIn(0f, w); val bt = b[3].coerceIn(0f, h)
            if (r - l < 6f || bt - t < 6f || overlapsExisting(l, t, r, bt)) continue
            if (out.any { o -> o.rect.left * w < r - 1 && o.rect.right * w > l + 1 && o.rect.top * h < bt - 1 && o.rect.bottom * h > t + 1 }) continue
            val base = if (usable(lab)) lab else if (kind == FieldKind.Check) "Tick box" else "Text"
            var name = base; var n = 2
            while (name in taken) name = "$base $n".also { n++ }
            taken += name
            out += FieldSpec(kind, name, index, PageRect(l / w, t / h, r / w, bt / h), multiline = kind == FieldKind.Text && (bt - t) > 36f)
        }
        return out
    }

    fun findAll(d: PDDocument): List<FieldSpec> {
        val taken = HashSet<String>(); d.documentCatalog.acroForm?.fieldTree?.forEach { taken += it.fullyQualifiedName }
        return (0 until d.numberOfPages).flatMap { find(d, it, taken) }
    }
}
