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
import leaf.pdf.mmToPoints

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
            // the 10 points of padding are white and the square fills the rest: look at the picture of the page
            val b = doc.view.render(0, 160); val scale = b.width / w
            fun dark(xPt: Float, yPt: Float) = (b.bgra[((yPt * scale).toInt() * b.width + (xPt * scale).toInt()) * 4].toInt() and 255) < 100
            assertTrue(!dark(4f, 4f) && !dark(w - 4f, h - 4f), "the padding at the corners is white")
            assertTrue(dark(w / 2f, h / 2f) && dark(14f, 14f), "the square starts about 10 points in")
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

    @Test fun aNoteOrLinkSharedByTwoPagesIsMovedOnlyOnce() {
        // a copied page shares the original's annotations: both pages point at the one link
        val bytes = ByteArrayOutputStream().also { out ->
            PDDocument().use { d ->
                val link = PDAnnotationLink().also { l ->
                    l.rectangle = PDRectangle(60f, 100f, 60f, 60f); l.action = org.apache.pdfbox.pdmodel.interactive.action.PDActionURI().also { u -> u.uri = "https://example.org/" }
                    l.borderStyle = org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().also { b -> b.width = 0f }
                    l.cosObject.isDirect = false
                }
                repeat(2) {
                    val page = PDPage(PDRectangle(300f, 400f)); d.addPage(page)
                    PDPageContentStream(d, page).use { cs -> cs.setNonStrokingColor(Color.BLACK); cs.addRect(60f, 100f, 60f, 60f); cs.fill() }
                    page.annotations.add(link)
                }
                d.save(out)
            }
        }.toByteArray()
        Pdf.open("t.pdf", bytes).use { doc ->
            doc.resizePages(ResizeSpec(PaperSize.A4.widthPt, PaperSize.A4.heightPt, ResizeFit.Fit), listOf(0, 1))
            for (p in 0..1) {
                val (w, h) = size(doc, p); val m = ink(doc, p)
                val box = assertNotNull(doc.view.links(p).firstOrNull(), "page ${p + 1}: the link is still there")
                assertNear(m.left / w, box.left, 0.01f, "page ${p + 1}: link left"); assertNear(m.top / h, box.top, 0.01f, "page ${p + 1}: link top")
            }
        }
    }

    @Test fun numbersAddedToACroppedPageLandInsideIt() {
        Pdf.open("t.pdf", sample(3)).use { doc ->
            val edge = mmToPoints(20f)
            doc.cropPages(PageMargins(edge, edge, edge, edge), listOf(0, 1, 2))
            doc.addPageNumbers(NumberSpec(style = NumberStyle.Plain, startAt = 1), listOf(0, 1, 2))
            val hit = assertNotNull(doc.view.search(0, "1").matches.firstOrNull(), "the number is on the cropped page: [${doc.view.text(0)}]").rects.first()
            assertTrue(hit.left in 0f..1f && hit.right in 0f..1f && hit.top in 0f..1f && hit.bottom in 0f..1f, "inside the page: ${hit.left} ${hit.top} ${hit.right} ${hit.bottom}")
            assertTrue(hit.bottom > 0.85f, "near the bottom of the cropped page, not lost in the hidden strip: ${hit.bottom}")
            // and saying the words of the cropped page leaves the page numbers out as running text
            val dir = java.nio.file.Files.createTempDirectory("leaf-crop-text").toFile()
            try {
                val src = File(dir, "cropped.pdf"); doc.saveCopy(src)
                val target = File(dir, "out.txt")
                leaf.pdf.jvm.PdfTextExport.export(src, listOf(0, 1, 2), TextFormat.Text, TextExportOptions(pageMarkers = false), target, { _, _ -> }, { false })
                val text = target.readText()
                assertTrue(!Regex("(?m)^[123]$").containsMatchIn(text), "the page numbers are left out of the words: [$text]")
            } finally { dir.deleteRecursively() }
        }
    }

    @Test fun trimmingAScanIgnoresSpecksAndLooksOnlyAtWhatIsPrinted() {
        val scan = File("../testdata/leaf-test-3-scan.pdf")
        Pdf.open(scan).use { doc ->
            val (w0, h0) = size(doc, 0)
            val trimmed = doc.cropToContent((0 until doc.view.pageCount).toList(), mmToPoints(5f))
            val (w, h) = size(doc, 0)
            println("SCAN TRIM: $trimmed of ${doc.view.pageCount} pages trimmed; page 1 is $w x $h, was $w0 x $h0")
            assertTrue(trimmed >= 1, "at least one scanned page is trimmed (got $trimmed)")
            assertTrue(w <= w0 + 0.5f && h <= h0 + 0.5f && w >= 100f && h >= 100f, "page 1 is still a usable page: $w x $h from $w0 x $h0")
        }
        // a lone speck in a corner and a thin dark edge must not hold the trim back
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val page = PDPage(PDRectangle(300f, 400f)); d.addPage(page)
            PDPageContentStream(d, page).use { cs ->
                cs.setNonStrokingColor(Color.BLACK); cs.addRect(100f, 150f, 80f, 40f); cs.fill()
                cs.addRect(2f, 396f, 1f, 1f); cs.fill() // one speck near the top left corner
                cs.addRect(0f, 0f, 300f, 0.4f); cs.fill() // a hairline along the bottom edge
            }
            d.save(out)
        }
        Pdf.open("t.pdf", out.toByteArray()).use { doc ->
            assertEquals(1, doc.cropToContent(listOf(0), 5f))
            val (w, h) = size(doc, 0)
            assertTrue(w < 130f && h < 90f, "trimmed to the 80 x 40 block, not held back by the speck or the hairline: $w x $h")
        }
    }

    @Test fun aCropBoxHandedDownByThePageTreeCountsAndCanBeBroughtBack() {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            repeat(2) { d.addPage(PDPage(PDRectangle(300f, 400f))) }
            d.pages.cosObject.setItem(COSName.CROP_BOX, PDRectangle(20f, 20f, 200f, 300f))
            d.save(out)
        }
        Pdf.open("t.pdf", out.toByteArray()).use { doc ->
            assertEquals(200f to 300f, size(doc, 0)); assertEquals(listOf(0, 1), doc.croppedPages())
            assertEquals(1, doc.resetCrop(listOf(0)))
            assertEquals(300f to 400f, size(doc, 0), "the edges are back"); assertEquals(200f to 300f, size(doc, 1), "page 2 was not chosen")
            assertEquals(listOf(1), doc.croppedPages())
        }
    }
}
