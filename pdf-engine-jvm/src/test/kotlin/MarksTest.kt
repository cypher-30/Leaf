import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MarksTest {
    private fun blank(pages: Int = 3, rotation: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> repeat(pages) { d.addPage(PDPage(PDRectangle(300f, 400f)).also { it.rotation = rotation }) }; d.save(out) }
        return out.toByteArray()
    }

    private fun difference(a: PageBitmap, b: PageBitmap): Double {
        var diff = 0
        for (i in a.bgra.indices step 4) if ((0..2).any { k -> kotlin.math.abs((a.bgra[i + k].toInt() and 255) - (b.bgra[i + k].toInt() and 255)) > 24 }) diff++
        return diff.toDouble() / (a.width * a.height)
    }

    private fun firstHit(doc: PdfDocument, page: Int, text: String): PageRect {
        val hit = doc.view.search(page, text).matches.firstOrNull()
        assertNotNull(hit, "\"$text\" is not on page ${page + 1}; page text is [${doc.view.text(page)}]")
        return hit.rects.first()
    }

    @Test fun pageNumbersReadRightAndStartWhereAsked() {
        Pdf.open("t.pdf", blank(3)).use { doc ->
            doc.addPageNumbers(NumberSpec(style = NumberStyle.PageOf, startAt = 5), listOf(1, 2))
            assertTrue(!doc.view.text(0).contains("Page"), "page 1 was not chosen")
            assertTrue(doc.view.text(1).contains("Page 5 of 6"), doc.view.text(1))
            assertTrue(doc.view.text(2).contains("Page 6 of 6"), doc.view.text(2))
        }
    }

    @Test fun numbersSitWhereAskedAndUprightOnEveryTurn() {
        for (turn in listOf(0, 90, 180, 270)) {
            Pdf.open("t.pdf", blank(1, turn)).use { doc ->
                doc.addPageNumbers(NumberSpec(place = MarkPlace.BottomCentre, style = NumberStyle.Plain, startAt = 7, sizePt = 14f), listOf(0))
                val r = firstHit(doc, 0, "7")
                assertEquals(0.5f, (r.left + r.right) / 2, 0.03f, "turn $turn: centred")
                assertTrue(r.top > 0.8f && r.bottom > 0.9f, "turn $turn: near the bottom, top=${r.top} bottom=${r.bottom}")
                doc.undo()
                doc.addPageNumbers(NumberSpec(place = MarkPlace.TopRight, style = NumberStyle.Plain, startAt = 7, sizePt = 14f), listOf(0))
                val t = firstHit(doc, 0, "7")
                assertTrue(t.bottom < 0.2f && t.top < 0.15f && t.right > 0.85f, "turn $turn: top right, got ${t.right}, ${t.bottom}")
            }
        }
    }

    @Test fun headerAndFooterFillInPageDateAndFileName() {
        Pdf.open("Garden notes.pdf", blank(3)).use { doc ->
            doc.addHeaderFooter(HeaderFooterSpec(headerLeft = "{file}", headerRight = "{date}", footerCentre = "{page} of {pages}"), listOf(0, 1, 2))
            assertTrue(doc.view.text(0).contains("Garden notes"), doc.view.text(0))
            assertTrue(doc.view.text(2).contains("3 of 3"), doc.view.text(2))
            val year = java.time.LocalDate.now().year.toString()
            assertTrue(doc.view.text(1).contains(year), doc.view.text(1))
            val left = firstHit(doc, 0, "Garden notes"); assertTrue(left.left < 0.15f && left.bottom < 0.1f)
            val foot = firstHit(doc, 2, "3 of 3"); assertTrue(foot.top > 0.9f)
        }
    }

    @Test fun aWatermarkChangesThePageAndRemovingItBringsTheOldPageBack() {
        Pdf.open("t.pdf", blank(3)).use { doc ->
            val before = doc.view.render(0, 300)
            doc.addWatermark(WatermarkSpec("CONFIDENTIAL", opacity = 0.5f, colour = 0xB4372B), listOf(0, 1))
            assertEquals(2, doc.pageMarks().count(PageMarkKind.Watermark))
            assertTrue(difference(before, doc.view.render(0, 300)) > 0.01, "the watermark should be visible")
            assertEquals(0f, 0f); assertTrue(doc.view.text(2).isBlank(), "page 3 was not chosen")
            assertEquals(2, doc.removePageMarks(setOf(PageMarkKind.Watermark)))
            assertEquals(0, doc.pageMarks().total)
            assertTrue(difference(before, doc.view.render(0, 300)) < 0.001, "the page should look as it did")
            doc.undo()
            assertEquals(2, doc.pageMarks().count(PageMarkKind.Watermark))
        }
    }

    @Test fun aWatermarkStaysInsideTheDrawnPageOnEveryTurn() {
        for (turn in listOf(0, 90, 180, 270)) for (diagonal in listOf(true, false)) {
            Pdf.open("t.pdf", blank(1, turn)).use { doc ->
                doc.addWatermark(WatermarkSpec("DRAFT", scale = 1f, opacity = 1f, colour = 0x000000, diagonal = diagonal), listOf(0))
                val img = doc.view.render(0, 300)
                var l = img.width; var t = img.height; var r = -1; var b = -1
                for (y in 0 until img.height) for (x in 0 until img.width) if ((img.bgra[(y * img.width + x) * 4].toInt() and 255) < 100) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
                assertTrue(r >= 0, "turn $turn: nothing drawn")
                assertTrue(l > 0 && t > 0 && r < img.width - 1 && b < img.height - 1, "turn $turn diagonal=$diagonal: runs off the page ($l,$t,$r,$b of ${img.width}x${img.height})")
                val cx = (l + r) / 2f / img.width; val cy = (t + b) / 2f / img.height
                assertEquals(0.5f, cx, 0.06f, "turn $turn: centred across"); assertEquals(0.5f, cy, 0.06f, "turn $turn: centred down")
                if (diagonal) assertTrue((r - l) > 0.5f * img.width && (b - t) > 0.3f * img.height, "turn $turn: a diagonal word spans the page")
            }
        }
    }

    @Test fun removingOneKindLeavesTheOthers() {
        Pdf.open("t.pdf", blank(2)).use { doc ->
            doc.addPageNumbers(NumberSpec(), listOf(0, 1)); doc.addHeaderFooter(HeaderFooterSpec(headerCentre = "Top words", footerLeft = "Bottom words"), listOf(0, 1)); doc.addWatermark(WatermarkSpec("COPY"), listOf(0))
            val s = doc.pageMarks()
            assertEquals(2, s.count(PageMarkKind.Numbers)); assertEquals(2, s.count(PageMarkKind.Header)); assertEquals(2, s.count(PageMarkKind.Footer)); assertEquals(1, s.count(PageMarkKind.Watermark))
            doc.removePageMarks(setOf(PageMarkKind.Header, PageMarkKind.Watermark))
            val after = doc.pageMarks()
            assertEquals(0, after.count(PageMarkKind.Header)); assertEquals(0, after.count(PageMarkKind.Watermark)); assertEquals(2, after.count(PageMarkKind.Numbers)); assertEquals(2, after.count(PageMarkKind.Footer))
            assertTrue(doc.view.text(0).contains("Bottom words") && doc.view.text(0).contains("Page 1 of 2") && !doc.view.text(0).contains("Top words"))
        }
    }

    @Test fun marksSurviveSaveAndReload() {
        val dir = File.createTempFile("marks", "").apply { delete(); mkdirs() }
        try {
            Pdf.open("t.pdf", blank(2)).use { doc ->
                doc.addPageNumbers(NumberSpec(), listOf(0, 1)); doc.addWatermark(WatermarkSpec("DRAFT"), listOf(1))
                val copy = File(dir, "c.pdf"); doc.saveCopy(copy)
                Pdf.open(copy).use { re -> assertEquals(2, re.pageMarks().count(PageMarkKind.Numbers)); assertEquals(1, re.pageMarks().count(PageMarkKind.Watermark)); assertEquals(3, re.removePageMarks(PageMarkKind.entries.toSet())) }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun badInputIsRefusedInPlainWordsAndChangesNothing() {
        Pdf.open("t.pdf", blank(1)).use { doc ->
            fun msg(f: () -> Unit) = runCatching(f).exceptionOrNull()?.message.orEmpty()
            assertTrue(msg { doc.addWatermark(WatermarkSpec("   "), listOf(0)) }.contains("Type the words"))
            assertTrue(msg { doc.addWatermark(WatermarkSpec("机密"), listOf(0)) }.contains("cannot write the character"))
            assertTrue(msg { doc.addHeaderFooter(HeaderFooterSpec(), listOf(0)) }.contains("at least one"))
            assertTrue(msg { doc.addHeaderFooter(HeaderFooterSpec(headerLeft = "A very long piece of words that will meet the middle", headerCentre = "and another long piece of words here", sizePt = 14f), listOf(0)) }.contains("too wide"))
            assertTrue(msg { doc.addPageNumbers(NumberSpec(), emptyList()) }.contains("at least one page"))
            assertTrue(msg { doc.addPageNumbers(NumberSpec(), listOf(5)) }.contains("not in this document"))
            assertEquals(0, doc.pageMarks().total); assertTrue(!doc.canUndo)
        }
    }
}
