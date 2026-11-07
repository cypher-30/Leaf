package leaf.pdf.jvm

import leaf.pdf.PageRect
import leaf.pdf.PdfView
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSFloat
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.cos.COSString
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType3Font
import java.io.ByteArrayInputStream

/** A 2D transform in PDF's row-vector convention ([then] applies this first, then the other). Private twin of the one in TextRuns. */
private class Mx(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
    fun then(o: Mx) = Mx(a * o.a + b * o.c, a * o.b + b * o.d, c * o.a + d * o.c, c * o.b + d * o.d, e * o.a + f * o.c + o.e, e * o.b + f * o.d + o.f)
    companion object {
        val I = Mx(1f, 0f, 0f, 1f, 0f, 0f)
        fun move(x: Float, y: Float) = Mx(1f, 0f, 0f, 1f, x, y)
    }
}

/**
 * Erase text and whiteout.
 *
 * **Erase text** cuts the letters whose middle lies inside a box out of the page's own text. Each cut letter is replaced by a gap of exactly the
 * width it had (a number inside a TJ array, which includes letter and word spacing), so the rest of the line stays where it was. Text that is
 * part of a picture, drawn by a form or Type 3 font, or written top to bottom is not touched.
 *
 * **Whiteout** paints a filled box over the page. The words under it stay in the file (Redact is the tool that removes them).
 */
internal object PdfErase {
    const val NOTHING = "Leaf found no words of the page's own text under that box. If you can see words there they may be part of a picture, or drawn in a way Leaf cannot erase yet. Whiteout will cover them, or Redact will remove them for good."
    private val ARTIFACT = COSName.getPDFName("Artifact")
    private val LEAF = COSName.getPDFName("Leaf")

    private class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        fun has(x: Float, y: Float) = x in x0..x1 && y in y0..y1
    }

    /** The box as page units in the file's own (unturned) frame. */
    private fun boxOf(page: PDPage, rect: PageRect): Box {
        val f = PageFrame(page)
        val a = f.point(rect.left, rect.top); val b = f.point(rect.right, rect.bottom)
        return Box(minOf(a.first, b.first), minOf(a.second, b.second), maxOf(a.first, b.first), maxOf(a.second, b.second))
    }

    private fun checkRect(d: PDDocument, index: Int, rect: PageRect) {
        require(index in 0 until d.numberOfPages) { "Page ${index + 1} does not exist." }
        require(rect.right - rect.left > 0.002f && rect.bottom - rect.top > 0.002f) { "That box is too small. Drag a bigger one over the words." }
    }

    /** A text state that goes with q and Q. */
    private class State(var ctm: Mx, var font: PDFont?, var fs: Float, var tc: Float, var tw: Float, var tz: Float, var tl: Float, var rise: Float) {
        fun copy() = State(ctm, font, fs, tc, tw, tz, tl, rise)
    }

    /**
     * Cuts the letters under [rect] (fractions of the shown page) out of page [index]. Returns the words that were taken out, in reading order.
     * Throws with a plain sentence when there was nothing to cut (nothing is changed then).
     */
    fun eraseText(d: PDDocument, index: Int, rect: PageRect): String {
        checkRect(d, index, rect)
        val page = d.getPage(index)
        val box = boxOf(page, rect)
        val tokens: List<Any> = try { PDFStreamParser(page).parse() } catch (e: Exception) { throw IllegalArgumentException(NOTHING) }
        val taken = StringBuilder()
        val out = ArrayList<Any>(tokens.size + 16)

        var st = State(Mx.I, null, 0f, 0f, 0f, 1f, 0f, 0f)
        val stack = ArrayDeque<State>()
        var tm = Mx.I; var tlm = Mx.I
        val fonts = HashMap<COSName, PDFont?>()
        val operands = ArrayList<COSBase>()
        var operandStart = 0
        var cut = false
        val tj = Operator.getOperator("TJ")

        fun nextLine() { tlm = Mx.move(0f, -st.tl).then(tlm); tm = tlm }
        fun trm() = Mx(st.fs * st.tz, 0f, 0f, st.fs, 0f, st.rise).then(tm).then(st.ctm)
        fun num(b: COSBase?): Float = (b as? COSNumber)?.floatValue() ?: 0f

        /** Handles one text-show operator whose tokens are [from]..[at] (operands, then the operator). Returns the replacement tokens or null to keep it. */
        fun show(op: Operator, from: Int, at: Int): List<Any>? {
            val elems: List<COSBase> = when (op.name) {
                "Tj" -> operands.takeLast(1)
                "TJ" -> (operands.lastOrNull() as? COSArray)?.toList().orEmpty()
                "'" -> { nextLine(); operands.takeLast(1) }
                else -> {
                    if (operands.size >= 3) { st.tw = num(operands[0]); st.tc = num(operands[1]) }
                    nextLine(); operands.takeLast(1)
                }
            }
            val f = st.font
            val canCut = f != null && f !is PDType3Font && !f.isVertical && st.fs * st.tz != 0f
            val pieces = ArrayList<COSBase>()
            var kept = java.io.ByteArrayOutputStream()
            var any = false
            val said = StringBuilder()
            fun flush() { if (kept.size() > 0) { pieces += COSString(kept.toByteArray()); kept = java.io.ByteArrayOutputStream() } }
            fun gap(v: Float) {
                val last = pieces.lastOrNull()
                if (kept.size() == 0 && last is COSNumber) pieces[pieces.size - 1] = COSFloat(last.floatValue() + v) else { flush(); pieces += COSFloat(v) }
            }
            for (el in elems) {
                if (el is COSString) {
                    if (f == null) { pieces += el; continue }
                    val bytes = el.bytes
                    val ins = ByteArrayInputStream(bytes)
                    while (ins.available() > 0) {
                        val before = ins.available(); val startAt = bytes.size - before
                        val code = try { f.readCode(ins) } catch (e: Exception) { kept.write(bytes, startAt, before); break }
                        val used = before - ins.available()
                        val single = used == 1
                        val w = try { f.getWidth(code) / 1000f } catch (e: Exception) { 0.5f }
                        val adv = (w * st.fs + st.tc + (if (single && code == 32) st.tw else 0f)) * st.tz
                        val from0 = trm()
                        val tmAfter = Mx.move(adv, 0f).then(tm)
                        val to0 = Mx(st.fs * st.tz, 0f, 0f, st.fs, 0f, st.rise).then(tmAfter).then(st.ctm)
                        // the middle of the letter, a little above its baseline (up is the second row of the text matrix)
                        val cx = (from0.e + to0.e) / 2f + 0.3f * from0.c; val cy = (from0.f + to0.f) / 2f + 0.3f * from0.d
                        if (canCut && box.has(cx, cy)) {
                            any = true
                            val u = try { f.toUnicode(code) } catch (e: Exception) { null }
                            if (u != null) said.append(u)
                            gap(-adv * 1000f / (st.fs * st.tz))
                        } else kept.write(bytes, startAt, used)
                        tm = tmAfter
                    }
                } else if (el is COSNumber) {
                    flush(); pieces += el
                    tm = Mx.move(-el.floatValue() / 1000f * st.fs * st.tz, 0f).then(tm)
                }
            }
            flush()
            if (!any) return null
            cut = true
            val s = said.toString()
            if (taken.isNotEmpty() && s.isNotEmpty() && !taken.endsWith(" ")) taken.append(' ')
            taken.append(s)
            val arr = COSArray().also { a -> pieces.forEach { a.add(it) } }
            return when (op.name) {
                "'" -> listOf(Operator.getOperator("T*"), arr, tj)
                "\"" -> listOf(tokens[from], Operator.getOperator("Tw"), tokens[from + 1], Operator.getOperator("Tc"), Operator.getOperator("T*"), arr, tj)
                else -> listOf(arr, tj)
            }
        }

        // tokens that belong to a replaced show are skipped; tokens are copied through otherwise
        var skipTo = -1
        val replacement = HashMap<Int, List<Any>>() // first token index of a show -> its replacement
        var i = 0
        val firstOf = HashMap<Int, Int>() // operator index -> operand start
        for ((n, t) in tokens.withIndex()) {
            if (t !is Operator) { if (operands.isEmpty()) operandStart = n; (t as? COSBase)?.let { operands += it }; continue }
            when (t.name) {
                "q" -> stack.addLast(st.copy())
                "Q" -> if (stack.isNotEmpty()) st = stack.removeLast()
                "cm" -> if (operands.size >= 6) st.ctm = Mx(num(operands[0]), num(operands[1]), num(operands[2]), num(operands[3]), num(operands[4]), num(operands[5])).then(st.ctm)
                "BT" -> { tm = Mx.I; tlm = Mx.I }
                "Tf" -> if (operands.size >= 2) {
                    val name = operands[0] as? COSName; st.fs = num(operands[1])
                    st.font = name?.let { nm -> fonts.getOrPut(nm) { try { page.resources?.getFont(nm) } catch (e: Exception) { null } } }
                }
                "Tc" -> st.tc = num(operands.lastOrNull())
                "Tw" -> st.tw = num(operands.lastOrNull())
                "Tz" -> st.tz = num(operands.lastOrNull()) / 100f
                "TL" -> st.tl = num(operands.lastOrNull())
                "Ts" -> st.rise = num(operands.lastOrNull())
                "Td" -> if (operands.size >= 2) { tlm = Mx.move(num(operands[0]), num(operands[1])).then(tlm); tm = tlm }
                "TD" -> if (operands.size >= 2) { st.tl = -num(operands[1]); tlm = Mx.move(num(operands[0]), num(operands[1])).then(tlm); tm = tlm }
                "Tm" -> if (operands.size >= 6) { tlm = Mx(num(operands[0]), num(operands[1]), num(operands[2]), num(operands[3]), num(operands[4]), num(operands[5])); tm = tlm }
                "T*" -> nextLine()
                "Tj", "TJ", "'", "\"" -> if (operands.isNotEmpty()) show(t, operandStart, n)?.let { replacement[operandStart] = it; firstOf[n] = operandStart }
            }
            operands.clear()
        }
        if (!cut) throw IllegalArgumentException(NOTHING)
        // write the page again with each replaced show swapped in
        val lastOf = firstOf.entries.associate { (opIdx, start) -> start to opIdx }
        while (i < tokens.size) {
            val r = replacement[i]
            if (r != null) { out.addAll(r); i = lastOf.getValue(i) + 1 } else { out += tokens[i]; i++ }
        }
        val stream = PDStream(d)
        stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(out) }
        page.setContents(stream)
        return taken.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** The paper colour under [rect] on page [index] as 0xRRGGBB: the most common colour in that part of the page as it is drawn. White when it cannot be told. */
    fun paperColour(view: PdfView, index: Int, rect: PageRect): Int {
        val bmp = try { view.render(index, 600) } catch (e: Exception) { return 0xFFFFFF }
        val w = bmp.width; val h = bmp.height
        if (w < 4 || h < 4) return 0xFFFFFF
        val x0 = (rect.left * w).toInt().coerceIn(0, w - 1); val x1 = (rect.right * w).toInt().coerceIn(x0 + 1, w)
        val y0 = (rect.top * h).toInt().coerceIn(0, h - 1); val y1 = (rect.bottom * h).toInt().coerceIn(y0 + 1, h)
        val seen = HashMap<Int, Int>()
        for (y in y0 until y1) for (x in x0 until x1) {
            val o = (y * w + x) * 4
            val r = bmp.bgra[o].toInt() and 255; val g = bmp.bgra[o + 1].toInt() and 255; val b = bmp.bgra[o + 2].toInt() and 255 // R,G,B,A in memory (the property is still called bgra)
            // 16 levels per channel so a tinted scan's noise still counts as one colour
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            seen.merge(key, 1, Int::plus)
        }
        val best = seen.maxByOrNull { it.value }?.key ?: return 0xFFFFFF
        fun up(v: Int) = (v shl 4) or 8 // the middle of the level
        val r = up((best shr 8) and 15); val g = up((best shr 4) and 15); val b = up(best and 15)
        // pure paper stays pure: a level-15 white should come out as white
        return if (r >= 248 && g >= 248 && b >= 248) 0xFFFFFF else (r shl 16) or (g shl 8) or b
    }

    /** Paints a filled box of [colour] over [rect] on page [index], on top of everything. The words under it stay in the file. */
    fun whiteout(d: PDDocument, index: Int, rect: PageRect, colour: Int) {
        checkRect(d, index, rect)
        val page = d.getPage(index)
        val box = boxOf(page, rect)
        PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { c ->
            val dict = COSDictionary().apply { setName(COSName.TYPE, "Layout"); setString(LEAF, "whiteout") }
            c.saveGraphicsState()
            c.beginMarkedContent(ARTIFACT, PDPropertyList.create(dict))
            c.setNonStrokingColor(((colour shr 16) and 255) / 255f, ((colour shr 8) and 255) / 255f, (colour and 255) / 255f)
            c.addRect(box.x0, box.y0, box.x1 - box.x0, box.y1 - box.y0)
            c.fill()
            c.endMarkedContent()
            c.restoreGraphicsState()
        }
    }
}
