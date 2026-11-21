package leaf.pdf.jvm

import leaf.pdf.PageRect
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSInteger
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.cos.COSObject
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement

/** The content of a structure element: (page, MCID) pairs, in order, from its kids and its kids' kids. */
internal object TagText {
    fun deref(b: COSBase?): COSBase? = if (b is COSObject) b.`object` else b

    fun pageIndex(d: PDDocument, pg: COSBase?): Int? {
        val dict = deref(pg) as? COSDictionary ?: return null
        val i = d.pages.indexOf(org.apache.pdfbox.pdmodel.PDPage(dict))
        return i.takeIf { it >= 0 }
    }

    /** The MCIDs directly inside [e] (not inside its child elements). */
    fun ownMcids(d: PDDocument, e: COSDictionary): List<Pair<Int, Int>> {
        val pg = pageIndex(d, e.getItem(COSName.PG))
        val out = ArrayList<Pair<Int, Int>>()
        fun one(k: COSBase?) {
            when (val x = deref(k)) {
                is COSInteger -> if (pg != null) out += pg to x.intValue()
                is COSDictionary -> if (x.getNameAsString(COSName.TYPE) == "MCR") {
                    val p = pageIndex(d, x.getItem(COSName.PG)) ?: pg
                    val m = x.getInt(COSName.MCID, -1)
                    if (p != null && m >= 0) out += p to m
                }
                else -> {}
            }
        }
        when (val k = deref(e.getItem(COSName.K))) { is COSArray -> for (i in 0 until k.size()) one(k.get(i)); null -> {}; else -> one(k) }
        return out
    }

    /** Child structure elements of [e], in order. */
    fun kidElems(e: COSDictionary): List<COSDictionary> {
        val out = ArrayList<COSDictionary>()
        fun one(k: COSBase?) { val x = deref(k); if (x is COSDictionary && (x.getNameAsString(COSName.TYPE) == "StructElem" || (x.containsKey(COSName.S) && x.getNameAsString(COSName.TYPE) == null))) out += x }
        when (val k = deref(e.getItem(COSName.K))) { is COSArray -> for (i in 0 until k.size()) one(k.get(i)); null -> {}; else -> one(k) }
        return out
    }

    fun allMcids(d: PDDocument, e: COSDictionary): List<Pair<Int, Int>> = ownMcids(d, e) + kidElems(e).flatMap { allMcids(d, it) }

    /** Recorders per page, made once per read. */
    class Pages(private val d: PDDocument) {
        private val recs = HashMap<Int, PageRecorder>()
        fun of(p: Int): PageRecorder = recs.getOrPut(p) { PageRecorder.of(d, p) }
    }

    fun text(pages: Pages, mcids: List<Pair<Int, Int>>): String =
        mcids.joinToString(" ") { (p, m) -> pages.of(p).marked[m]?.glyphs?.joinToString("") { it.ch }?.trim() ?: "" }.replace(Regex("\\s+"), " ").trim()

    fun box(d: PDDocument, pages: Pages, mcids: List<Pair<Int, Int>>): Pair<Int, PageRect>? {
        val p = mcids.firstOrNull()?.first ?: return null
        val f = PageFrame(d.getPage(p)); val w = f.displayedWidth; val h = f.displayedHeight
        var l = 1f; var t = 1f; var r = 0f; var b = 0f; var any = false
        for ((pg, m) in mcids) {
            if (pg != p) continue
            val dr = pages.of(p).marked[m] ?: continue
            for (g in dr.glyphs) { if (g.ch.isBlank()) continue; any = true; l = minOf(l, g.x / w); r = maxOf(r, (g.x + g.w) / w); t = minOf(t, (g.y - g.h) / h); b = maxOf(b, g.y / h) }
            dr.box?.let { any = true; l = minOf(l, it.left); t = minOf(t, it.top); r = maxOf(r, it.right); b = maxOf(b, it.bottom) }
        }
        return if (any) p to PageRect(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f)) else null
    }

    fun of(d: PDDocument, e: PDStructureElement): String = text(Pages(d), allMcids(d, e.cosObject))
}

/** F072: reads and changes a file's tags. See [leaf.pdf.PdfDocument.tags] and [leaf.pdf.PdfDocument.editTags]. */
internal object TagEditor {
    private val ALT = COSName.getPDFName("Alt")
    private val LANG = COSName.getPDFName("Lang")
    private fun deref(b: COSBase?) = TagText.deref(b)

    private fun rootDict(d: PDDocument): COSDictionary? = d.documentCatalog.structureTreeRoot?.cosObject

    /** The elements at the top of the tree (usually one Document). */
    private fun top(d: PDDocument): List<COSDictionary> = rootDict(d)?.let { TagText.kidElems(it) } ?: emptyList()

    private fun find(d: PDDocument, id: String): COSDictionary {
        val path = id.split('.').map { it.toIntOrNull() ?: throw IllegalArgumentException("That tag is not in the file any more.") }
        var list = top(d); var e: COSDictionary? = null
        for (i in path) { e = list.getOrNull(i) ?: throw IllegalArgumentException("That tag is not in the file any more. Look at the list again."); list = TagText.kidElems(e) }
        return e ?: throw IllegalArgumentException("That tag is not in the file any more.")
    }

    private fun type(e: COSDictionary) = e.getNameAsString(COSName.S) ?: "?"

    private fun objr(d: PDDocument, e: COSDictionary): Pair<Int, org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation>? {
        val k = deref(e.getItem(COSName.K))
        val list = if (k is COSArray) (0 until k.size()).map { deref(k.get(it)) } else listOf(k)
        val o = list.filterIsInstance<COSDictionary>().firstOrNull { it.getNameAsString(COSName.TYPE) == "OBJR" } ?: return null
        val a = deref(o.getItem(COSName.OBJ)) as? COSDictionary ?: return null
        val p = TagText.pageIndex(d, o.getItem(COSName.PG) ?: e.getItem(COSName.PG)) ?: return null
        return p to org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation.createAnnotation(a)
    }

    fun list(d: PDDocument): List<leaf.pdf.TagNode> {
        val out = ArrayList<leaf.pdf.TagNode>()
        val pages = TagText.Pages(d)
        fun walk(e: COSDictionary, id: String, depth: Int) {
            val kids = TagText.kidElems(e)
            val mc = TagText.allMcids(d, e)
            var text = TagText.text(pages, mc)
            var at = TagText.box(d, pages, mc)
            objr(d, e)?.let { (p, a) ->
                if (text.isBlank()) text = a.contents ?: ""
                if (at == null) { val r = a.rectangle; at = p to PageFrame(d.getPage(p)).fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY) }
            }
            out += leaf.pdf.TagNode(id, depth, type(e), if (text.length > 160) text.take(157) + "..." else text, at?.first, at?.second, e.getString(ALT), e.getString(LANG), kids.isNotEmpty())
            kids.forEachIndexed { i, k -> walk(k, "$id.$i", depth + 1) }
        }
        top(d).forEachIndexed { i, e -> walk(e, "$i", 0) }
        return out
    }

    // ---- parent tree ----
    private fun parentArray(d: PDDocument, p: Int): COSArray? {
        val key = d.getPage(p).cosObject.getInt(COSName.STRUCT_PARENTS, -1).takeIf { it >= 0 } ?: return null
        fun look(n: COSDictionary?): COSArray? {
            if (n == null) return null
            (n.getDictionaryObject(COSName.NUMS) as? COSArray)?.let { nums -> var i = 0; while (i + 1 < nums.size()) { if ((deref(nums.get(i)) as? COSNumber)?.intValue() == key) return deref(nums.get(i + 1)) as? COSArray; i += 2 } }
            (n.getDictionaryObject(COSName.KIDS) as? COSArray)?.let { kids -> for (i in 0 until kids.size()) look(deref(kids.get(i)) as? COSDictionary)?.let { return it } }
            return null
        }
        return look(rootDict(d)?.getDictionaryObject(COSName.PARENT_TREE) as? COSDictionary)
    }
    private fun setParent(d: PDDocument, p: Int, mcid: Int, e: COSDictionary?) {
        val arr = parentArray(d, p) ?: return
        while (arr.size() <= mcid) arr.add(org.apache.pdfbox.cos.COSNull.NULL)
        arr.set(mcid, e ?: org.apache.pdfbox.cos.COSNull.NULL)
    }

    // ---- tree helpers ----
    private fun kArray(e: COSDictionary): COSArray {
        val k = e.getItem(COSName.K)
        val x = deref(k)
        if (x is COSArray) return x
        return COSArray().also { if (k != null) it.add(k); e.setItem(COSName.K, it) }
    }
    private fun indexIn(parent: COSDictionary, e: COSDictionary): Int { val k = kArray(parent); for (i in 0 until k.size()) if (deref(k.get(i)) === e) return i; return -1 }
    private fun parentOf(e: COSDictionary) = deref(e.getItem(COSName.P)) as? COSDictionary ?: throw IllegalArgumentException("That tag has no place in the tree.")
    private fun remove(e: COSDictionary) { val p = parentOf(e); val i = indexIn(p, e); if (i >= 0) kArray(p).remove(i) }
    private fun removeIfEmpty(start: COSDictionary) {
        var e: COSDictionary? = start
        while (e != null && type(e) != "Document" && e.getNameAsString(COSName.TYPE) != "StructTreeRoot" && kArray(e).size() == 0) { val p = deref(e.getItem(COSName.P)) as? COSDictionary; remove(e); e = p }
    }
    private fun newElem(type: String, parent: COSDictionary) = COSDictionary().also { it.setName(COSName.TYPE, "StructElem"); it.setName(COSName.S, type); it.setItem(COSName.P, parent); it.setItem(COSName.K, COSArray()) }
    private fun addMcid(d: PDDocument, e: COSDictionary, p: Int, m: Int) {
        val pg = deref(e.getItem(COSName.PG)) as? COSDictionary
        val page = d.getPage(p).cosObject
        if (pg == null) { e.setItem(COSName.PG, page); kArray(e).add(COSInteger.get(m.toLong())) }
        else if (pg === page) kArray(e).add(COSInteger.get(m.toLong()))
        else kArray(e).add(COSDictionary().also { it.setName(COSName.TYPE, "MCR"); it.setItem(COSName.PG, page); it.setInt(COSName.MCID, m) })
        setParent(d, p, m, e)
    }
    /** Takes MCID [m] of page [p] out of the element's own kids. */
    private fun dropMcid(d: PDDocument, e: COSDictionary, p: Int, m: Int) {
        val pg = TagText.pageIndex(d, e.getItem(COSName.PG)); val k = kArray(e)
        for (i in k.size() - 1 downTo 0) {
            val x = deref(k.get(i))
            val hit = when (x) {
                is COSInteger -> pg == p && x.intValue() == m
                is COSDictionary -> x.getNameAsString(COSName.TYPE) == "MCR" && x.getInt(COSName.MCID, -1) == m && (TagText.pageIndex(d, x.getItem(COSName.PG)) ?: pg) == p
                else -> false
            }
            if (hit) k.remove(i)
        }
    }
    private fun leafOnly(d: PDDocument, e: COSDictionary, what: String) {
        require(TagText.kidElems(e).isEmpty()) { "A ${leaf.pdf.tagLabel(type(e)).lowercase()} has other tags inside it, so it cannot $what. Choose one of the parts inside it." }
        require(objr(d, e) == null) { "Links, form fields and notes keep their own tag, so they cannot $what." }
    }

    fun apply(d: PDDocument, edit: leaf.pdf.TagEdit) {
        require(rootDict(d) != null) { "This file has no tags yet. Tag it first." }
        when (edit) {
            is leaf.pdf.TagEdit.Retype -> {
                require(edit.type in leaf.pdf.TAG_TYPES) { "Leaf cannot use that kind of tag." }
                val e = find(d, edit.id); leafOnly(d, e, "change kind")
                e.setName(COSName.S, edit.type)
            }
            is leaf.pdf.TagEdit.Move -> {
                val e = find(d, edit.id); val p = parentOf(e); val k = kArray(p); val i = indexIn(p, e)
                val sibs = (0 until k.size()).filter { idx -> deref(k.get(idx)).let { x -> x is COSDictionary && x.getNameAsString(COSName.TYPE) != "OBJR" && x.getNameAsString(COSName.TYPE) != "MCR" } }
                val at = sibs.indexOf(i); val to = if (edit.up) at - 1 else at + 1
                require(to in sibs.indices) { if (edit.up) "It is already the first part here." else "It is already the last part here." }
                val j = sibs[to]; val a = k.get(i); k.set(i, k.get(j)); k.set(j, a)
            }
            is leaf.pdf.TagEdit.JoinNext -> {
                val e = find(d, edit.id); leafOnly(d, e, "be joined")
                val p = parentOf(e); val sibs = TagText.kidElems(p)
                val next = sibs.getOrNull(sibs.indexOf(e) + 1) ?: throw IllegalArgumentException("There is no part after it to join with.")
                leafOnly(d, next, "be joined")
                for ((pg, m) in TagText.ownMcids(d, next)) addMcid(d, e, pg, m)
                remove(next)
            }
            is leaf.pdf.TagEdit.Split -> {
                val e = find(d, edit.id); leafOnly(d, e, "be split")
                val mc = TagText.ownMcids(d, e)
                require(mc.size >= 2) { "It is drawn in one piece, so Leaf cannot split it further." }
                val p = parentOf(e); var at = indexIn(p, e)
                for ((pg, m) in mc.drop(1)) {
                    dropMcid(d, e, pg, m)
                    val n = newElem(type(e), p); e.getItem(LANG)?.let { n.setItem(LANG, it) }
                    kArray(p).add(++at, n); addMcid(d, n, pg, m)
                }
            }
            is leaf.pdf.TagEdit.Describe -> { val e = find(d, edit.id); if (edit.text.isBlank()) e.removeItem(ALT) else e.setString(ALT, edit.text.trim().take(2000)) }
            is leaf.pdf.TagEdit.Language -> {
                val e = find(d, edit.id); val l = edit.language.trim()
                require(l.isEmpty() || (l.length <= 20 && l.all { it.isLetterOrDigit() || it == '-' })) { "A language is written like en or fr-CA." }
                if (l.isEmpty()) e.removeItem(LANG) else e.setString(LANG, l)
            }
            is leaf.pdf.TagEdit.Decoration -> {
                val e = find(d, edit.id); leafOnly(d, e, "be made decoration")
                val mc = TagText.ownMcids(d, e)
                for ((p, ms) in mc.groupBy({ it.first }, { it.second })) { toArtifact(d, p, ms.toSet()); for (m in ms) setParent(d, p, m, null) }
                val parent = parentOf(e); remove(e); removeIfEmpty(parent)
            }
            is leaf.pdf.TagEdit.Table -> table(d, edit)
        }
    }

    /** Turns marked content with these MCIDs on page [p] into /Artifact. */
    private fun toArtifact(d: PDDocument, p: Int, mcids: Set<Int>) {
        val page = d.getPage(p)
        val tokens = org.apache.pdfbox.pdfparser.PDFStreamParser(page).parse()
        var changed = false
        for (i in tokens.indices) {
            val t = tokens[i]
            if (t is org.apache.pdfbox.contentstream.operator.Operator && t.name == "BDC" && i >= 2) {
                val props = tokens[i - 1] as? COSDictionary ?: continue
                if (props.getInt(COSName.MCID, -1) in mcids) { tokens[i - 2] = COSName.ARTIFACT; tokens[i - 1] = COSDictionary(); changed = true }
            }
        }
        if (!changed) return
        val s = org.apache.pdfbox.pdmodel.common.PDStream(d)
        s.createOutputStream(COSName.FLATE_DECODE).use { org.apache.pdfbox.pdfwriter.ContentStreamWriter(it).writeTokens(tokens) }
        page.setContents(s)
    }

    private fun table(d: PDDocument, t: leaf.pdf.TagEdit.Table) {
        require(t.page in 0 until d.numberOfPages) { "That page is not in this file." }
        require(t.rows.size <= 200 && t.columns.size <= 50) { "That is too many rows or columns." }
        val pages = TagText.Pages(d); val rec = pages.of(t.page)
        val f = PageFrame(d.getPage(t.page)); val w = f.displayedWidth; val h = f.displayedHeight
        fun centre(m: Int): Pair<Float, Float>? {
            val dr = rec.marked[m] ?: return null
            val g = dr.glyphs.filter { it.ch.isNotBlank() }
            if (g.isNotEmpty()) return (g.minOf { it.x } + g.maxOf { it.x + it.w }) / 2 / w to (g.minOf { it.y - it.h } + g.maxOf { it.y }) / 2 / h
            return dr.box?.let { (it.left + it.right) / 2 to (it.top + it.bottom) / 2 }
        }
        val a = t.area
        val taken = ArrayList<Triple<COSDictionary, Int, Pair<Float, Float>>>() // element, MCID, centre
        fun walk(e: COSDictionary) {
            val kids = TagText.kidElems(e)
            if (kids.isEmpty() && objr(d, e) == null) for ((p, m) in TagText.ownMcids(d, e)) if (p == t.page) centre(m)?.let { c -> if (c.first in a.left..a.right && c.second in a.top..a.bottom) taken += Triple(e, m, c) }
            kids.forEach { walk(it) }
        }
        top(d).forEach { walk(it) }
        require(taken.isNotEmpty()) { "There is no tagged text inside that box. Draw the box over the words of the table." }
        val docElem = top(d).firstOrNull { type(it) == "Document" } ?: top(d).first()
        fun topAncestor(e: COSDictionary): COSDictionary { var x = e; while (true) { val p = deref(x.getItem(COSName.P)) as? COSDictionary ?: return x; if (p === docElem) return x; x = p } }
        val anchor = topAncestor(taken.first().first)
        var at = indexIn(docElem, anchor)
        for ((e, m, _) in taken) dropMcid(d, e, t.page, m)
        for (e in taken.map { it.first }.distinct()) removeIfEmpty(e)
        val kept = indexIn(docElem, anchor)
        at = if (kept >= 0) kept else at.coerceIn(0, kArray(docElem).size())
        val table = newElem("Table", docElem)
        kArray(docElem).add(at, table)
        val rows = t.rows.sorted(); val cols = t.columns.sorted()
        val cells = Array(rows.size + 1) { Array(cols.size + 1) { ArrayList<Int>() } }
        for ((_, m, c) in taken) cells[rows.count { it < c.second }][cols.count { it < c.first }] += m
        for (r in cells.indices) {
            val tr = newElem("TR", table); kArray(table).add(tr)
            for (c in cells[r].indices) {
                val header = r < t.headerRows || c < t.headerColumns
                val cell = newElem(if (header) "TH" else "TD", tr); kArray(tr).add(cell)
                if (header) cell.setItem(COSName.A, COSDictionary().also { it.setName(COSName.O, "Table"); it.setName(COSName.getPDFName("Scope"), if (r < t.headerRows) "Column" else "Row") })
                for (m in cells[r][c]) addMcid(d, cell, t.page, m)
            }
        }
    }

    fun grid(d: PDDocument, page: Int, area: PageRect): leaf.pdf.TableGrid {
        require(page in 0 until d.numberOfPages) { "That page is not in this file." }
        val rec = PageRecorder.of(d, page); val f = PageFrame(d.getPage(page)); val w = f.displayedWidth; val h = f.displayedHeight
        class G(val l: Float, val t: Float, val r: Float, val b: Float)
        val gl = rec.ops.values.flatMap { it.glyphs }.filter { it.ch.isNotBlank() }.map { G(it.x / w, (it.y - it.h) / h, (it.x + it.w) / w, it.y / h) }
            .filter { (it.l + it.r) / 2 in area.left..area.right && (it.t + it.b) / 2 in area.top..area.bottom }
        if (gl.isEmpty()) return leaf.pdf.TableGrid(emptyList(), emptyList())
        // columns: upright gaps at least 8 points wide that no word crosses
        val steps = ((area.right - area.left) * w).toInt().coerceIn(1, 4000)
        val covered = BooleanArray(steps)
        for (g in gl) { val a = ((g.l - area.left) * w).toInt().coerceIn(0, steps - 1); val b = ((g.r - area.left) * w).toInt().coerceIn(0, steps - 1); for (i in a..b) covered[i] = true }
        val first = covered.indexOfFirst { it }; val last = covered.indexOfLast { it }
        val cols = ArrayList<Float>(); var i = first
        while (i in first..last) {
            if (!covered[i]) { val s = i; while (i <= last && !covered[i]) i++; if (i - s >= 8) cols += area.left + (s + i) / 2f / w } else i++
        }
        // rows: each new line in the first column starts a row (a cell that wraps onto a second line stays one row);
        // the edge sits halfway between the lowest word above and the top of the new row
        val firstCol = gl.filter { (it.l + it.r) / 2 < (cols.firstOrNull() ?: area.right) }
        val lines = ArrayList<MutableList<G>>()
        for (g in firstCol.sortedBy { it.b }) { val cur = lines.lastOrNull(); if (cur != null && g.b - cur.maxOf { it.b } <= (g.b - g.t) * 0.6f) cur += g else lines += mutableListOf(g) }
        val rows = lines.drop(1).map { line ->
            val top = line.minOf { it.t }
            val above = gl.filter { (it.t + it.b) / 2 < top }.maxOfOrNull { it.b } ?: top
            (above + top) / 2
        }
        return leaf.pdf.TableGrid(rows, cols)
    }
}
