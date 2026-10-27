import leaf.pdf.TextEditKind
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.util.Matrix
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Changing a line of text in place (F019): same font when it can, an honest redraw when it cannot, one undo step each. */
class TextEditTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir() = Files.createTempDirectory("leaf-textedit").toFile().also { it.deleteOnExit() }
    private fun copyOfReport() = File(dir(), "report.pdf").also { report.copyTo(it) }
    private fun textOf(f: File, page: Int = 0): String = Loader.loadPDF(f).use { d -> PDFTextStripper().also { it.startPage = page + 1; it.endPage = page + 1 }.getText(d) }

    /** A one-page PDF drawn with the standard Helvetica (not embedded) so nothing depends on the report's fonts. */
    private fun simple(block: (PDDocument, PDPageContentStream) -> Unit): File {
        val f = File(dir(), "simple.pdf")
        PDDocument().use { d ->
            val p = PDPage(); d.addPage(p)
            PDPageContentStream(d, p).use { cs -> block(d, cs) }
            d.save(f)
        }
        return f
    }

    private val helv get() = PDType1Font(Standard14Fonts.FontName.HELVETICA)

    @Test fun theTitleOfTheReportIsFoundWithItsFontSizeAndPlace() {
        Pdf.open(copyOfReport()).use { d ->
            val runs = d.view.textRuns(0)
            val title = runs.first { it.text == "The Honey Bee" }
            assertTrue(title.editable); assertEquals(null, title.why)
            assertTrue(title.fontName.startsWith("Calibri"), title.fontName); assertEquals(40f, title.fontSize)
            assertTrue(title.rect.left in 0f..1f && title.rect.right in 0f..1f && title.rect.top < title.rect.bottom, "a box on the page, top above bottom")
            assertTrue(runs.size >= 4)
            assertEquals("Georgia Italic", runs.first { it.text.startsWith("a field guide") }.fontName.let { if (it.startsWith("Georgia")) "Georgia Italic" else it })
        }
    }

    @Test fun lettersThePdfAlreadyHasAreChangedInItsOwnFontAndOnlyThatLineMoves() {
        val f = copyOfReport()
        Pdf.open(f).use { d ->
            val before = d.view.textRuns(0)
            val title = before.first { it.text == "The Honey Bee" }
            val chk = d.view.checkTextEdit(0, title.id, "The Bee Honey")
            assertEquals(TextEditKind.SameFont, chk.kind, chk.message); assertEquals("", chk.missing)
            d.editText(0, title.id, "The Bee Honey", redraw = false)
            val after = d.view.textRuns(0)
            assertTrue(after.any { it.text == "The Bee Honey" && it.fontName == title.fontName && it.fontSize == title.fontSize }, "same font and size")
            assertEquals(before.filter { it.id != title.id }.map { it.text }, after.filter { it.text != "The Bee Honey" }.map { it.text }, "every other line is untouched")
            assertTrue(d.canUndo, "one undo step")
            d.save()
        }
        assertTrue(textOf(f).contains("The Bee Honey")); assertFalse(textOf(f).contains("The Honey Bee"), "the old words are gone from the file, not covered")
    }

    @Test fun aLetterTheSubsetLacksAsksForARedrawAndNeverDoesItWithoutAgreement() {
        val f = copyOfReport()
        Pdf.open(f).use { d ->
            val title = d.view.textRuns(0).first { it.text == "The Honey Bee" }
            val chk = d.view.checkTextEdit(0, title.id, "The Honey Bee Café")
            assertEquals(TextEditKind.Redraw, chk.kind, chk.message)
            assertTrue("é" in chk.missing); assertNotNull(chk.replacementFont); assertTrue(chk.replacementFont!!.startsWith("Calibri"), chk.replacementFont)
            assertTrue(chk.message.contains("\"é\"") && chk.message.contains("old text is removed"), chk.message)
            val e = assertFailsWith<IllegalStateException> { d.editText(0, title.id, "The Honey Bee Café", redraw = false) }
            assertTrue(e.message!!.contains("agreement"), e.message)
            assertFalse(d.canUndo, "a refused change leaves nothing to undo")
            d.editText(0, title.id, "The Honey Bee Café", redraw = true)
            assertTrue(d.view.textRuns(0).any { it.text == "The Honey Bee Café" })
            d.save()
        }
        val text = textOf(f)
        assertTrue(text.contains("The Honey Bee Café"))
        assertEquals(1, Regex("The Honey").findAll(text).count(), "the old title was removed, not left under the new one")
    }

    @Test fun undoBringsTheOldLineBackAndRedoTheNewOne() {
        Pdf.open(copyOfReport()).use { d ->
            val title = d.view.textRuns(0).first { it.text == "The Honey Bee" }
            d.editText(0, title.id, "The Bee", redraw = false)
            assertTrue(d.view.textRuns(0).none { it.text == "The Honey Bee" })
            d.undo(); assertTrue(d.view.textRuns(0).any { it.text == "The Honey Bee" }); assertFalse(d.dirty)
            d.redo(); assertTrue(d.view.textRuns(0).any { it.text == "The Bee" })
        }
    }

    @Test fun changesThatCannotBeMadeAreRefusedInPlainWords() {
        Pdf.open(copyOfReport()).use { d ->
            val title = d.view.textRuns(0).first { it.text == "The Honey Bee" }
            val lines = d.view.checkTextEdit(0, title.id, "one\ntwo"); assertEquals(TextEditKind.Impossible, lines.kind); assertTrue(lines.message.contains("line breaks"))
            val gone = d.view.checkTextEdit(0, "t99999", "x"); assertEquals(TextEditKind.Impossible, gone.kind); assertTrue(gone.message.contains("Click it again"))
            assertFailsWith<IllegalArgumentException> { d.editText(0, "t99999", "x", redraw = true) }
            assertFalse(d.canUndo)
        }
    }

    @Test fun twoShowsOnOneLineAreOneLineToEditAndTheNextLineDoesNotMove() {
        val f = simple { _, cs ->
            cs.beginText(); cs.setFont(helv, 12f); cs.newLineAtOffset(72f, 700f)
            cs.showText("Hello"); cs.showText(" world")        // two Tj in a row, no move between
            cs.newLineAtOffset(0f, -20f); cs.showText("Second line stays"); cs.endText()
        }
        Pdf.open(f).use { d ->
            val runs = d.view.textRuns(0)
            assertEquals(listOf("Hello world", "Second line stays"), runs.map { it.text }, "the two shows read as one line")
            val before = runs[1].rect
            d.editText(0, runs[0].id, "Goodbye everyone", redraw = false)
            val after = d.view.textRuns(0)
            assertEquals(listOf("Goodbye everyone", "Second line stays"), after.map { it.text })
            assertEquals(before.left, after[1].rect.left, 0.0005f); assertEquals(before.top, after[1].rect.top, 0.0005f)
        }
    }

    @Test fun aLineNotDrawableInTheStandardFontIsRedrawnInAFontFromThisPc() {
        val f = simple { _, cs -> cs.beginText(); cs.setFont(helv, 14f); cs.newLineAtOffset(72f, 700f); cs.showText("Plain words"); cs.endText() }
        Pdf.open(f).use { d ->
            val run = d.view.textRuns(0).single()
            val chk = d.view.checkTextEdit(0, run.id, "Zażółć gęślą")
            assertEquals(TextEditKind.Redraw, chk.kind, chk.message); assertEquals("Arial", chk.replacementFont)
            d.editText(0, run.id, "Zażółć gęślą", redraw = true)
            assertEquals("Zażółć gęślą", d.view.textRuns(0).single().text)
            d.save()
        }
        assertTrue(textOf(f).contains("Zażółć gęślą")); assertFalse(textOf(f).contains("Plain words"))
    }

    @Test fun hiddenTextAndTurnedTextAreHandledHonestly() {
        val f = simple { _, cs ->
            cs.beginText(); cs.setFont(helv, 12f); cs.setRenderingMode(RenderingMode.NEITHER); cs.newLineAtOffset(72f, 700f); cs.showText("hidden layer"); cs.endText()
            cs.beginText(); cs.setFont(helv, 12f); cs.setRenderingMode(RenderingMode.FILL); cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(30.0), 100f, 400f)); cs.showText("tilted words"); cs.endText()
        }
        Pdf.open(f).use { d ->
            val runs = d.view.textRuns(0)
            assertEquals(listOf("tilted words"), runs.map { it.text }, "invisible text is not offered")
            assertFalse(runs[0].editable); assertTrue(runs[0].why!!.contains("turned or slanted"), runs[0].why)
            assertEquals(TextEditKind.Impossible, d.view.checkTextEdit(0, runs[0].id, "x").kind)
        }
    }

    @Test fun aLongerLineIsFlaggedWhenItWouldRunIntoTheNextThingOnTheLine() {
        val f = simple { _, cs ->
            cs.beginText(); cs.setFont(helv, 12f); cs.newLineAtOffset(72f, 700f); cs.showText("Name"); cs.endText()
            cs.beginText(); cs.setFont(helv, 12f); cs.newLineAtOffset(140f, 700f); cs.showText("Next column"); cs.endText()
        }
        Pdf.open(f).use { d ->
            val name = d.view.textRuns(0).first { it.text == "Name" }
            assertFalse(d.view.checkTextEdit(0, name.id, "Nam").tooWide)
            assertTrue(d.view.checkTextEdit(0, name.id, "A much longer name than fits").tooWide)
        }
    }
}
