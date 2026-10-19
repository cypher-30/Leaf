import org.apache.pdfbox.Loader
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSFloat
import org.apache.pdfbox.cos.COSInteger
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.cos.COSString
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.ByteArrayInputStream
import java.io.File

// Spike 2: change one word in place. Strategy under test (architecture.md section 4, risk 1):
//   1. decode the text-show operator's strings to Unicode with the page font (ToUnicode / encoding),
//   2. replace the word inside the run, re-encode with the SAME font, keep kerning outside the word,
//   3. if the font cannot encode the new text (subset font without those glyphs, or a different script),
//      cover the old word and draw the new one with a fallback font (the "font not on this PC" banner path).
// Success = new text present, every other line's glyph positions unchanged. The rest of the edited line shifts by
// the width difference, which is normal editor behaviour and is reported.

data class Glyph(val ch: String, val x: Float, val y: Float, val w: Float)

class Collect : PDFTextStripper() {
    val glyphs = ArrayList<Glyph>()
    init { sortByPosition = false }
    override fun processTextPosition(t: TextPosition) {
        glyphs += Glyph(t.unicode, t.xDirAdj, t.yDirAdj, t.widthDirAdj); super.processTextPosition(t)
    }
}

fun glyphsOf(doc: PDDocument): List<Glyph> { val c = Collect(); c.getText(doc); return c.glyphs }
fun lineKey(y: Float) = Math.round(y)

/** decode one string operand into (code bytes, unicode) pairs */
fun decode(font: PDFont, s: COSString): List<Pair<ByteArray, String>> {
    val ins = ByteArrayInputStream(s.bytes); val out = ArrayList<Pair<ByteArray, String>>()
    while (ins.available() > 0) {
        val before = ins.available()
        val code = font.readCode(ins)
        val used = before - ins.available()
        val bytes = ByteArray(used); // reconstruct raw bytes
        System.arraycopy(s.bytes, s.bytes.size - before, bytes, 0, used)
        out += bytes to (font.toUnicode(code) ?: "?")
    }
    return out
}

class Result(val ok: Boolean, val path: String, val note: String)

fun editWord(file: File, from: String, to: String, outFile: File): Result {
    Loader.loadPDF(file).use { doc ->
        val page: PDPage = doc.getPage(0)
        val tokens = PDFStreamParser(page).parse()
        var font: PDFont? = null
        var replaced = false
        var needsFallback = false
        var fallbackWord: String? = null
        val newTokens = ArrayList<Any>()
        var i = 0
        while (i < tokens.size) {
            val tk = tokens[i]
            if (tk is Operator) {
                when (tk.name) {
                    "Tf" -> font = page.resources.getFont(tokens[i - 2] as COSName)
                    "Tj", "TJ" -> if (!replaced && font != null) {
                        val operand = tokens[i - 1]
                        val parts = ArrayList<Any>()   // COSString or number
                        if (operand is COSString) parts += operand else (operand as COSArray).forEach { parts += if (it is COSString) it else it }
                        // decode all glyphs, remember which part and index each came from
                        data class G(val part: Int, val bytes: ByteArray, val uni: String)
                        val gs = ArrayList<G>()
                        parts.forEachIndexed { pi, p -> if (p is COSString) decode(font!!, p).forEach { gs += G(pi, it.first, it.second) } }
                        val text = gs.joinToString("") { it.uni }
                        val at = text.indexOf(from)
                        if (at >= 0) {
                            // try to encode the replacement with the same font
                            val enc = try { font!!.encode(to) } catch (e: Exception) { null }
                            val encOk = enc != null && try { decode(font!!, COSString(enc)).joinToString("") { it.second } == to } catch (e: Exception) { false }
                            if (encOk) {
                                // rebuild: glyphs before word, new bytes, glyphs after; kerning numbers inside the word are dropped
                                val firstG = at; val lastG = at + from.length - 1  // assumes 1 code = 1 char, true for these fonts
                                val rebuilt = ArrayList<Any>()
                                var cur = java.io.ByteArrayOutputStream()
                                fun flush() { if (cur.size() > 0) { rebuilt += COSString(cur.toByteArray()); cur = java.io.ByteArrayOutputStream() } }
                                var gi = 0
                                parts.forEachIndexed { pi, p ->
                                    if (p is COSString) {
                                        while (gi < gs.size && gs[gi].part == pi) {
                                            val g = gs[gi]
                                            if (gi == firstG) cur.write(enc!!)
                                            if (gi < firstG || gi > lastG) cur.write(g.bytes)
                                            gi++
                                        }
                                    } else {
                                        // keep kerning only if it is outside the word
                                        val gBefore = gi - 1; val gAfter = gi
                                        val inside = gBefore >= firstG && gAfter <= lastG
                                        if (!inside) { flush(); rebuilt += p }
                                    }
                                }
                                flush()
                                for (k in 0 until 1) {}
                                // replace operand in token list
                                if (operand is COSString) { newTokens.removeAt(newTokens.size - 1); newTokens += (rebuilt.firstOrNull() ?: COSString(ByteArray(0))) }
                                else {
                                    val arr = COSArray(); rebuilt.forEach { r -> arr.add(if (r is COSString) r else r as COSBase) }
                                    newTokens.removeAt(newTokens.size - 1); newTokens.add(arr)
                                }
                                replaced = true
                            } else {
                                needsFallback = true; fallbackWord = from
                            }
                        }
                    }
                }
            }
            newTokens += tk
            i++
        }
        if (replaced) {
            val st = org.apache.pdfbox.pdmodel.common.PDStream(doc)
            st.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(newTokens) }
            page.setContents(st)
            doc.save(outFile)
            return Result(true, "same font", "re-encoded with the embedded/standard font")
        }
        if (needsFallback) {
            // cover old word, draw new word with a fallback font at the same baseline
            val c = Collect(); c.startPage = 1; c.endPage = 1; val t = c.getText(doc)
            val g = c.glyphs
            val s = g.joinToString("") { it.ch }
            val at = s.indexOf(from)
            if (at < 0) return Result(false, "fallback", "word not found in extracted text")
            val x0 = g[at].x; val x1 = g[at + from.length - 1].let { it.x + it.w }
            val yTop = g[at].y   // yDirAdj is measured from the top
            val ph = page.mediaBox.height
            val baseline = ph - yTop
            val fb = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            val fbFont: PDFont = if (to.any { it.code > 255 }) PDType0Font.load(doc, File("C:/Windows/Fonts/arial.ttf").inputStream()) else fb
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.setNonStrokingColor(1f, 1f, 1f); cs.addRect(x0 - 0.5f, baseline - 3f, x1 - x0 + 1f, 14f); cs.fill()
                cs.beginText(); cs.setNonStrokingColor(0f, 0f, 0f); cs.setFont(fbFont, 12f); cs.newLineAtOffset(x0, baseline); cs.showText(to); cs.endText()
            }
            doc.save(outFile)
            return Result(true, "cover + fallback font", "old word is covered (still in the file; use Black out to remove it); new word drawn in ${fbFont.name}")
        }
        return Result(false, "none", "word not found in a text-show operator")
    }
}

fun verify(orig: File, edited: File, from: String, to: String): String {
    val a = Loader.loadPDF(orig).use { glyphsOf(it) }
    val b = Loader.loadPDF(edited).use { glyphsOf(it) }
    val ta = a.joinToString("") { it.ch }.replace(" ", "")
    val tb = b.joinToString("") { it.ch }.replace(" ", "")
    val containsNew = tb.contains(to.replace(" ", ""))
    val editedLineY = a.firstOrNull { true }?.let { }  // placeholder
    // lines unchanged: group by rounded y and compare the lines that don't contain the word
    fun lines(g: List<Glyph>) = g.groupBy { lineKey(it.y) }.mapValues { e -> e.value.joinToString("") { it.ch } to e.value.map { Math.round(it.x * 10) } }
    val la = lines(a); val lb = lines(b)
    var moved = 0; var untouchedLines = 0
    for ((y, v) in la) {
        if (v.first.contains(from)) continue
        untouchedLines++
        val w = lb[y]
        if (w == null || w.first != v.first || w.second != v.second) moved++
    }
    val editedLineBefore = la.values.firstOrNull { it.first.contains(from) }?.first ?: ""
    val editedLineAfter = lb.values.firstOrNull { it.first.contains(to) }?.first ?: ""
    return "new word extracted=$containsNew; other lines checked=$untouchedLines, moved or changed=$moved; edited line now: \"${editedLineAfter.take(70)}\""
}

fun main() {
    val td = File("testdata"); val out = File("testdata/edited").apply { mkdirs() }
    data class Case(val file: String, val from: String, val to: String, val why: String)
    val cases = listOf(
        Case("edit-std.pdf", "fruit", "tulip", "standard font, simple Tj"),
        Case("edit-std.pdf", "fruit", "zucchini", "standard font, simple Tj, any Latin letter"),
        Case("edit-kerned.pdf", "fruit", "tulip", "words split across TJ kerning"),
        Case("edit-subset-latin.pdf", "fruit", "tulip", "embedded SUBSET font, letters already in the subset"),
        Case("edit-subset-latin.pdf", "fruit", "zucchini", "embedded SUBSET font, letters z and c not in the subset"),
        Case("edit-subset-cyrillic.pdf", "цветы", "ягоды", "embedded subset, Cyrillic, new letters not in subset"),
        Case("edit-subset-cyrillic.pdf", "цветы", "плоды", "embedded subset, Cyrillic, mostly letters already used"),
    )
    println("%-28s %-10s %-10s %-24s %s".format("file", "from", "to", "path taken", "result"))
    for (c in cases) {
        val src = File(td, c.file); if (!src.exists()) { println("${c.file}: missing"); continue }
        val dst = File(out, "${c.file.removeSuffix(".pdf")}-${c.to}.pdf")
        val t = System.nanoTime()
        val r = try { editWord(src, c.from, c.to, dst) } catch (e: Throwable) { Result(false, "error", e.toString()) }
        val ms = (System.nanoTime() - t) / 1e6
        println("%-28s %-10s %-10s %-24s ok=%s %.0f ms  [%s]".format(c.file, c.from, c.to, r.path, r.ok, ms, c.why))
        println("    note: ${r.note}")
        if (r.ok) println("    verify: " + verify(src, dst, c.from, c.to))
    }
}
