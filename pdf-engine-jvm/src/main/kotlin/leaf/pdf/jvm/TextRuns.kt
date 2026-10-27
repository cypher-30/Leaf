package leaf.pdf.jvm

import leaf.pdf.TextAlign
import leaf.pdf.TextEditCheck
import leaf.pdf.TextEditKind
import leaf.pdf.TextRun
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.cos.COSString
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDType3Font
import org.apache.pdfbox.pdmodel.font.PDVectorFont
import java.io.ByteArrayInputStream
import kotlin.math.abs

/** A 2D transform in PDF's row-vector convention: [then] applies this first, then the other. */
private class Aff(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
    fun then(o: Aff) = Aff(a * o.a + b * o.c, a * o.b + b * o.d, c * o.a + d * o.c, c * o.b + d * o.d, e * o.a + f * o.c + o.e, e * o.b + f * o.d + o.f)
    companion object {
        val I = Aff(1f, 0f, 0f, 1f, 0f, 0f)
        fun move(x: Float, y: Float) = Aff(1f, 0f, 0f, 1f, x, y)
    }
}

/** One text-show operator (Tj, TJ, ' or ") on a page, with where it starts and ends and what it says. */
internal class Show(
    val op: String,
    /** Token index of the first operand, and of the operator itself. */
    val first: Int, val last: Int,
    val font: PDFont?, val fontNameTok: COSName?, val sizeTok: COSBase?,
    /** Size in points as drawn on the page. */
    val size: Float, val scaleX: Float,
    /** The font size operand, letter and word spacing, and how far a text-space unit goes across the page: what is needed to measure new text. */
    val fsRaw: Float, val tc: Float, val tw: Float, val xScale: Float,
    val x0: Float, val x1: Float, val y: Float,
    val text: String, val style: Int, val problem: String?,
)

/** Shows that read as one line: same font, size, colour and baseline, close together, in stream order. */
internal class RunInfo(val id: String, val shows: List<Show>, val text: String, val problem: String?) {
    val font: PDFont? get() = shows.first().font
    val size: Float get() = shows.first().size
    val x0: Float get() = shows.first().x0
    val x1: Float get() = shows.last().x1
    val y: Float get() = shows.first().y
}

internal class Scan(val tokens: List<Any>, val runs: List<RunInfo>)

private const val TYPE3 = "This font draws its letters as little pictures (Type 3), which Leaf cannot change yet."
private const val SLANTED = "This text is turned or slanted, which Leaf cannot change yet."
private const val VERTICAL = "This text is written top to bottom, which Leaf cannot change yet."
private const val UNREADABLE = "Leaf cannot tell which letters this text holds, so it cannot change it safely."
private const val CLIPPED = "This text is also used as a cut-out shape, which Leaf cannot change yet."

internal object TextRuns {
    /** Finds the lines of text on [page]. Invisible text (the hidden layer under a scan) is left out; pictures drawn by forms (Do) are not looked into. */
    fun scan(page: PDPage): Scan {
        val tokens: List<Any> = try { PDFStreamParser(page).parse() } catch (e: Exception) { return Scan(emptyList(), emptyList()) }
        val shows = try { interpret(page, tokens) } catch (e: Exception) { emptyList() }
        return Scan(tokens, group(shows))
    }

    private fun num(b: COSBase?): Float = (b as? COSNumber)?.floatValue() ?: 0f

    private fun interpret(page: PDPage, tokens: List<Any>): List<Show> {
        val out = ArrayList<Show>()
        var ctm = Aff.I
        val stack = ArrayDeque<Aff>()
        var tm = Aff.I; var tlm = Aff.I
        var font: PDFont? = null; var fontName: COSName? = null; var sizeTok: COSBase? = null; var fs = 0f
        var tc = 0f; var tw = 0f; var tz = 1f; var tl = 0f; var rise = 0f; var render = 0
        var style = 0
        val fonts = HashMap<COSName, PDFont?>()
        val operands = ArrayList<COSBase>()
        var operandStart = 0

        fun nextLine() { tlm = Aff.move(0f, -tl).then(tlm); tm = tlm }
        fun trm() = Aff(fs * tz, 0f, 0f, fs, 0f, rise).then(tm).then(ctm)

        fun show(op: Operator, at: Int) {
            val elems: List<COSBase> = when (op.name) {
                "Tj" -> operands.takeLast(1)
                "TJ" -> (operands.lastOrNull() as? COSArray)?.toList().orEmpty()
                "'" -> { nextLine(); operands.takeLast(1) }
                else -> { // "
                    if (operands.size >= 3) { tw = num(operands[0]); tc = num(operands[1]) }
                    nextLine(); operands.takeLast(1)
                }
            }
            val f = font
            val start = trm()
            val xScale = tm.then(ctm).a
            val sb = StringBuilder()
            var firstX: Float? = null // where the first letter starts, after any leading move inside a TJ array
            var problem: String? = null
            if (f == null) problem = UNREADABLE
            else if (f is PDType3Font) problem = TYPE3
            else if (f.isVertical) problem = VERTICAL
            for (el in elems) {
                if (el is COSString) {
                    if (firstX == null) firstX = trm().e
                    if (f == null) continue
                    val ins = ByteArrayInputStream(el.bytes)
                    while (ins.available() > 0) {
                        val before = ins.available()
                        val code = try { f.readCode(ins) } catch (e: Exception) { problem = problem ?: UNREADABLE; break }
                        val single = before - ins.available() == 1
                        val w = try { f.getWidth(code) / 1000f } catch (e: Exception) { 0.5f }
                        val uni = try { f.toUnicode(code) } catch (e: Exception) { null }
                        if (uni == null || uni.isEmpty()) problem = problem ?: UNREADABLE else sb.append(uni)
                        val adv = (w * fs + tc + (if (single && code == 32) tw else 0f)) * tz
                        tm = Aff.move(adv, 0f).then(tm)
                    }
                } else if (el is COSNumber) {
                    val adj = el.floatValue()
                    tm = Aff.move(-adj / 1000f * fs * tz, 0f).then(tm)
                    if (adj <= -250f && sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                }
            }
            if (render == 3) return // invisible text (an OCR layer): not something to edit
            val end = trm()
            if (abs(start.b) > 0.01f * abs(start.a) || abs(start.c) > 0.01f * abs(start.d) || start.a <= 0f || start.d <= 0f) problem = problem ?: SLANTED
            if (render >= 4) problem = problem ?: CLIPPED
            out += Show(op.name, operandStart, at, f, fontName, sizeTok, abs(start.d), tz, fs, tc, tw, xScale, firstX ?: start.e, end.e, start.f, sb.toString(), style, problem)
        }

        for ((i, t) in tokens.withIndex()) {
            if (t !is Operator) { if (operands.isEmpty()) operandStart = i; operands += t as? COSBase ?: continue; continue }
            when (t.name) {
                "q" -> stack.addLast(ctm)
                "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                "cm" -> if (operands.size >= 6) ctm = Aff(num(operands[0]), num(operands[1]), num(operands[2]), num(operands[3]), num(operands[4]), num(operands[5])).then(ctm)
                "BT" -> { tm = Aff.I; tlm = Aff.I }
                "Tf" -> if (operands.size >= 2) {
                    fontName = operands[0] as? COSName; sizeTok = operands[1]; fs = num(operands[1])
                    font = fontName?.let { n -> fonts.getOrPut(n) { try { page.resources?.getFont(n) } catch (e: Exception) { null } } }
                }
                "Tc" -> tc = num(operands.lastOrNull())
                "Tw" -> tw = num(operands.lastOrNull())
                "Tz" -> tz = num(operands.lastOrNull()) / 100f
                "TL" -> tl = num(operands.lastOrNull())
                "Ts" -> rise = num(operands.lastOrNull())
                "Tr" -> { render = num(operands.lastOrNull()).toInt(); style++ }
                "Td" -> if (operands.size >= 2) { tlm = Aff.move(num(operands[0]), num(operands[1])).then(tlm); tm = tlm }
                "TD" -> if (operands.size >= 2) { tl = -num(operands[1]); tlm = Aff.move(num(operands[0]), num(operands[1])).then(tlm); tm = tlm }
                "Tm" -> if (operands.size >= 6) { tlm = Aff(num(operands[0]), num(operands[1]), num(operands[2]), num(operands[3]), num(operands[4]), num(operands[5])); tm = tlm }
                "T*" -> nextLine()
                "g", "G", "rg", "RG", "k", "K", "cs", "CS", "sc", "SC", "scn", "SCN", "gs" -> style++
                "Tj", "TJ", "'", "\"" -> if (operands.isNotEmpty()) show(t, i)
            }
            operands.clear()
        }
        return out
    }

    /** Joins neighbouring shows into lines. A gap of more than a tenth of an em reads as a space. */
    private fun group(shows: List<Show>): List<RunInfo> {
        val runs = ArrayList<RunInfo>()
        var cur = ArrayList<Show>()
        fun flush() {
            if (cur.isEmpty()) return
            val sb = StringBuilder()
            var prev: Show? = null
            for (s in cur) {
                if (prev != null && sb.isNotEmpty() && s.text.isNotEmpty() && s.x0 - prev.x1 > 0.1f * s.size && sb.last() != ' ' && s.text.first() != ' ') sb.append(' ')
                sb.append(s.text); prev = s
            }
            val text = sb.toString()
            if (text.isNotBlank()) runs += RunInfo("t${cur.first().last}", cur.toList(), text, cur.firstNotNullOfOrNull { it.problem })
            cur = ArrayList()
        }
        for (s in shows) {
            val p = cur.lastOrNull()
            val joins = p != null && p.fontNameTok == s.fontNameTok && abs(p.size - s.size) < 0.05f && abs(p.y - s.y) < 0.3f && p.style == s.style &&
                s.x0 - p.x1 in (-0.1f * s.size)..(0.9f * s.size) && s.x0 >= p.x0
            if (!joins) flush()
            cur += s
        }
        flush()
        return runs
    }

    private fun cleanName(font: PDFont?): String = (font?.name ?: "Unknown font").substringAfter('+').replace(Regex("[,-]"), " ").trim()

    fun read(d: PDDocument, index: Int): List<TextRun> {
        val page = d.getPage(index)
        val frame = PageFrame(page)
        val sc = scan(page)
        return sc.runs.map { r ->
            TextRun(
                r.id, index, frame.fractions(r.x0, r.y - 0.22f * r.size, r.x1, r.y + 0.8f * r.size), r.text,
                cleanName(r.font), r.size, r.problem == null, r.problem, alignmentOf(page, sc, r),
            )
        }
    }

    // ---- what a change needs ----

    /** Letter -> the bytes that draw it, read from the font's own letter table (ToUnicode). A subset lists exactly the letters it kept. */
    private val reverseMaps = java.util.WeakHashMap<PDFont, Map<String, ByteArray>>()

    private fun bytesFor(font: PDFont, code: Int): ByteArray? {
        for (n in 1..4) {
            val b = ByteArray(n) { k -> (code shr (8 * (n - 1 - k))).toByte() }
            val ins = ByteArrayInputStream(b)
            val back = try { font.readCode(ins) } catch (e: Exception) { continue }
            if (back == code && ins.available() == 0) return b
        }
        return null
    }

    private fun reverseMap(font: PDFont): Map<String, ByteArray> = synchronized(reverseMaps) {
        reverseMaps.getOrPut(font) {
            val m = LinkedHashMap<String, ByteArray>()
            val top = if (font is PDType0Font) 0xFFFF else 0xFF
            for (code in 0..top) {
                val u = try { font.toUnicode(code) } catch (e: Exception) { null } ?: continue
                if (u.isEmpty() || u.codePointCount(0, u.length) != 1 || u in m) continue
                bytesFor(font, code)?.let { m[u] = it }
            }
            m
        }
    }

    private fun encodeViaTable(font: PDFont, s: String): ByteArray? {
        val map = reverseMap(font)
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i); i += Character.charCount(cp)
            out.write(map[String(Character.toChars(cp))] ?: return null)
        }
        return out.toByteArray()
    }

    /** True when [bytes] read back as exactly [s] and the font really has a drawing for every letter (a subset can keep a code but not its shape). */
    private fun drawsAs(font: PDFont, bytes: ByteArray, s: String): Boolean {
        val ins = ByteArrayInputStream(bytes)
        val back = StringBuilder()
        val coded = ArrayList<Pair<Int, String>>()
        while (ins.available() > 0) {
            val code = try { font.readCode(ins) } catch (e: Exception) { return false }
            val uni = try { font.toUnicode(code) } catch (e: Exception) { null } ?: return false
            coded += code to uni; back.append(uni)
        }
        if (back.toString() != s) return false
        if (font is PDVectorFont) {
            for ((code, uni) in coded) {
                if (uni.isBlank()) continue // a space has no outline
                val drawn = try { font.hasGlyph(code) && !font.getPath(code).bounds2D.isEmpty } catch (e: Exception) { true }
                if (!drawn) return false
            }
        }
        return true
    }

    /** The bytes that draw [s] in [font], or null when the font cannot. Tries the font's own encoder first, then its letter table. */
    private fun tryEncode(font: PDFont, s: String): ByteArray? {
        val own = try { font.encode(s) } catch (e: Exception) { null }
        if (own != null && drawsAs(font, own, s)) return own
        val viaTable = encodeViaTable(font, s)
        return if (viaTable != null && drawsAs(font, viaTable, s)) viaTable else null
    }

    /** The letters of [text] the PDF's own [font] cannot draw. */
    fun missing(font: PDFont, text: String): String {
        val bad = LinkedHashSet<String>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i); i += Character.charCount(cp)
            val ch = String(Character.toChars(cp))
            if (ch.isBlank()) { if (tryEncode(font, ch) == null && tryEncode(font, " ") == null) bad += ch; continue }
            if (tryEncode(font, ch) == null) bad += ch
        }
        return bad.joinToString("")
    }

    private fun widthOf(font: PDFont, text: String, size: Float, scaleX: Float): Float {
        var w = 0f
        for (ch in text) w += try { font.getStringWidth(ch.toString()) } catch (e: Exception) { 550f }
        return w / 1000f * size * scaleX
    }

    /**
     * Where the run sits against the other lines of the page, so a change can keep it: flush with a column of lines on the left, centred on the
     * page or on another line, or flush with other lines on the right. A guess; the panel shows it so a wrong one is visible.
     */
    fun alignmentOf(page: PDPage, scan: Scan, run: RunInfo): TextAlign {
        val box = page.cropBox
        val tol = maxOf(1f, 0.004f * box.width)
        val cx = (run.x0 + run.x1) / 2
        val others = scan.runs.filter { it !== run && abs(it.y - run.y) > run.size * 0.3f }
        if (others.count { abs(it.x0 - run.x0) <= tol } >= 2) return TextAlign.Left
        if (abs(cx - (box.lowerLeftX + box.width / 2)) <= 1.5f * tol) return TextAlign.Centre
        if (others.any { abs((it.x0 + it.x1) / 2 - cx) <= tol && abs(it.x0 - run.x0) > tol }) return TextAlign.Centre
        if (others.any { abs(it.x1 - run.x1) <= tol && abs(it.x0 - run.x0) > tol }) return TextAlign.Right
        return TextAlign.Left
    }

    /** Room for the run's text: to the next thing on the line or the margin, on the side or sides it can grow into. */
    private fun roomFor(page: PDPage, scan: Scan, run: RunInfo, align: TextAlign): Float {
        val box = page.cropBox
        val same = scan.runs.filter { it !== run && abs(it.y - run.y) < run.size * 0.5f }
        val right = same.filter { it.x0 > run.x1 - 0.5f }.minOfOrNull { it.x0 } ?: (box.upperRightX - 18f)
        val left = same.filter { it.x1 < run.x0 + 0.5f }.maxOfOrNull { it.x1 } ?: (box.lowerLeftX + 18f)
        val cx = (run.x0 + run.x1) / 2
        return when (align) {
            TextAlign.Left -> right - run.x0
            TextAlign.Right -> run.x1 - left
            TextAlign.Centre -> 2f * minOf(cx - left, right - cx)
        }
    }

    private fun stays(align: TextAlign) = when (align) { TextAlign.Centre -> " It stays centred."; TextAlign.Right -> " It stays lined up on the right."; TextAlign.Left -> "" }

    fun check(d: PDDocument, index: Int, runId: String, newText: String, fonts: FallbackFonts = FallbackFonts()): TextEditCheck {
        val page = d.getPage(index)
        val scan = scan(page)
        val run = scan.runs.firstOrNull { it.id == runId } ?: return TextEditCheck(TextEditKind.Impossible, "This text has changed since it was picked. Click it again.", null, "", false)
        val align = alignmentOf(page, scan, run)
        run.problem?.let { return TextEditCheck(TextEditKind.Impossible, it, null, "", false) }
        if (newText.any { it == '\n' || it == '\r' || it == '\t' }) return TextEditCheck(TextEditKind.Impossible, "Type the line without line breaks. Leaf changes one line at a time for now.", null, "", false)
        val font = run.font ?: return TextEditCheck(TextEditKind.Impossible, UNREADABLE, null, "", false)
        val gone = missing(font, newText)
        val name = cleanName(font)
        val wide = widthOf(font, newText, run.size, run.shows.first().scaleX) > roomFor(page, scan, run, align) + 0.5f
        if (gone.isEmpty()) return TextEditCheck(TextEditKind.SameFont, "Leaf can change this in the PDF's own font ($name), so it will look the same.${stays(align)}", null, "", wide, align)
        val shown = gone.toList().distinct().joinToString(" ") { "\"$it\"" }
        val pick = fonts.choose(font, newText) ?: return TextEditCheck(
            TextEditKind.Impossible,
            "The PDF's font ($name) has no $shown, and no font on this PC has every letter you typed.", null, gone, wide, align,
        )
        return TextEditCheck(
            TextEditKind.Redraw,
            "The PDF's copy of $name only holds the letters it already uses, so it cannot draw $shown. Leaf can draw the whole line again in ${pick.display} instead. The old text is removed from the file.${stays(align)}",
            pick.display, gone, wide, align,
        )
    }

    // ---- making the change ----

    private fun neutral(s: Show, tokens: List<Any>): List<Any> = when (s.op) {
        "'" -> listOf(Operator.getOperator("T*"))
        "\"" -> listOf(tokens[s.first], Operator.getOperator("Tw"), tokens[s.first + 1], Operator.getOperator("Tc"), Operator.getOperator("T*"))
        else -> emptyList()
    }

    fun edit(d: PDDocument, index: Int, runId: String, newText: String, redraw: Boolean, fonts: FallbackFonts = FallbackFonts()) {
        val chk = check(d, index, runId, newText, fonts)
        if (chk.kind == TextEditKind.Impossible) throw IllegalArgumentException(chk.message)
        if (chk.kind == TextEditKind.Redraw && !redraw) throw IllegalStateException("The PDF's font cannot draw every letter. Leaf needs your agreement to draw the line again in another font.")
        val page = d.getPage(index)
        val scan = scan(page)
        val run = scan.runs.first { it.id == runId }
        val font = run.font!!
        val tokens = scan.tokens
        val first = run.shows.first()
        val out = ArrayList<Any>(tokens.size + 8)
        // token index -> replacement; the range [first, last] of every show in the run is swapped out in one go
        val byStart = HashMap<Int, Show>()
        run.shows.forEach { byStart[it.first] = it }
        var skipTo = -1
        val tj = Operator.getOperator("Tj")
        val newFont: PDFont? = if (chk.kind == TextEditKind.Redraw) fonts.load(d, font, newText) else null
        val newBytes: ByteArray = if (newFont != null) newFont.encode(newText) else tryEncode(font, newText) ?: if (newText.isEmpty()) ByteArray(0) else throw IllegalStateException("The PDF's font cannot draw this text.")
        // Keep the line lined up: shift where the new text starts by half (centred) or all (right) of the change in width. The shift is a number at the
        // front of a TJ array, which moves the text along the line without touching the line start that the following lines are positioned from.
        val oldW = run.x1 - run.x0
        val newW = if (newFont != null) ((newFont.getStringWidth(newText) / 1000f * first.fsRaw) + first.tc * newText.codePointCount(0, newText.length)) * first.scaleX * first.xScale
                   else userWidth(font, newBytes, first)
        val dx = when (alignmentOf(page, scan, run)) { TextAlign.Left -> 0f; TextAlign.Centre -> (oldW - newW) / 2f; TextAlign.Right -> oldW - newW }
        val k = first.fsRaw * first.scaleX
        val shift = if (abs(dx) < 0.05f || k == 0f || first.xScale == 0f) 0f else -(dx / first.xScale) * 1000f / k
        fun shown(str: COSString): List<Any> =
            if (shift == 0f) listOf(str, tj) else listOf(COSArray().also { it.add(org.apache.pdfbox.cos.COSFloat(shift)); it.add(str) }, Operator.getOperator("TJ"))
        for ((i, t) in tokens.withIndex()) {
            if (i <= skipTo) continue
            val s = byStart[i]
            if (s == null) { out += t; continue }
            skipTo = s.last
            if (s !== first) { out.addAll(neutral(s, tokens)); continue }
            if (newFont == null && shift != 0f) {
                // Same font, moved along the line: the old show goes, the new text comes in with the shift in front.
                out.addAll(neutral(s, tokens)); out.addAll(shown(COSString(newBytes)))
            } else if (newFont == null) {
                // Same font: keep the operands before the string, swap the string for the new one, keep the operator.
                for (k in s.first until s.last - 1) out += tokens[k]
                val str = COSString(newBytes)
                out += if (s.op == "TJ") COSArray().also { it.add(str) } else str
                out += tokens[s.last]
            } else {
                // Redraw: the old text goes, the new text is drawn here in the other font, then the old font is put back for what follows.
                out.addAll(neutral(s, tokens))
                val name = page.resources.add(newFont)
                out += name; out += s.sizeTok ?: COSNumberOf(run.size); out += Operator.getOperator("Tf")
                out.addAll(shown(COSString(newBytes)))
                out += s.fontNameTok ?: name; out += s.sizeTok ?: COSNumberOf(run.size); out += Operator.getOperator("Tf")
            }
        }
        val stream = PDStream(d)
        stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(out) }
        page.setContents(stream)
    }

    /** How wide [bytes] come out in [font] where [s] drew its text, in page units (letter and word spacing, stretch and scale included). */
    private fun userWidth(font: PDFont, bytes: ByteArray, s: Show): Float {
        val ins = ByteArrayInputStream(bytes)
        var adv = 0f
        while (ins.available() > 0) {
            val before = ins.available()
            val code = try { font.readCode(ins) } catch (e: Exception) { break }
            val single = before - ins.available() == 1
            val w = try { font.getWidth(code) / 1000f } catch (e: Exception) { 0.5f }
            adv += (w * s.fsRaw + s.tc + (if (single && code == 32) s.tw else 0f)) * s.scaleX
        }
        return adv * s.xScale
    }

    @Suppress("FunctionName")
    private fun COSNumberOf(v: Float): COSBase = org.apache.pdfbox.cos.COSFloat(v)
}

/** Stand-in fonts for lines the PDF's own font cannot draw, taken from this PC (Windows' Fonts folder, or `leaf.fontdir`). */
internal class FallbackFonts(private val dir: java.io.File = defaultDir()) {
    class Choice(val file: java.io.File, val display: String)
    private class Family(val display: String, val keys: List<String>, val files: List<String>)

    private val families = listOf(
        Family("Georgia", listOf("georgia"), listOf("georgia.ttf", "georgiab.ttf", "georgiai.ttf", "georgiaz.ttf")),
        Family("Calibri", listOf("calibri"), listOf("calibri.ttf", "calibrib.ttf", "calibrii.ttf", "calibriz.ttf")),
        Family("Times New Roman", listOf("times", "tinos", "liberationserif"), listOf("times.ttf", "timesbd.ttf", "timesi.ttf", "timesbi.ttf")),
        Family("Arial", listOf("arial", "helvetica", "liberationsans", "arimo"), listOf("arial.ttf", "arialbd.ttf", "ariali.ttf", "arialbi.ttf")),
        Family("Courier New", listOf("courier", "liberationmono", "cour"), listOf("cour.ttf", "courbd.ttf", "couri.ttf", "courbi.ttf")),
        Family("Verdana", listOf("verdana"), listOf("verdana.ttf", "verdanab.ttf", "verdanai.ttf", "verdanaz.ttf")),
        Family("Segoe UI", listOf("segoeui", "segoe"), listOf("segoeui.ttf", "segoeuib.ttf", "segoeuii.ttf", "segoeuiz.ttf")),
    )

    /** Picks the closest family on this PC that has every letter of [text]: same family name, then same kind (serif, mono, sans), then any. */
    fun choose(font: PDFont, text: String): Choice? {
        val name = (font.name ?: "").substringAfter('+').lowercase().filter { it.isLetter() }
        val desc = font.fontDescriptor
        val bold = "bold" in name || "black" in name || "heavy" in name || desc?.isForceBold == true || (desc?.fontWeight ?: 0f) >= 700f
        val italic = "italic" in name || "oblique" in name || desc?.isItalic == true || (desc?.italicAngle ?: 0f) != 0f
        val style = when { bold && italic -> 3; italic -> 2; bold -> 1; else -> 0 }
        val byName = families.filter { f -> f.keys.any { it in name } }
        val kind = when {
            desc?.isFixedPitch == true -> "Courier New"
            desc?.isSerif == true -> "Times New Roman"
            else -> "Arial"
        }
        val order = (byName + families.filter { it.display == kind } + families.filter { it.display in listOf("Arial", "Times New Roman", "Segoe UI", "Georgia", "Calibri", "Verdana") }).distinct()
        for (f in order) {
            val file = java.io.File(dir, f.files[style]).takeIf { it.exists() } ?: java.io.File(dir, f.files[0]).takeIf { it.exists() && style == 0 } ?: continue
            if (covers(file, text)) return Choice(file, f.display + when (style) { 1 -> " Bold"; 2 -> " Italic"; 3 -> " Bold Italic"; else -> "" })
        }
        return null
    }

    private fun covers(file: java.io.File, text: String): Boolean = try {
        org.apache.fontbox.ttf.TTFParser().parse(org.apache.pdfbox.io.RandomAccessReadBufferedFile(file)).use { ttf ->
            val cmap = ttf.getUnicodeCmapLookup(false)
            text.codePoints().toArray().all { cp -> Character.isWhitespace(cp) || cmap.getGlyphId(cp) > 0 }
        }
    } catch (e: Exception) { false }

    /** Embeds the chosen font (only the letters used) into [d]. */
    fun load(d: PDDocument, font: PDFont, text: String): PDFont {
        val pick = choose(font, text) ?: throw IllegalStateException("No font on this PC has every letter you typed.")
        return try { PDType0Font.load(d, pick.file) } catch (e: java.io.IOException) {
            throw IllegalStateException("Windows does not let Leaf copy ${pick.display} into a PDF.")
        }
    }

    companion object {
        fun defaultDir(): java.io.File = java.io.File(System.getProperty("leaf.fontdir") ?: ((System.getenv("WINDIR") ?: "C:\\Windows") + "\\Fonts"))
    }
}
