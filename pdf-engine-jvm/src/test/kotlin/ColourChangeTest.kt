import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColourChangeTest {
    /** Two pages: a red square on white (left half) and a blue square on the right, with a line of words. */
    private fun coloured(): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            repeat(2) {
                val p = PDPage(PDRectangle(200f, 200f)); d.addPage(p)
                PDPageContentStream(d, p).use { c ->
                    c.setNonStrokingColor(1f, 0f, 0f); c.addRect(20f, 100f, 60f, 60f); c.fill()
                    c.setNonStrokingColor(0f, 0f, 1f); c.addRect(120f, 100f, 60f, 60f); c.fill()
                    c.beginText(); c.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 14f); c.newLineAtOffset(20f, 40f); c.showText("Keep these words"); c.endText()
                }
            }
            d.save(out)
        }
        return out.toByteArray()
    }
    private fun pixel(b: PageBitmap, fx: Float, fy: Float): Triple<Int, Int, Int> {
        val o = ((fy * b.height).toInt() * b.width + (fx * b.width).toInt()) * 4
        return Triple(b.bgra[o].toInt() and 255, b.bgra[o + 1].toInt() and 255, b.bgra[o + 2].toInt() and 255) // R,G,B
    }

    @Test fun greyTakesTheColourOutAndKeepsTheLightness() {
        Pdf.open("c.pdf", coloured()).use { doc ->
            val before = pixel(doc.view.render(0, 200), 0.25f, 0.35f); assertTrue(before.first > 200 && before.second < 40, "red before: $before")
            doc.changeColours(ColourChange.Grey, listOf(0))
            val red = pixel(doc.view.render(0, 200), 0.25f, 0.35f); val blue = pixel(doc.view.render(0, 200), 0.75f, 0.35f); val paper = pixel(doc.view.render(0, 200), 0.5f, 0.9f)
            for (p in listOf(red, blue, paper)) assertTrue(kotlin.math.abs(p.first - p.second) < 6 && kotlin.math.abs(p.second - p.third) < 6, "is a grey: $p")
            assertTrue(paper.first > 240, "white paper stays white: $paper")
            assertTrue(red.first > blue.first, "red is lighter than blue in grey: $red $blue")
            assertTrue(doc.view.text(0).contains("Keep these words"), "the words are still words")
            val untouched = pixel(doc.view.render(1, 200), 0.25f, 0.35f); assertTrue(untouched.first > 200 && untouched.second < 40, "page 2 was not chosen: $untouched")
        }
    }

    @Test fun oppositeColoursTurnPaperBlackAndRedToCyan() {
        Pdf.open("c.pdf", coloured()).use { doc ->
            doc.changeColours(ColourChange.Invert, listOf(0, 1))
            val paper = pixel(doc.view.render(0, 200), 0.5f, 0.9f); val red = pixel(doc.view.render(0, 200), 0.25f, 0.35f)
            assertTrue(paper.first < 15 && paper.second < 15 && paper.third < 15, "paper is black: $paper")
            assertTrue(red.first < 40 && red.second > 200 && red.third > 200, "red is cyan: $red")
            assertTrue(doc.view.text(1).contains("Keep these words"))
        }
    }

    @Test fun itIsTakenOffAgainAndIsOneUndoStep() {
        Pdf.open("c.pdf", coloured()).use { doc ->
            doc.changeColours(ColourChange.Invert, listOf(0, 1)); assertEquals(2, doc.pageMarks().count(PageMarkKind.Colour))
            assertEquals(2, doc.removePageMarks(setOf(PageMarkKind.Colour)))
            val paper = pixel(doc.view.render(0, 200), 0.5f, 0.9f); assertTrue(paper.first > 240, "paper white again: $paper")
            doc.undo(); doc.undo(); assertEquals(0, doc.pageMarks().total)
        }
    }

    @Test fun aTurnedPageStillGetsTheWholePageChanged() {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> d.addPage(PDPage(PDRectangle(200f, 300f)).also { it.rotation = 90 }); d.save(out) }
        Pdf.open("c.pdf", out.toByteArray()).use { doc ->
            doc.changeColours(ColourChange.Invert, listOf(0))
            val b = doc.view.render(0, 300)
            for ((x, y) in listOf(0.02f to 0.02f, 0.98f to 0.02f, 0.02f to 0.98f, 0.98f to 0.98f)) { val p = pixel(b, x, y); assertTrue(p.first < 20, "corner $x,$y black: $p") }
        }
    }
}
