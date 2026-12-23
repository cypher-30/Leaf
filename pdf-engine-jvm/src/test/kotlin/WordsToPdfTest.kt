import leaf.pdf.BlankPaper
import leaf.pdf.TextExportOptions
import leaf.pdf.TextFormat
import leaf.pdf.WordsBlock
import leaf.pdf.WordsFile
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Text, Markdown and web pages to PDF (F056). */
class WordsToPdfTest {
    private val dir = File.createTempFile("leaf-words", "").let { it.delete(); it.mkdirs(); it }
    private fun file(name: String, s: String) = File(dir, name).also { it.writeText(s) }
    private fun words(pdf: File): String { val out = File(dir, "out-${System.nanoTime()}.txt"); PdfBoxTools.pdfToText(pdf, (0 until PdfBoxTools.pageCount(pdf)).toList(), TextFormat.Text, TextExportOptions(pageMarkers = false, dropRunningText = false), out); return out.readText().replace(Regex("\\s+"), " ") }

    @Test fun aLongTextFileKeepsEveryLineAcrossPages() {
        val out = File(dir, "long.pdf"); val r = PdfBoxTools.wordsToPdf(file("long.txt", (1..150).joinToString("\n") { "Line number $it of the notes" }), BlankPaper.A4, out)
        assertTrue(r.pages in 3..4, "${r.pages}"); assertEquals(r.pages, PdfBoxTools.pageCount(out)); assertTrue(r.missing.isEmpty())
        val w = words(out); for (i in 1..150) assertTrue("Line number $i of" in w, "line $i")
    }

    @Test fun longLinesAndLongWordsAreBrokenAndNothingIsLost() {
        val out = File(dir, "wide.pdf"); val long = "x".repeat(400); PdfBoxTools.wordsToPdf(file("wide.txt", "start " + "many words here ".repeat(60) + long + " finish"), BlankPaper.A4, out)
        val w = words(out); assertTrue("start many" in w && "finish" in w); assertEquals(400, w.count { it == 'x' })
    }

    @Test fun markdownBecomesHeadingsListsAndPlainWords() {
        val b = WordsFile.markdown("# Title #\n\nSome **bold** and *slanted* words\non two lines with [a link](https://a.example).\n\n- one\n  - inner\n2. two\n\n```\n  code * here\n```\n---\n> said\n5 * 3 * 2 and snake_case_name")
        assertEquals(WordsBlock("Title", 1), b[0]); assertEquals("Some bold and slanted words on two lines with a link (https://a.example).", b[1].text)
        assertEquals(listOf("•", "•", "2."), b.subList(2, 5).map { it.mark }); assertEquals(1, b[3].depth); assertEquals("  code * here", b[5].text); assertEquals(WordsBlock("said", depth = 1), b[6]); assertEquals("5 * 3 * 2 and snake_case_name", b[7].text)
    }

    @Test fun aWebPageGivesItsWordsAndNoCode() {
        val b = WordsFile.web("<html><head><title>T</title><style>p{color:red}</style></head><body><h1>Caf&eacute; &amp; more</h1><script>if (a<b) x('</p>')</script><p title=\"a > b\">First<br>second &#8364;5 &lt;ok&gt;</p><ol><li>one<li>two</ol><ul><li>dot</li></ul><table><tr><td>a</td><td>b</td></tr></table><pre>  as\n   typed</pre>1 < 2</body></html>")
        assertEquals(WordsBlock("Café & more", 1), b[0]); assertEquals("First\nsecond €5 <ok>", b[1].text); assertEquals(listOf("1.", "2.", "•"), b.subList(2, 5).map { it.mark })
        assertEquals("a | b", b[5].text); assertEquals(listOf("  as", "   typed"), b.subList(6, 8).map { it.text }); assertEquals("1 < 2", b[8].text); assertTrue(b.none { "color" in it.text || "if (" in it.text })
    }

    @Test fun oddFilesNeverCrashTheReader() {
        for (s in listOf("<", "<p", "<a href=\"x", "</", "<!--", "<script>", "&#xFFFFFF; &#0; &nope;", "<li>", "</ul></ol></pre>")) WordsFile.web(s)
        assertEquals("é", WordsFile.decode(byteArrayOf(0xE9.toByte()))); assertEquals("é", WordsFile.decode("é".toByteArray())); assertEquals("hé", WordsFile.decode(byteArrayOf(-1, -2) + "hé".toByteArray(Charsets.UTF_16LE)))
    }

    @Test fun lettersTheFontLacksAreToldAndEmptyOrPictureFilesRefused() {
        val r = PdfBoxTools.wordsToPdf(file("mix.txt", "Plenty of ordinary words and 漢"), BlankPaper.Letter, File(dir, "mix.pdf")); assertEquals(setOf("漢"), r.missing)
        assertTrue("does not have most" in assertFailsWith<IllegalArgumentException> { PdfBoxTools.wordsToPdf(file("cjk.txt", "漢字漢字"), BlankPaper.A4, File(dir, "cjk.pdf")) }.message!!)
        assertTrue("no words" in assertFailsWith<IllegalArgumentException> { PdfBoxTools.wordsToPdf(file("none.txt", " \n "), BlankPaper.A4, File(dir, "none.pdf")) }.message!!)
        assertFailsWith<IllegalArgumentException> { PdfBoxTools.wordsToPdf(File(dir, "bin.txt").also { it.writeBytes(ByteArray(50)) }, BlankPaper.A4, File(dir, "bin.pdf")) }
        assertTrue(!File(dir, "cjk.pdf").exists() && !File(dir, "none.pdf").exists())
    }
}
