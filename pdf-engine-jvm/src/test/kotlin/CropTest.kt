import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CropTest {
    /** Pages 300 x 400 points with a black 60 x 60 square whose lower left corner is at (60, 100); optionally turned, cropped, or holding a link over the square. */
    private fun sample(pages: Int = 2, rotation: Int = 0, link: Boolean = false, cropBox: PDRectangle? = null, outside: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            repeat(pages) {
                val page = PDPage(PDRectangle(300f, 400f)).also { p -> p.rotation = rotation; cropBox?.let { p.cropBox = it } }
                d.addPage(page)
                PDPageContentStream(d, page).use { cs ->
                    cs.setNonStrokingColor(Color.BLACK); cs.addRect(60f, 100f, 60f, 60f); cs.fill()
                    if (outside) { cs.addRect(0f, 300f, 300f, 100f); cs.fill() }
                }
                if (link) page.annotations.add(PDAnnotationLink().also { l -> l.rectangle = PDRectangle(60f, 100f, 60f, 60f); l.action = org.apache.pdfbox.pdmodel.interactive.action.PDActionURI().also { u -> u.uri = "https://example.org/" }; l.borderStyle = org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().also { b -> b.width = 0f } })
            }
            d.save(out)
        }
        return out.toByteArray()
    }

    private fun size(doc: PdfDocument, i: Int = 0) = doc.view.pageSize(i).let { it.widthPt to it.heightPt }

    private fun assertNear(expected: Float, actual: Float, tol: Float, what: String) = assertTrue(kotlin.math.abs(expected - actual) <= tol, "$what: expected about $expected, got $actual")

    /** Where the black square sits on page [i] as drawn, as margins in points on the page as shown. */
    private fun ink(doc: PdfDocument, i: Int = 0) = assertNotNull(
        leaf.pdf.jvm.PdfContentBounds.margins(doc.view, i, 0f), "nothing drawn on page ${i + 1}",
    )

    @Test fun cropHidesTheEdgesAndResetBringsThemBack() {
        Pdf.open("t.pdf", sample()).use { doc ->
            doc.cropPages(PageMargins(left = 40f, top = 30f, right = 20f, bottom = 10f), listOf(0))
            val (w, h) = size(doc, 0)
            assertNear(240f, w, 0.6f, "width of page 1"); assertNear(360f, h, 0.6f, "height of page 1")
            assertEquals(listOf(300f to 400f), listOf(size(doc, 1)), "page 2 was not chosen")
            assertEquals(listOf(0), doc.croppedPages())
            // the square is 20 points further left of the new edge than it was, and 30 higher up the page (its top edge was 240 from the top)
            val m = ink(doc, 0)
            assertNear(60f - 40f, m.left, 2f, "left gap"); assertNear(240f - 30f, m.top, 2f, "top gap")
            assertEquals(1, doc.resetCrop(listOf(0, 1)))
            assertEquals(300f to 400f, size(doc, 0)); assertTrue(doc.croppedPages().isEmpty())
            doc.undo()
            assertEquals(listOf(0), doc.croppedPages(), "undo of the reset brings the crop back")
            doc.undo()
            assertTrue(doc.croppedPages().isEmpty())
            assertEquals(300f to 400f, size(doc, 0))
        }
    }

    @Test fun cropOnATurnedPageCutsTheSidesYouSee() {
        for (turn in listOf(90, 180, 270)) Pdf.open("t.pdf", sample(1, turn)).use { doc ->
            val before = ink(doc, 0); val (w0, h0) = size(doc, 0)
            doc.cropPages(PageMargins(left = 30f), listOf(0))
            val (w, h) = size(doc, 0)
            assertNear(w0 - 30f, w, 0.6f, "turn $turn width"); assertNear(h0, h, 0.6f, "turn $turn height")
            val after = ink(doc, 0)
            assertNear(before.left - 30f, after.left, 2f, "turn $turn: the left gap shrinks by what was cut from the left")
            assertNear(before.right, after.right, 2f, "turn $turn: the right gap is unchanged")
            assertNear(before.top, after.top, 2f, "turn $turn: the top gap is unchanged")
        }
    }

    @Test fun cropRefusesToLeaveAlmostNothingAndChangesNothing() {
        Pdf.open("t.pdf", sample()).use { doc ->
            val e = assertFailsWith<IllegalArgumentException> { doc.cropPages(PageMargins(left = 150f, right = 140f), listOf(0, 1)) }
            assertTrue(e.message!!.contains("almost empty"), e.message)
            assertEquals(300f to 400f, size(doc, 0)); assertEquals(300f to 400f, size(doc, 1)); assertTrue(!doc.canUndo)
        }
    }

    @Test fun cropToContentTrimsToWhatIsDrawnPlusPadding() {
        Pdf.open("t.pdf", sample(3)).use { doc ->
            // page 3 is emptied by cropping it to a part that holds nothing, then cannot be trimmed
            doc.cropPages(PageMargins(left = 150f), listOf(2))
            assertEquals(2, doc.cropToContent(listOf(0, 1, 2), 10f))
            val (w, h) = size(doc, 0)
            assertNear(60f + 20f, w, 3f, "width: the square is 60 wide plus 10 each side"); assertNear(60f + 20f, h, 3f, "height")
            val m = ink(doc, 0)
            assertNear(10f, m.left, 2.5f, "padding left"); assertNear(10f, m.top, 2.5f, "padding top")
        }
    }

    @Test fun resizeFitsTheContentsAndMovesLinksWithThem() {
        Pdf.open("t.pdf", sample(2, link = true)).use { doc ->
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt, ResizeFit.Fit), listOf(0))
            val (w, h) = size(doc, 0)
            assertNear(PaperSize.A4.widthPt, w, 0.6f, "A4 width"); assertNear(PaperSize.A4.heightPt, h, 0.6f, "A4 height")
            assertEquals(300f to 400f, size(doc, 1), "page 2 was not chosen")
            val s = minOf(PaperSize.A4.widthPt / 300f, PaperSize.A4.heightPt / 400f)
            val m = ink(doc, 0)
            assertNear(60f * s, m.left, 3f, "left gap"); assertNear((h - 400f * s) / 2f + 240f * s, m.top, 3f, "top gap")
            val box = assertNotNull(doc.view.links(0).firstOrNull(), "the link is still on the page")
            assertNear(m.left / w, box.left, 0.01f, "link left"); assertNear(m.top / h, box.top, 0.01f, "link top")
            assertNear(1f - m.right / w, box.right, 0.01f, "link right"); assertNear(1f - m.bottom / h, box.bottom, 0.01f, "link bottom")
            doc.undo()
            assertEquals(300f to 400f, size(doc, 0))
        }
    }

    @Test fun resizeCanKeepTheContentsTheSameSize() {
        Pdf.open("t.pdf", sample(1)).use { doc ->
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt, ResizeFit.Keep), listOf(0))
            val m = ink(doc, 0)
            assertNear(60f + (PaperSize.A4.widthPt - 300f) / 2f, m.left, 3f, "left gap")
            assertNear(240f + (PaperSize.A4.heightPt - 400f) / 2f, m.top, 3f, "top gap")
        }
    }

    @Test fun aLandscapePageStaysLandscapeAndTurnedPagesWork() {
        for (turn in listOf(0, 90, 270)) Pdf.open("t.pdf", sample(1, turn)).use { doc ->
            val (w0, h0) = size(doc, 0)
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt), listOf(0))
            val (w, h) = size(doc, 0)
            assertEquals(w0 > h0, w > h, "turn $turn: direction kept")
            assertNear(maxOf(w, h), PaperSize.A4.heightPt, 0.6f, "turn $turn: long side"); assertNear(minOf(w, h), PaperSize.A4.widthPt, 0.6f, "turn $turn: short side")
            val s = minOf(w / w0, h / h0)
            val before = Pdf.open("o.pdf", sample(1, turn)).use { o -> leaf.pdf.jvm.PdfContentBounds.margins(o.view, 0, 0f)!! }
            val after = ink(doc, 0)
            assertNear(before.left * s, after.left - (w - w0 * s) / 2f, 3f, "turn $turn: the contents moved with the page")
        }
        Pdf.open("t.pdf", sample(1)).use { doc ->
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt, matchDirection = false), listOf(0))
            assertNear(PaperSize.A4.widthPt, size(doc, 0).first, 0.6f, "kept as it was asked")
        }
        Pdf.open("t.pdf", sample(1, rotation = 90)).use { doc ->
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt, matchDirection = false), listOf(0))
            assertNear(PaperSize.A4.widthPt, size(doc, 0).first, 0.6f, "a turned page is exactly as asked when direction is not matched")
        }
    }

    @Test fun resizeDoesNotLetHiddenEdgesShowThrough() {
        // the black bar across the top (y 300..400) is outside the crop box (y 0..300) and must stay hidden when the paper gets bigger
        Pdf.open("t.pdf", sample(1, cropBox = PDRectangle(0f, 0f, 300f, 300f), outside = true)).use { doc ->
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt, ResizeFit.Keep), listOf(0))
            val m = ink(doc, 0)
            assertTrue(m.top > 100f, "nothing may be drawn at the top; the first ink starts ${m.top} points down")
        }
    }

    @Test fun savedCopyKeepsTheNewSizeAndSavedCopyOfACropReopensCropped() {
        val dir = java.nio.file.Files.createTempDirectory("leaf-crop").toFile()
        try {
            Pdf.open("t.pdf", sample(2)).use { doc ->
                doc.cropPages(PageMargins(10f, 10f, 10f, 10f), listOf(1))
                doc.resizePages(ResizeSpec(PaperSize.A5.widthPt, PaperSize.A5.heightPt), listOf(0))
                doc.saveCopy(File(dir, "out.pdf"))
            }
            Pdf.open(File(dir, "out.pdf")).use { doc ->
                assertNear(PaperSize.A5.widthPt, size(doc, 0).first, 0.6f, "A5 after reload")
                assertNear(280f, size(doc, 1).first, 0.6f, "cropped page after reload")
                assertEquals(listOf(1), doc.croppedPages())
            }
        } finally { dir.deleteRecursively() }
    }
}
