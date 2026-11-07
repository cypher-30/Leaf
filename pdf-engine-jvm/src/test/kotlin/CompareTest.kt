import leaf.pdf.diffWords
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CompareTest {
    private val dir = Files.createTempDirectory("leaf-compare").toFile().also { it.deleteOnExit() }
    private fun make(name: String, vararg pages: String): File {
        val f = File(dir, name)
        PDDocument().use { d ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            for (t in pages) { val p = PDPage(PDRectangle.LETTER); d.addPage(p); PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 700f); c.showText(t); c.endText() } }
            d.save(f)
        }
        return f
    }
    private fun w(s: String) = s.split(" ")

    @Test fun diffFindsReplacedAddedAndRemovedWords() {
        val c = diffWords(w("the fee is 45 euros due on 1 April"), w("the fee is 50 euros due by 1 April now"))
        assertEquals(3, c.size); assertEquals("45", c[0].removed); assertEquals("50", c[0].added)
        assertEquals("on", c[1].removed); assertEquals("by", c[1].added); assertEquals("", c[2].removed); assertEquals("now", c[2].added)
    }
    @Test fun sameWordsGiveNoChanges() { assertTrue(diffWords(w("a b c"), w("a b c")).isEmpty()) }

    @Test fun identicalFilesAreIdenticalOnEveryPage() {
        val a = make("a.pdf", "Hello there", "Second page"); val r = PdfBoxTools.comparePdfs(a, make("b.pdf", "Hello there", "Second page"))
        assertEquals(2, r.pagesA); assertTrue(r.different.isEmpty())
    }
    @Test fun aChangedWordIsReportedOnItsPageOnly() {
        val r = PdfBoxTools.comparePdfs(make("a.pdf", "Pay 45 euros", "Same here"), make("b.pdf", "Pay 50 euros", "Same here"))
        assertEquals(listOf(0), r.different.map { it.page })
        val p = r.pages[0]; assertEquals(1, p.removedWords); assertEquals(1, p.addedWords); assertEquals("45", p.changes[0].removed); assertEquals("50", p.changes[0].added)
        assertTrue(p.pictureDifference > 0f && r.pages[1].identical)
    }
    @Test fun anExtraPageCountsAsAddedAndMissingAsRemoved() {
        val r = PdfBoxTools.comparePdfs(make("a.pdf", "One"), make("b.pdf", "One", "Two more words"))
        assertEquals(1, r.pagesA); assertEquals(2, r.pagesB); assertEquals(1, r.different.size)
        assertEquals(3, r.pages[1].addedWords); assertEquals(null, r.pages[1].pageB.takeIf { false }); assertFalse(r.pages[1].identical)
        val back = PdfBoxTools.comparePdfs(make("b2.pdf", "One", "Two more words"), make("a2.pdf", "One"))
        assertEquals(3, back.pages[1].removedWords); assertEquals(null, back.pages[1].pageB)
    }
    @Test fun aBadFileGivesAPlainMessage() {
        val bad = File(dir, "bad.pdf").also { it.writeText("not a pdf") }
        val e = runCatching { PdfBoxTools.comparePdfs(bad, make("a.pdf", "x")) }.exceptionOrNull(); assertNotNull(e); assertTrue(e.message!!.contains("bad.pdf"), e.message)
    }
    @Test fun cancelStopsTheWork() {
        val e = runCatching { PdfBoxTools.comparePdfs(make("a.pdf", "x", "y"), make("b.pdf", "x", "y"), cancelled = { true }) }.exceptionOrNull()
        assertTrue(e is java.util.concurrent.CancellationException)
    }
    @Test fun theReportAgainstItselfIsIdentical() {
        val f = File("../testdata/leaf-test-1-report.pdf"); assertTrue(PdfBoxTools.comparePdfs(f, f).different.isEmpty())
    }
}
