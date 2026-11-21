package leaf.pdf.jvm

import leaf.pdf.PageRect
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSInteger
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSObject
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkInfo
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureTreeRoot
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject
import org.apache.pdfbox.pdmodel.graphics.form.PDTransparencyGroup
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationPopup
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import org.apache.pdfbox.util.Matrix

/**
 * What each drawing command of a page draws. Operators are counted in the order PDFBox's own parser gives them, the same order
 * [PDFStreamParser] gives when the stream is rewritten, so "operator n" means the same thing to both. Commands inside a form
 * XObject, a transparency group or a Type 3 glyph belong to the top-level command that drew them.
 */
internal class PageRecorder(private val frame: PageFrame) : PDFTextStripper() {
    class Glyph(val ch: String, val x: Float, val y: Float, val w: Float, val h: Float, val size: Float, val bold: Boolean)
    class Drawn { val glyphs = ArrayList<Glyph>(); var box: PageRect? = null }

    /** Top-level operator index to what it drew. */
    val ops = HashMap<Int, Drawn>()
    /** MCID (top-level marked content) to what was drawn inside it. */
    val marked = HashMap<Int, Drawn>()
    var operators = 0; private set
    /** Fonts that drew at least one letter on this page (forms and Type 3 glyphs included). */
    val fontsUsed = LinkedHashSet<org.apache.pdfbox.pdmodel.font.PDFont>()
    private var index = -1
    private var depth = 0
    private val mc = ArrayList<Int?>()

    private fun inMarked(): Drawn? = mc.lastOrNull { it != null }?.let { marked.getOrPut(it) { Drawn() } }

    /** Operators that PDFBox carries out by calling others (T* calls Td, ' calls T* and Tj) must count once. */
    private var nesting = 0

    override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
        if (depth == 0 && nesting == 0) {
            index++; operators = index + 1
            when (operator.name) {
                "BDC" -> mc += (operands.getOrNull(1) as? COSDictionary)?.getInt(COSName.MCID, -1)?.takeIf { it >= 0 }
                "BMC" -> mc += null
                "EMC" -> if (mc.isNotEmpty()) mc.removeAt(mc.size - 1)
                "Do" -> {
                    val name = operands.getOrNull(0) as? COSName
                    val xo = name?.let { runCatching { resources?.getXObject(it) }.getOrNull() }
                    if (xo is PDImageXObject) unitSquare()
                }
                "BI" -> unitSquare()
            }
        }
        nesting++
        try { super.processOperator(operator, operands) } finally { nesting-- }
    }

    /** An image fills the unit square of the current matrix; its box is kept for the command and the marked content around it. */
    private fun unitSquare() {
        val m: Matrix = graphicsState.currentTransformationMatrix
        val pts = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).map { (x, y) -> m.transformPoint(x, y) }
        val r = frame.fractions(pts.minOf { it.x.toFloat() }, pts.minOf { it.y.toFloat() }, pts.maxOf { it.x.toFloat() }, pts.maxOf { it.y.toFloat() })
        ops.getOrPut(index) { Drawn() }.box = r
        inMarked()?.let { d -> d.box = d.box?.let { PageRect(minOf(it.left, r.left), minOf(it.top, r.top), maxOf(it.right, r.right), maxOf(it.bottom, r.bottom)) } ?: r }
    }

    // a form's own operators run with nesting 0 again: depth keeps them from counting as the page's
    override fun showForm(form: PDFormXObject) { depth++; val n = nesting; nesting = 0; try { super.showForm(form) } finally { depth--; nesting = n } }
    override fun showTransparencyGroup(form: PDTransparencyGroup) { depth++; try { super.showTransparencyGroup(form) } finally { depth-- } }
    override fun processType3Stream(charProc: org.apache.pdfbox.pdmodel.font.PDType3CharProc, textRenderingMatrix: Matrix) {
        depth++; try { super.processType3Stream(charProc, textRenderingMatrix) } finally { depth-- }
    }

    override fun processTextPosition(t: TextPosition) {
        t.font?.let { fontsUsed += it }
        val u = t.unicode ?: return
        val bold = t.font?.let { f -> (f.name ?: "").contains("Bold", true) || (f.fontDescriptor?.fontWeight ?: 0f) >= 600f } == true
        val g = Glyph(u, t.xDirAdj, t.yDirAdj, t.widthDirAdj, t.heightDir, t.fontSizeInPt, bold)
        if (index >= 0) ops.getOrPut(index) { Drawn() }.glyphs += g
        inMarked()?.glyphs?.add(g)
    }

    companion object {
        fun of(d: PDDocument, page: Int): PageRecorder {
            val r = PageRecorder(PageFrame(d.getPage(page)))
            r.startPage = page + 1; r.endPage = page + 1; r.sortByPosition = false
            r.getText(d)
            return r
        }
    }
}

/** F072: automatic tags (structure) for a file that has none, so screen readers can follow it. See [leaf.pdf.PdfDocument.autoTag]. */
internal object PdfTagging {
    private val SHOW = setOf("Tj", "TJ", "'", "\"")
    private val PATH_BUILD = setOf("m", "l", "c", "v", "y", "h", "re")
    private val PATH_PAINT = setOf("S", "s", "f", "F", "f*", "B", "B*", "b", "b*", "n")
    private val LIST_MARK = Regex("^\\s*([•◦▪●‣∙·■–—*-]|\\(?\\d{1,3}[.)]|\\(?[a-zA-Z][.)])(\\s|$)")
    /** Dot leaders between a contents entry and its page number (the number may be drawn with them). */
    private val LEADER = Regex("^[.\u00B7\u2026_\\s-]{6,}\\d{0,4}\\s*$")
    private val PAGE_NUMBER = Regex("^(page\\s*)?\\d{1,4}(\\s*(of|/)\\s*\\d{1,4})?$", RegexOption.IGNORE_CASE)

    /** An element Leaf is making: its type and, per page, the MCIDs it owns. */
    class Elem(var type: String, val page: Int) {
        val mcids = ArrayList<Pair<Int, Int>>() // (page, MCID)
        val kids = ArrayList<Elem>()
        var box: PageRect? = null
        var order = 0
    }

    private class Line(val page: Int, val ops: MutableList<Int>, var y: Float, var size: Float, var left: Float, var right: Float, val text: StringBuilder, var bold: Boolean)

    private sealed class Block(val page: Int, val lines: MutableList<Line>) {
        class Para(page: Int, l: Line) : Block(page, mutableListOf(l))
        class Heading(page: Int, l: Line) : Block(page, mutableListOf(l))
        class Item(page: Int, l: Line) : Block(page, mutableListOf(l))
        class Running(page: Int, l: Line) : Block(page, mutableListOf(l))
        val first get() = lines.first().ops.first()
        val size get() = lines.first().size
    }

    private fun shape(s: String) = s.trim().replace(Regex("\\d+"), "#").lowercase()

    /** Makes the lines of one page from the commands that draw text, in the order they are drawn. */
    private fun lines(page: Int, rec: PageRecorder): List<Line> {
        val out = ArrayList<Line>()
        for (i in 0 until rec.operators) {
            val g = rec.ops[i]?.glyphs?.filter { it.ch.isNotBlank() } ?: continue
            if (g.isEmpty()) continue
            val y = g.map { it.y }.sorted()[g.size / 2]
            val size = g.maxOf { it.size }.coerceAtLeast(1f)
            val left = g.minOf { it.x }; val right = g.maxOf { it.x + it.w }
            val text = rec.ops[i]!!.glyphs.joinToString("") { it.ch }
            val bold = g.count { it.bold } * 2 > g.size
            val cur = out.lastOrNull()
            if (cur != null && kotlin.math.abs(y - cur.y) <= 0.5f * maxOf(size, cur.size) && left - cur.right <= 2.5f * size && left >= cur.left - 1f) {
                cur.ops += i; cur.right = maxOf(cur.right, right); cur.size = maxOf(cur.size, size); cur.text.append(text); cur.bold = cur.bold && bold
            } else out += Line(page, mutableListOf(i), y, size, left, right, StringBuilder(text), bold)
        }
        return out
    }

    /** Where the letters drawn by [ops] sit, as fractions of the page as shown. */
    private fun boxOf(d: PDDocument, p: Int, rec: PageRecorder, ops: List<Int>): PageRect? {
        val g = ops.flatMap { rec.ops[it]?.glyphs.orEmpty() }.filter { it.ch.isNotBlank() }
        if (g.isEmpty()) return null
        val f = PageFrame(d.getPage(p)); val w = f.displayedWidth; val h = f.displayedHeight
        return PageRect(g.minOf { it.x } / w, g.minOf { it.y - it.h } / h, g.maxOf { it.x + it.w } / w, g.maxOf { it.y } / h)
    }

    /** The words drawn inside [r] (fractions of the page as shown), for a link's description. */
    fun wordsIn(d: PDDocument, p: Int, rec: PageRecorder, r: PageRect): String {
        val f = PageFrame(d.getPage(p)); val w = f.displayedWidth; val h = f.displayedHeight
        return rec.ops.entries.sortedBy { it.key }.flatMap { it.value.glyphs }
            .filter { g -> val cx = (g.x + g.w / 2) / w; val cy = (g.y - g.h / 2) / h; cx in r.left..r.right && cy in r.top..r.bottom }
            .joinToString("") { it.ch }.replace(Regex("\\s+"), " ").trim()
    }

    class Plan(val elems: List<Elem>, val target: Map<Pair<Int, Int>, Elem?>) // (page, op) to element; null means decoration (artifact)

    /** Reads the whole file into blocks and figures and decides what each drawing command belongs to. */
    fun plan(d: PDDocument, recs: List<PageRecorder>): Plan {
        val pages = d.numberOfPages
        val allLines = (0 until pages).map { lines(it, recs[it]) }
        // body size: the size most letters are written in
        val bySize = HashMap<Float, Int>()
        for (l in allLines.flatten()) bySize.merge(Math.round(l.size * 2) / 2f, l.text.length, Int::plus)
        val body = bySize.maxByOrNull { it.value }?.key ?: 11f
        // running heads and feet: short lines near the top or bottom that repeat on other pages, or page numbers
        val heights = (0 until pages).map { PageFrame(d.getPage(it)).displayedHeight }
        fun edge(l: Line) = l.y < heights[l.page] * 0.08f || l.y > heights[l.page] * 0.92f
        val repeated = HashMap<String, MutableSet<Int>>()
        for (l in allLines.flatten()) if (edge(l)) repeated.getOrPut(shape(l.text.toString())) { HashSet() }.add(l.page)
        fun running(l: Line) = edge(l) && l.text.length <= 120 && (PAGE_NUMBER.matches(l.text.trim()) || (pages >= 2 && (repeated[shape(l.text.toString())]?.size ?: 0) >= 2))

        val target = HashMap<Pair<Int, Int>, Elem?>()
        val elems = ArrayList<Elem>()
        val headings = ArrayList<Pair<Elem, Float>>()
        for (p in 0 until pages) {
            val blocks = ArrayList<Block>()
            for (l in allLines[p]) {
                val text = l.text.toString().trim()
                val isHead = !running(l) && l.size >= body * 1.12f && text.length <= 120
                val mark = LIST_MARK.containsMatchIn(text) && !isHead
                val cur = blocks.lastOrNull(); val prev = cur?.lines?.last()
                val gap = if (prev != null) l.y - prev.y else -1f
                val near = prev != null && gap > 0f && gap <= 1.9f * maxOf(l.size, prev.size)
                val same = prev != null && kotlin.math.abs(l.size - prev.size) <= 0.6f
                // a footnote mark or other tiny piece drawn after its line joins the block it sits in
                val home = if (text.length <= 3 && l.size < body * 0.9f) blocks.lastOrNull { b -> b !is Block.Running && b.lines.any { kotlin.math.abs(it.y - l.y) <= it.size } } else null
                when {
                    running(l) || LEADER.matches(text) -> blocks += Block.Running(p, l)
                    home != null -> home.lines.last().ops += l.ops
                    cur is Block.Heading && isHead && near && same -> cur.lines += l
                    isHead -> blocks += Block.Heading(p, l)
                    mark -> blocks += Block.Item(p, l)
                    cur is Block.Item && near && same && l.left > cur.lines.first().left + 0.5f * l.size -> cur.lines += l
                    cur is Block.Para && near && same -> cur.lines += l
                    else -> blocks += Block.Para(p, l)
                }
            }
            // a "heading" of more than two lines, or a long sentence, is a lead paragraph in bigger letters
            for (i in blocks.indices) {
                val b = blocks[i]
                if (b is Block.Heading) {
                    val t = b.lines.joinToString(" ") { it.text.toString() }.trim()
                    if (b.lines.size > 2 || (t.length > 80 && t.last() in ".!?")) blocks[i] = Block.Para(p, b.lines.first()).also { it.lines += b.lines.drop(1) }
                }
            }
            // figures: pictures that are not page-sized backgrounds or specks
            val figures = ArrayList<Pair<Int, Elem?>>()
            for ((i, dr) in recs[p].ops) {
                val b = dr.box ?: continue
                if (dr.glyphs.isNotEmpty()) continue
                val area = (b.right - b.left) * (b.bottom - b.top)
                val w = (b.right - b.left) * PageFrame(d.getPage(p)).displayedWidth; val h = (b.bottom - b.top) * heights[p]
                figures += i to (if (area >= 0.8f || w < 8f || h < 8f) null else Elem("Figure", p).also { it.box = b })
            }
            // in drawing order: each block or figure becomes an element (list items gather into one list)
            class Placed(val at: Int, val elem: Elem?, val block: Block?)
            val placed = (blocks.map { Placed(it.first, null, it) } + figures.map { Placed(it.first, it.second, null) }).sortedBy { it.at }
            var list: Elem? = null
            for (pl in placed) {
                val b = pl.block
                if (b == null) {
                    list = null
                    val fig = pl.elem
                    target[p to pl.at] = fig
                    if (fig != null) elems += fig
                    continue
                }
                if (b is Block.Running) { for (l in b.lines) for (o in l.ops) target[p to o] = null; continue }
                val e: Elem
                if (b is Block.Item) {
                    val l = list ?: Elem("L", p).also { list = it; elems += it }
                    val li = Elem("LI", p); val lb = Elem("LBody", p); li.kids += lb; l.kids += li
                    e = lb
                } else {
                    list = null
                    e = Elem(if (b is Block.Heading) "H" else "P", p); elems += e
                    if (b is Block.Heading) headings += e to b.size
                }
                for (l in b.lines) for (o in l.ops) target[p to o] = e
                e.box = boxOf(d, p, recs[p], b.lines.flatMap { it.ops })
            }
            // anything else that draws text (blank-only commands) or paints (lines, shading, form XObjects without text) is decoration
            for ((i, dr) in recs[p].ops) {
                if ((p to i) in target) continue
                val textOf = dr.glyphs.filter { it.ch.isNotBlank() }
                if (textOf.isEmpty()) target[p to i] = null
            }
        }
        // heading levels: bigger is higher; the first is H1 and no level is skipped
        val sizes = headings.map { Math.round(it.second * 2) / 2f }.distinct().sortedDescending()
        var prevLevel = 0
        for ((e, s) in headings) {
            val rank = sizes.indexOf(Math.round(s * 2) / 2f) + 1
            val level = minOf(rank, prevLevel + 1, 6).coerceAtLeast(1)
            e.type = "H$level"; prevLevel = level
        }
        return Plan(elems, target)
    }

    private fun op(name: String) = Operator.getOperator(name)

    /**
     * Rewrites one page's content so each command that [plan] assigned is inside marked content: an MCID for an element, or
     * /Artifact for decoration. Marked content never crosses BT/ET, q/Q (outside text) or marked content that was already there,
     * and nothing inside an existing /Artifact sequence is touched. Returns how many MCIDs were used.
     */
    fun rewrite(d: PDDocument, p: Int, plan: Plan): Int {
        val page = d.getPage(p)
        val tokens = PDFStreamParser(page).parse()
        val out = ArrayList<Any>(tokens.size + 64)
        val operands = ArrayList<Any>()
        var opIndex = -1
        var mcid = 0
        var open: Any? = null // the Elem, ARTIFACT, or null when nothing of Leaf's is open
        var inText = false
        val existing = ArrayList<Boolean>() // true for each open /Artifact sequence that was already in the file
        val artifact = Any()
        fun close() { if (open != null) { out += op("EMC"); open = null } }
        fun start(t: Any) {
            if (open === t) return
            close()
            if (t === artifact) { out += COSName.ARTIFACT; out += op("BMC") }
            else {
                val e = t as Elem
                val props = COSDictionary(); props.setInt(COSName.MCID, mcid)
                e.mcids += p to mcid; mcid++
                out += COSName.getPDFName(if (e.type.startsWith("H")) "H" else if (e.type == "LBody") "LBody" else e.type)
                out += props; out += op("BDC")
            }
            open = t
        }
        var pathFor: Any? = null
        for (t in tokens) {
            if (t !is Operator) { operands += t; continue }
            opIndex++
            val name = t.name
            val inArtifact = existing.any { it }
            fun emit() { out.addAll(operands); out += t; operands.clear() }
            when {
                name == "BT" -> { close(); inText = true; emit() }
                name == "ET" -> { close(); inText = false; emit() }
                name == "BMC" || name == "BDC" -> { close(); existing += (operands.firstOrNull() as? COSName)?.name == "Artifact"; emit() }
                name == "EMC" -> { close(); if (existing.isNotEmpty()) existing.removeAt(existing.size - 1); emit() }
                (name == "q" || name == "Q") && !inText -> { close(); emit() }
                inArtifact -> emit()
                name in PATH_BUILD || name == "W" || name == "W*" -> { if (pathFor == null) { pathFor = artifact; start(artifact) }; emit() }
                name in PATH_PAINT -> { if (pathFor == null) start(artifact); pathFor = null; emit() }
                name in SHOW || name == "Do" || name == "BI" || name == "sh" -> {
                    val key = p to opIndex
                    val e = if (key in plan.target) plan.target[key] else null
                    start(e ?: artifact); emit()
                }
                else -> emit()
            }
        }
        close()
        out.addAll(operands)
        val stream = PDStream(d)
        stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(out) }
        page.setContents(stream)
        return mcid
    }

    fun isTagged(d: PDDocument): Boolean {
        val root = d.documentCatalog.structureTreeRoot ?: return false
        val k = root.cosObject.getDictionaryObject(COSName.K)
        return k != null && !(k is COSArray && k.size() == 0)
    }

    /** See [leaf.pdf.PdfDocument.autoTag]. Returns how many elements were made. */
    fun tag(d: PDDocument, language: String): Int {
        require(language.isNotBlank() && language.length <= 20 && language.all { it.isLetterOrDigit() || it == '-' }) { "A language is written like en or en-GB." }
        require(!isTagged(d)) { "This file already has tags. Use the list of tags to change them instead." }
        val recs = (0 until d.numberOfPages).map { PageRecorder.of(d, it) }
        require(recs.any { r -> r.ops.values.any { dr -> dr.glyphs.any { it.ch.isNotBlank() } } }) { "This file has no text to tag (it is pictures of pages). Use Make scans searchable (OCR) first, then tag it." }
        for ((i, r) in recs.withIndex()) {
            val count = PDFStreamParser(d.getPage(i)).parse().count { it is Operator }
            require(count == r.operators) { "Leaf could not read the drawing on page ${i + 1} well enough to tag it." }
        }
        val plan = plan(d, recs)
        for (p in 0 until d.numberOfPages) rewrite(d, p, plan)
        StructWriter(d, recs).write(plan.elems, language)
        return plan.elems.size
    }
}

/** Writes the structure tree, parent tree, annotations' tags and the document-level settings PDF/UA asks for. */
internal class StructWriter(private val d: PDDocument, private val recs: List<PageRecorder>) {
    private val parentTree = HashMap<Int, COSBase>() // key to an element (annotations) or an array of elements by MCID (pages)
    private val pageArrays = HashMap<Int, COSArray>()
    /** Elements directly under Document, in order; and every element, for finding the one a link sits on. */
    private val made = ArrayList<Pair<PdfTagging.Elem, COSDictionary>>()
    private val every = ArrayList<Pair<PdfTagging.Elem, COSDictionary>>()

    private fun pageDict(p: Int) = d.getPage(p).cosObject

    private fun newElem(type: String, parent: COSDictionary): COSDictionary = COSDictionary().also {
        it.setName(COSName.TYPE, "StructElem"); it.setName(COSName.S, type); it.setItem(COSName.P, parent); it.setItem(COSName.K, COSArray())
    }

    private fun kids(e: COSDictionary) = e.getCOSArray(COSName.K) ?: COSArray().also { e.setItem(COSName.K, it) }

    /** Adds an MCID on page [p] to element [e], and the element to the page's parent-tree array. */
    fun addMcid(e: COSDictionary, p: Int, mcid: Int) {
        val pg = e.getDictionaryObject(COSName.PG) as? COSDictionary
        if (pg == null) { e.setItem(COSName.PG, pageDict(p)); kids(e).add(COSInteger.get(mcid.toLong())) }
        else if (pg === pageDict(p)) kids(e).add(COSInteger.get(mcid.toLong()))
        else kids(e).add(COSDictionary().also { it.setName(COSName.TYPE, "MCR"); it.setItem(COSName.PG, pageDict(p)); it.setInt(COSName.MCID, mcid) })
        val arr = pageArrays.getOrPut(p) { COSArray() }
        while (arr.size() <= mcid) arr.add(org.apache.pdfbox.cos.COSNull.NULL)
        arr.set(mcid, e)
    }

    fun write(elems: List<PdfTagging.Elem>, language: String) {
        val cat = d.documentCatalog
        val root = PDStructureTreeRoot()
        val doc = newElem("Document", root.cosObject)
        root.cosObject.setItem(COSName.K, COSArray().also { it.add(doc) })
        fun build(e: PdfTagging.Elem, parent: COSDictionary): COSDictionary {
            val x = newElem(e.type, parent)
            kids(parent).add(x)
            for ((p, m) in e.mcids) addMcid(x, p, m)
            for (k in e.kids) build(k, x)
            every += e to x
            return x
        }
        made.clear(); every.clear()
        for (e in elems) {
            // a list whose items got no text (nothing was drawn for them) is left out
            if (e.mcids.isEmpty() && e.kids.isEmpty()) continue
            made += e to build(e, doc)
        }
        // pages: StructParents and the reading-order tab setting
        for (p in 0 until d.numberOfPages) {
            val key = parentTree.size
            val page = d.getPage(p)
            page.structParents = key
            parentTree[key] = pageArrays[p] ?: COSArray()
            page.cosObject.setName(COSName.getPDFName("Tabs"), "S")
        }
        // annotations: links, form fields and notes are tagged with an object reference, near the text they sit on
        for (p in 0 until d.numberOfPages) {
            val page = d.getPage(p)
            for (a in page.annotations) tagAnnotation(a, p, doc)
        }
        root.cosObject.setItem(COSName.PARENT_TREE, COSDictionary().also { t ->
            t.setItem(COSName.NUMS, COSArray().also { nums -> for (k in parentTree.keys.sorted()) { nums.add(COSInteger.get(k.toLong())); nums.add(parentTree[k]) } })
        })
        root.cosObject.setInt(COSName.PARENT_TREE_NEXT_KEY, parentTree.size)
        cat.structureTreeRoot = root
        cat.markInfo = PDMarkInfo().also { it.isMarked = true }
        if (cat.language.isNullOrBlank()) cat.language = language
        PdfUaMeta.settle(d)
    }

    private fun tagAnnotation(a: PDAnnotation, p: Int, doc: COSDictionary) {
        if (a is PDAnnotationPopup || a.isHidden || a.subtype == "PrinterMark") return
        val type = when (a) { is PDAnnotationLink -> "Link"; is PDAnnotationWidget -> "Form"; else -> "Annot" }
        val rr = a.rectangle
        val at = PageFrame(d.getPage(p)).fractions(rr.lowerLeftX, rr.lowerLeftY, rr.upperRightX, rr.upperRightY)
        if (a.contents.isNullOrBlank()) a.contents = when (a) {
            is PDAnnotationLink -> {
                val words = PdfTagging.wordsIn(d, p, recs[p], at).take(120)
                val uri = (a.action as? org.apache.pdfbox.pdmodel.interactive.action.PDActionURI)?.uri
                when { words.isNotBlank() && uri != null -> "$words (link to $uri)"; words.isNotBlank() -> "$words (link)"; uri != null -> "Link to $uri"; else -> "Link to another place in this document" }
            }
            is PDAnnotationWidget -> null
            else -> "Note"
        }
        // a link or note goes inside the paragraph or heading it sits on; otherwise after the last part of its page
        val cx = (at.left + at.right) / 2; val cy = (at.top + at.bottom) / 2
        val home = every.firstOrNull { (el, _) -> el.page == p && el.box?.let { b -> cx in b.left..b.right && cy in b.top..b.bottom } == true }?.second
        val parent = home ?: doc
        val e = newElem(type, parent)
        if (home != null) kids(home).add(e)
        else {
            val last = made.lastOrNull { it.first.page == p }?.second
            val k = kids(doc); var i = -1
            if (last != null) for (j in 0 until k.size()) if (TagText.deref(k.get(j)) === last) i = j
            if (i >= 0) k.add(i + 1, e) else k.add(e)
            if (last != null) made.add(made.indexOfFirst { it.second === last } + 1, PdfTagging.Elem(type, p) to e)
        }
        e.setItem(COSName.PG, d.getPage(p).cosObject)
        kids(e).add(COSDictionary().also { it.setName(COSName.TYPE, "OBJR"); it.setItem(COSName.OBJ, a.cosObject); it.setItem(COSName.PG, d.getPage(p).cosObject) })
        val key = parentTree.size // pages take the first keys, so annotations follow them
        a.structParent = key
        parentTree[key] = e
    }
}
