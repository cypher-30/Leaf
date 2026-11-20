import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SheetsTest {
    private fun numbered(n: Int, rotation: Int = 0, w: Float = 300f, h: Float = 400f): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            for (i in 1..n) {
                val p = PDPage(PDRectangle(w, h)).also { it.rotation = rotation }; d.addPage(p)
                PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 40f); c.newLineAtOffset(60f, 180f); c.showText("P$i"); c.endText() }
            }
            d.save(out)
        }
        return out.toByteArray()
    }
    private fun words(doc: PdfDocument, page: Int) = doc.view.text(page).split(Regex("\\s+")).filter { it.startsWith("P") }

    /** F043: one long page, pages top to bottom at their own size; shrunk only past the 200-inch limit; one undo step. */
    @Test fun allPagesOnOneLongPage() {
        Pdf.open("s.pdf", numbered(5)).use { doc ->
            doc.joinIntoOnePage(0f)
            assertEquals(1, doc.view.pageCount); assertEquals(listOf("P1", "P2", "P3", "P4", "P5"), Regex("P[0-9]+").findAll(doc.view.text(0)).map { it.value }.toList(), "top to bottom")
            val s = doc.view.pageSize(0); assertEquals(300f, s.widthPt, 0.5f); assertEquals(2000f, s.heightPt, 0.5f)
            doc.undo(); assertEquals(5, doc.view.pageCount)
        }
        Pdf.open("long.pdf", numbered(60)).use { doc -> // 60 x 400 = 24000 points: shrunk to 14400
            doc.joinIntoOnePage(0f)
            val s = doc.view.pageSize(0); assertEquals(14400f, s.heightPt, 1f); assertEquals(180f, s.widthPt, 1f)
            assertEquals((1..60).map { "P$it" }, Regex("P[0-9]+").findAll(doc.view.text(0)).map { it.value }.toList())
        }
        Pdf.open("one.pdf", numbered(1)).use { doc -> assertTrue(runCatching { doc.joinIntoOnePage(0f) }.exceptionOrNull()!!.message!!.contains("only one page")) }
    }

    @Test fun twoUpPutsTwoPagesOnEachSheetInReadingOrder() {
        Pdf.open("s.pdf", numbered(5)).use { doc ->
            doc.arrangeSheets(SheetSpec(cols = 2, rows = 1))
            assertEquals(3, doc.view.pageCount)
            assertEquals(listOf("P1", "P2"), words(doc, 0)); assertEquals(listOf("P3", "P4"), words(doc, 1)); assertEquals(listOf("P5"), words(doc, 2))
            val s = doc.view.pageSize(0); assertTrue(s.widthPt > s.heightPt, "landscape A4")
            assertTrue(kotlin.math.abs(s.widthPt - 841.89f) < 1f, "${s.widthPt}")
        }
    }

    @Test fun fourUpWithAGridPutsEachPageInItsOwnCell() {
        Pdf.open("s.pdf", numbered(4)).use { doc ->
            doc.arrangeSheets(SheetSpec(cols = 2, rows = 2, landscape = false, paper = SheetPaper.Letter))
            assertEquals(1, doc.view.pageCount); assertEquals(setOf("P1", "P2", "P3", "P4"), words(doc, 0).toSet())
            val p1 = doc.view.search(0, "P1").matches.single().rects.first(); val p4 = doc.view.search(0, "P4").matches.single().rects.first()
            assertTrue(p1.left < 0.5f && p1.top < 0.5f, "P1 top left"); assertTrue(p4.left > 0.4f && p4.top > 0.5f, "P4 bottom right: ${p4.left},${p4.top}")
        }
    }

    @Test fun turnedSourcePagesStayUprightOnTheSheet() {
        Pdf.open("s.pdf", numbered(2, rotation = 90)).use { doc ->
            doc.arrangeSheets(SheetSpec(cols = 2, rows = 1, paper = SheetPaper.Same, landscape = false))
            val hit = doc.view.search(0, "P1").matches
            assertEquals(1, hit.size, "the words are found, so they are not lost: ${doc.view.text(0)}")
        }
    }

    @Test fun aBookletReadsInOrderWhenFolded() {
        Pdf.open("s.pdf", numbered(6)).use { doc ->
            doc.makeBooklet(SheetPaper.A4)
            assertEquals(4, doc.view.pageCount, "6 pages pad to 8: two sheets, four sides")
            assertEquals(listOf("P1"), words(doc, 0)); assertEquals(listOf("P2"), words(doc, 1)); assertEquals(listOf("P6", "P3"), words(doc, 2)); assertEquals(listOf("P4", "P5"), words(doc, 3))
        }
    }

    @Test fun combiningIsOneUndoStepAndBadSettingsAreRefused() {
        Pdf.open("s.pdf", numbered(4)).use { doc ->
            doc.arrangeSheets(SheetSpec(cols = 2, rows = 2)); assertTrue(doc.canUndo); doc.undo(); assertEquals(4, doc.view.pageCount)
            assertFailsWith<IllegalArgumentException> { doc.arrangeSheets(SheetSpec(cols = 7, rows = 1)) }
            assertFailsWith<IllegalArgumentException> { doc.arrangeSheets(SheetSpec(cols = 6, rows = 6, marginPt = 100f, gapPt = 60f)) }
            assertEquals(4, doc.view.pageCount, "nothing changed")
        }
    }

    @Test fun anOverlayLandsOnTheChosenPagesInFrontOrBehind() {
        val dir = Files.createTempDirectory("leaf-overlay").toFile()
        val top = File(dir, "stamp.pdf").also { f -> PDDocument().use { d -> val p = PDPage(PDRectangle(300f, 400f)); d.addPage(p); PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 30f); c.newLineAtOffset(40f, 300f); c.showText("DRAFT"); c.endText() }; d.save(f) } }
        Pdf.open("s.pdf", numbered(3)).use { doc ->
            doc.overlayPdf(top, behind = false, pages = listOf(0, 2), repeat = true)
            assertTrue(doc.view.text(0).contains("DRAFT") && doc.view.text(0).contains("P1")); assertTrue(!doc.view.text(1).contains("DRAFT")); assertTrue(doc.view.text(2).contains("DRAFT"), "the one page repeats")
            val hit = doc.view.search(0, "DRAFT").matches.single().rects.first(); assertTrue(hit.left in 0.05f..0.25f && hit.top in 0.15f..0.3f, "same place: ${hit.left},${hit.top}")
        }
        Pdf.open("s.pdf", numbered(2)).use { doc -> doc.overlayPdf(top, behind = false, pages = listOf(0, 1), repeat = false); assertTrue(doc.view.text(0).contains("DRAFT")); assertTrue(!doc.view.text(1).contains("DRAFT"), "no repeat: only page 1") }
        Pdf.open("s.pdf", numbered(1, rotation = 90)).use { doc -> doc.overlayPdf(top, behind = true, pages = listOf(0), repeat = false); assertTrue(doc.view.search(0, "DRAFT").matches.isNotEmpty(), "found on a turned page") }
        Pdf.open("s.pdf", numbered(1)).use { doc ->
            assertFailsWith<IllegalArgumentException> { doc.overlayPdf(File(dir, "missing.pdf"), false, listOf(0), false) }
            assertTrue(!doc.canUndo)
        }
    }
}
