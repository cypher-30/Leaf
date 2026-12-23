package leaf.pdf.jvm

import leaf.pdf.BlankPaper
import leaf.pdf.WordsBlock
import leaf.pdf.WordsFile
import leaf.pdf.WordsPdfResult
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType0Font
import java.io.File

/** Sets the words of a text, Markdown or web page file on new pages in Leaf's own font (F056). */
internal object WordsToPdf {
    private const val MARGIN = 56f
    private const val BODY = 11f
    private const val LEADING = 1.4f
    private const val STEP = 18f
    private val HEADS = floatArrayOf(BODY, 22f, 18f, 15f, 13f, 12f, 11.5f)

    fun make(source: File, paper: BlankPaper, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): WordsPdfResult {
        require(source.length() <= WordsFile.MAX_BYTES) { "${source.name} is larger than 20 MB, which is too much to turn into one PDF." }
        val words = WordsFile.decode(source.readBytes())
        require(words.count { it == '\u0000' } == 0) { "${source.name} does not look like a file of words." }
        val blocks = WordsFile.read(source.name, words)
        require(blocks.any { it.text.isNotBlank() }) { "There are no words in ${source.name}." }
        PDDocument().use { d ->
            val font = NoteText.bundledFont.inputStream().use { PDType0Font.load(d, it, true) }
            val missing = LinkedHashSet<String>(); val widths = HashMap<Int, Float>()
            var letters = 0L; var lost = 0L
            /** The width of one character at size 1, or -1 when the font does not have it. */
            fun wide(cp: Int) = widths.getOrPut(cp) { try { String(Character.toChars(cp)).let { font.encode(it); font.getStringWidth(it) / 1000f } } catch (_: Exception) { -1f } }
            fun clean(s: String): String {
                val b = StringBuilder(s.length)
                var i = 0
                while (i < s.length) {
                    val cp = s.codePointAt(i); i += Character.charCount(cp)
                    if (cp == 9) { b.append("    "); continue }
                    if (cp == 0xA0 || Character.getType(cp) == Character.SPACE_SEPARATOR.toInt()) { b.append(' '); continue }
                    if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT.toInt()) continue
                    letters++
                    if (wide(cp) >= 0f) b.appendCodePoint(cp) else { lost++; missing += String(Character.toChars(cp)); b.append('?') }
                }
                return b.toString()
            }
            fun width(s: String, size: Float): Float { var w = 0f; var i = 0; while (i < s.length) { val cp = s.codePointAt(i); w += wide(cp); i += Character.charCount(cp) }; return w * size }
            fun wrap(s: String, size: Float, room: Float): List<String> {
                if (width(s, size) <= room) return listOf(s)
                val out = ArrayList<String>(); var line = StringBuilder(); var w = 0f
                for (word in Regex(" +|[^ ]+").findAll(s).map { it.value }) {
                    val ww = width(word, size)
                    if (w + ww <= room) { line.append(word); w += ww; continue }
                    if (word[0] == ' ') continue // a space at the end of a line is not carried over
                    if (line.isNotBlank()) { out += line.toString().trimEnd(); line = StringBuilder(); w = 0f }
                    var i = 0 // a word longer than the line is broken where it must be
                    while (i < word.length) { val cp = word.codePointAt(i); val cw = wide(cp) * size; if (w + cw > room && line.isNotEmpty()) { out += line.toString(); line = StringBuilder(); w = 0f }; line.appendCodePoint(cp); w += cw; i += Character.charCount(cp) }
                }
                if (line.isNotBlank()) out += line.toString().trimEnd()
                return out
            }

            var cs: PDPageContentStream? = null; var y = 0f
            try {
                fun newPage() { cs?.close(); val p = PDPage(PDRectangle(paper.widthPt, paper.heightPt)); d.addPage(p); cs = PDPageContentStream(d, p); y = paper.heightPt - MARGIN }
                fun write(s: String, size: Float, x: Float) { if (s.isBlank()) return; val c = cs!!; c.beginText(); c.setFont(font, size); c.newLineAtOffset(x, y - size); c.showText(s); c.endText() }
                newPage()
                blocks.forEachIndexed { n, b ->
                    if (cancelled()) throw java.util.concurrent.CancellationException()
                    if (n % 200 == 0) onProgress(n, blocks.size)
                    val size = HEADS[b.heading.coerceIn(0, 6)]; val high = size * LEADING
                    val x = MARGIN + b.depth * STEP + if (b.mark != null) STEP else 0f
                    val lines = b.text.split('\n').flatMap { wrap(clean(it), size, paper.widthPt - MARGIN - x) }
                    if (b.heading > 0 && y < paper.heightPt - MARGIN) { y -= size * 0.6f; if (y - high - BODY * LEADING * 2 < MARGIN) newPage() } // a heading stays with the words under it
                    lines.forEachIndexed { k, l ->
                        if (y - high < MARGIN) newPage()
                        if (k == 0) b.mark?.let { write(clean(it), size, x - STEP) }
                        write(l, size, x); y -= high
                    }
                    if (!b.asTyped) y -= BODY * if (b.mark != null) 0.2f else 0.6f
                }
            } finally { cs?.close() }
            require(lost * 2 < letters || letters == 0L) { "Leaf's font does not have most of the letters in ${source.name}, so it cannot make this PDF." }
            d.save(target)
            onProgress(blocks.size, blocks.size)
            return WordsPdfResult(d.numberOfPages, missing)
        }
    }
}
