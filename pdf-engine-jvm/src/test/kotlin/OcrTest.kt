import leaf.pdf.OcrQuality
import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Scanning to text: the six-page scan in testdata, plus made-up pages for turned pages and the refusals. */
class OcrTest {
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun tmp(name: String) = File.createTempFile(name, ".pdf").also { it.delete() }

    @BeforeTest fun dataFolder() { PdfBoxTools.dataDir = java.nio.file.Files.createTempDirectory("leaf-ocr-data").toFile() }

    private fun text(f: File): String = Loader.loadPDF(f).use { PDFTextStripper().getText(it) }

    @Test fun theBundledLanguagesAreListedAndAddedOnesToo() {
        val langs = PdfBoxTools.ocrLanguages()
        assertEquals(listOf("eng", "swa", "fra", "deu", "spa", "por", "ita"), langs.filter { it.bundled }.map { it.code })
        assertEquals("Swahili", langs.first { it.code == "swa" }.name)
        File(PdfBoxTools.dataDir, "tessdata/xyz.traineddata").writeBytes(byteArrayOf(1))
        val again = PdfBoxTools.ocrLanguages()
        assertTrue(again.first { it.code == "xyz" }.let { !it.bundled }, "a file added by the user is offered")
        assertFalse(again.any { it.code == "osd" })
    }

    @Test fun theSurveyCountsPagesThatAlreadyHaveText() {
        assertEquals(0, PdfBoxTools.ocrSurvey(scan).pagesWithText); assertEquals(6, PdfBoxTools.ocrSurvey(scan).pages)
        val r = PdfBoxTools.ocrSurvey(report)
        assertEquals(11, r.pages); assertTrue(r.pagesWithText >= 9, "a report is mostly text pages: ${r.pagesWithText}")
    }

    @Test fun aScanBecomesSearchableAndLooksTheSame() {
        val out = tmp("ocr")
        val progress = ArrayList<Pair<Int, Int>>()
        val r = PdfBoxTools.ocr(scan, listOf("eng"), OcrQuality.Standard, true, out, onProgress = { a, b -> progress += a to b })
        assertTrue(r.written && out.isFile); assertEquals(6, r.pagesRead); assertEquals(0, r.pagesSkipped); assertTrue(r.words > 150, "words: ${r.words}")
        assertTrue(progress.last() == 6 to 6 && progress.zipWithNext().all { (a, b) -> b.first >= a.first }, "progress goes forward to the end: $progress")
        assertEquals(6, Loader.loadPDF(out).use { it.numberOfPages })
        val all = text(out).lowercase()
        val found = listOf("hosepipes", "greenway", "beetroot").count { it in all }
        assertTrue(found >= 2, "expected words are found: $found of 3")
        // a search in the new file lands inside the page, and the page looks as before
        Pdf.open(out).use { doc ->
            val hit = (0 until 6).firstNotNullOfOrNull { p -> doc.view.search(p, "Greenway").matches.firstOrNull() }
            assertTrue(hit != null && hit.rects.isNotEmpty() && hit.rects.all { it.left in 0f..1f && it.right in 0f..1f && it.top in 0f..1f && it.bottom in 0f..1f }, "a search finds the word on the page")
        }
        val a = Pdf.open(scan).use { it.view.render(0, 500) }; val b = Pdf.open(out).use { it.view.render(0, 500) }
        var diff = 0L; for (i in 0 until a.width * a.height) diff += kotlin.math.abs((a.bgra[i * 4].toInt() and 255) - (b.bgra[i * 4].toInt() and 255))
        assertTrue(diff.toDouble() / (a.width * a.height) < 1.0, "the invisible text changes nothing you can see")
        assertFalse(File(out.path + ".leaf-tmp").exists()); assertTrue(scan.length() == File("../testdata/leaf-test-3-scan.pdf").length())
        out.delete()
    }

    /** A page showing "Hello Leaf World" as a picture, stored turned against [turn] so it reads upright once displayed. */
    private fun pictureOfText(turn: Int): File {
        val img = BufferedImage(1600, 500, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, 1600, 500)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.BLACK; g.font = Font("Arial", Font.PLAIN, 150); g.drawString("Hello Leaf World", 60, 300); g.dispose()
        val stored = when (turn) { 0 -> img; else -> BufferedImage(if (turn == 180) 1600 else 500, if (turn == 180) 500 else 1600, BufferedImage.TYPE_INT_RGB).also { o ->
            for (y in 0 until 500) for (x in 0 until 1600) { val (nx, ny) = when (turn) { 90 -> y to (1599 - x); 180 -> (1599 - x) to (499 - y); else -> (499 - y) to x }; o.setRGB(nx, ny, img.getRGB(x, y)) } } }
        val f = tmp("turned")
        PDDocument().use { d ->
            val w = if (turn == 90 || turn == 270) 200f else 400f; val h = if (turn == 90 || turn == 270) 400f else 200f
            val p = PDPage(PDRectangle(w, h)); p.rotation = turn; d.addPage(p)
            PDPageContentStream(d, p).use { cs -> cs.drawImage(LosslessFactory.createFromImage(d, stored), 0f, 0f, w, h) }
            d.save(f)
        }
        return f
    }

    @Test fun theWordsLandOnTheRightPlaceOnEveryTurn() {
        for (turn in listOf(0, 90, 180, 270)) {
            val f = pictureOfText(turn); val out = tmp("turnedout")
            val r = PdfBoxTools.ocr(f, listOf("eng"), OcrQuality.Standard, true, out)
            assertTrue(r.written && r.words >= 2, "turn $turn: words ${r.words}")
            Pdf.open(out).use { doc ->
                val hit = doc.view.search(0, "Leaf").matches.firstOrNull()
                assertTrue(hit != null, "turn $turn: the word is found")
                // on a turned page PDFium gives one box per letter, so take the box round all of them
                val box = PageRect(hit!!.rects.minOf { it.left }, hit.rects.minOf { it.top }, hit.rects.maxOf { it.right }, hit.rects.maxOf { it.bottom })
                // "Leaf" is drawn from about 28% to 46% across and 38% to 62% down the displayed page
                val where = "left ${box.left} right ${box.right} top ${box.top} bottom ${box.bottom}"
                assertTrue(box.left in 0.2f..0.36f && box.right in 0.38f..0.55f && box.top in 0.28f..0.5f && box.bottom in 0.5f..0.72f, "turn $turn: $where")
                assertTrue(box.right - box.left > 0.05f, "turn $turn: $where")
            }
            f.delete(); out.delete()
        }
    }

    @Test fun pagesThatAlreadyHaveTextAreSkippedAndNothingIsWritten() {
        val out = tmp("skip")
        val r = PdfBoxTools.ocr(report, listOf("eng"), OcrQuality.Fast, true, out)
        assertFalse(r.written); assertFalse(out.exists()); assertTrue(r.pagesSkipped >= 9)
    }

    @Test fun stoppingWritesNothingAndLeavesNoTempFile() {
        val out = tmp("stop"); var calls = 0
        assertFailsWith<CancellationException> { PdfBoxTools.ocr(scan, listOf("eng"), OcrQuality.Fast, true, out, { _, _ -> calls++ }, { calls >= 1 }) }
        assertFalse(out.exists()); assertFalse(File(out.path + ".leaf-tmp").exists())
    }

    @Test fun refusalsArePlain() {
        val out = tmp("refuse")
        val noLang = assertFailsWith<IllegalArgumentException> { PdfBoxTools.ocr(scan, emptyList(), OcrQuality.Fast, true, out) }
        assertTrue(noLang.message!!.contains("at least one language"), noLang.message)
        val unknown = assertFailsWith<IllegalArgumentException> { PdfBoxTools.ocr(scan, listOf("zzz"), OcrQuality.Fast, true, out) }
        assertTrue(unknown.message!!.contains("no language data for zzz"), unknown.message)
        val same = assertFailsWith<IllegalArgumentException> { PdfBoxTools.ocr(scan, listOf("eng"), OcrQuality.Fast, true, scan) }
        assertTrue(same.message!!.contains("cannot replace"), same.message)
    }
}
