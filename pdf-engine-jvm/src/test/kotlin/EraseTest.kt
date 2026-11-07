import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EraseTest {
    private val font = PDType1Font(FontName.HELVETICA)

    /** One page: a plain line, a line set with letter and word spacing and a TJ array, and (optionally) a tinted band with a line in it. */
    private fun sample(tint: Boolean = false, turn: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val page = PDPage(PDRectangle.LETTER); page.rotation = turn; d.addPage(page)
            PDPageContentStream(d, page).use { c ->
                c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 700f); c.showText("Alpha Bravo Charlie Delta"); c.endText()
                c.beginText(); c.setFont(font, 12f); c.newLineAtOffset(72f, 650f)
                c.appendRawCommands("2 Tc 6 Tw\n")
                c.appendRawCommands("[(Echo ) -300 (Foxtrot Golf) 120 ( Hotel)] TJ\n")
                c.endText()
                if (tint) {
                    c.setNonStrokingColor(0.8f, 0.9f, 0.7f); c.addRect(60f, 580f, 400f, 40f); c.fill()
                    c.setNonStrokingColor(0f, 0f, 0f)
                    c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 595f); c.showText("India Juliet Kilo"); c.endText()
                }
            }
            d.save(out)
        }
        return out.toByteArray()
    }

    private class Word(val text: String, val x: Float, val y: Float, val x1: Float)

    /** Every word with where it starts, read by PDFBox from the bytes of the file (the page as stored). Letters further apart than a quarter of the type size start a new word. */
    private fun words(bytes: ByteArray): List<Word> {
        val glyphs = ArrayList<TextPosition>()
        Loader.loadPDF(bytes).use { d ->
            val s = object : PDFTextStripper() {
                init { sortByPosition = true }
                override fun writeString(text: String, positions: List<TextPosition>) { glyphs += positions }
            }
            s.getText(d)
        }
        val found = ArrayList<Word>()
        var cur = StringBuilder(); var first: TextPosition? = null; var prev: TextPosition? = null
        fun end() { if (cur.isNotEmpty()) found += Word(cur.toString(), first!!.x, first!!.y, prev!!.x + prev!!.width); cur = StringBuilder(); first = null; prev = null }
        for (g in glyphs) {
            if (g.unicode.isBlank()) { end(); continue }
            val p = prev
            if (p != null && (kotlin.math.abs(g.y - p.y) > 1f || g.x - (p.x + p.width) > 0.25f * g.fontSizeInPt)) end()
            if (first == null) first = g
            cur.append(g.unicode); prev = g
        }
        end()
        return found
    }

    private fun saved(doc: leaf.pdf.PdfDocument): ByteArray { val f = File.createTempFile("leaf-erase", ".pdf"); f.deleteOnExit(); doc.saveCopy(f); return f.readBytes() }

    /** A box (fractions of the shown, unturned LETTER page) around a word that [words] found. */
    private fun around(w: Word, pad: Float = 0.5f): PageRect = PageRect((w.x - pad) / 612f, (w.y - 12f) / 792f, (w.x1 + pad) / 612f, (w.y + 4f) / 792f)

    @Test fun anErasedWordIsGoneAndTheRestOfTheLineStaysWhereItWas() {
        val bytes = sample()
        val before = words(bytes)
        val bravo = before.single { it.text == "Bravo" }
        Pdf.open("e.pdf", bytes).use { doc ->
            val said = doc.eraseText(0, around(bravo))
            assertEquals("Bravo", said)
            val after = words(saved(doc))
            assertFalse(after.any { it.text == "Bravo" }, "Bravo is gone: ${after.map { it.text }}")
            for (name in listOf("Alpha", "Charlie", "Delta")) {
                val a = before.single { it.text == name }; val b = after.single { it.text == name }
                assertTrue(kotlin.math.abs(a.x - b.x) < 0.5f, "$name moved from ${a.x} to ${b.x}")
            }
            assertFalse(doc.view.text(0).contains("Bravo"), "searching no longer finds it")
            assertTrue(doc.canUndo)
            doc.undo()
            assertTrue(doc.view.text(0).contains("Bravo"), "Undo brings it back")
        }
    }

    @Test fun letterAndWordSpacingAndTjGapsKeepTheLaterWordsInPlace() {
        val bytes = sample()
        val before = words(bytes)
        val box = before.single { it.text == "Foxtrot" }
        Pdf.open("e.pdf", bytes).use { doc ->
            doc.eraseText(0, around(box))
            val after = words(saved(doc))
            assertFalse(after.any { it.text == "Foxtrot" })
            for (name in listOf("Echo", "Golf", "Hotel")) {
                val a = before.single { it.text == name }; val b = after.single { it.text == name }
                assertTrue(kotlin.math.abs(a.x - b.x) < 0.5f, "$name moved from ${a.x} to ${b.x}")
            }
        }
    }

    @Test fun partOfAWordCanBeErased() {
        val bytes = sample()
        val charlie = words(bytes).single { it.text == "Charlie" }
        Pdf.open("e.pdf", bytes).use { doc ->
            // the left half of "Charlie": its first letters go, the rest stay put
            val half = PageRect((charlie.x - 0.5f) / 612f, (charlie.y - 12f) / 792f, (charlie.x + (charlie.x1 - charlie.x) * 0.45f) / 612f, (charlie.y + 4f) / 792f)
            val said = doc.eraseText(0, half)
            assertTrue(said.isNotEmpty() && "Charlie".startsWith(said), said)
            val rest = words(saved(doc)).single { it.text == "Charlie".removePrefix(said) }
            assertTrue(rest.x > charlie.x, "the remaining letters are still to the right of where the word began")
        }
    }

    @Test fun aBoxWithNoWordsUnderItIsRefusedAndNothingChanges() {
        Pdf.open("e.pdf", sample()).use { doc ->
            val r = runCatching { doc.eraseText(0, PageRect(0.1f, 0.8f, 0.5f, 0.9f)) }
            assertTrue(r.exceptionOrNull() is IllegalArgumentException && r.exceptionOrNull()!!.message!!.contains("no words"), r.toString())
            assertFalse(doc.canUndo, "a refused erase is not a step")
            assertFailsWith<IllegalArgumentException> { doc.eraseText(0, PageRect(0.1f, 0.1f, 0.1005f, 0.1005f)) }
            assertFailsWith<IllegalArgumentException> { doc.eraseText(5, PageRect(0.1f, 0.1f, 0.5f, 0.2f)) }
        }
    }

    @Test fun eraseWorksOnTurnedPagesToo() {
        for (turn in listOf(90, 180, 270)) {
            Pdf.open("e.pdf", sample(turn = turn)).use { doc ->
                // find Delta on the shown page by searching, then drag a box over the match
                val hit = doc.view.search(0, "Delta").matches.single().rects.single()
                val said = doc.eraseText(0, PageRect(hit.left - 0.002f, hit.top - 0.002f, hit.right + 0.002f, hit.bottom + 0.002f))
                assertEquals("Delta", said, "turn $turn")
                assertFalse(doc.view.text(0).contains("Delta"), "turn $turn")
                assertTrue(doc.view.text(0).contains("Charlie"), "turn $turn: neighbours stay")
            }
        }
    }

    @Test fun whiteoutCoversTheWordsButTheyStayInTheFile() {
        val bytes = sample()
        val bravo = words(bytes).single { it.text == "Bravo" }
        Pdf.open("e.pdf", bytes).use { doc ->
            val r = around(bravo, 2f)
            val dark = darkPixels(doc, r)
            assertTrue(dark > 20, "the word is drawn before: $dark dark pixels")
            doc.whiteout(0, r)
            assertEquals(0, darkPixels(doc, r), "nothing dark is left under the box")
            assertTrue(doc.view.text(0).contains("Bravo"), "the words are still in the file (only Redact removes them)")
            doc.undo(); assertTrue(darkPixels(doc, r) > 20, "Undo uncovers it")
        }
    }

    @Test fun whiteoutTakesThePaperColourUnderIt() {
        val bytes = sample(tint = true)
        Pdf.open("e.pdf", bytes).use { doc ->
            val india = words(bytes).single { it.text == "India" }
            val r = around(india, 6f)
            doc.whiteout(0, r)
            val bmp = doc.view.render(0, 600)
            val cx = ((r.left + r.right) / 2 * bmp.width).toInt(); val cy = ((r.top + r.bottom) / 2 * bmp.height).toInt()
            val o = (cy * bmp.width + cx) * 4
            val rr = bmp.bgra[o].toInt() and 255; val g = bmp.bgra[o + 1].toInt() and 255; val b = bmp.bgra[o + 2].toInt() and 255 // bytes are R,G,B,A
            // the band is 0.8 / 0.9 / 0.7: the patch must be tinted like it, not white
            assertTrue(rr in 190..225 && g in 215..245 && b in 160..200, "patch colour was $rr,$g,$b")
        }
    }

    @Test fun anExplicitColourIsUsed() {
        val bytes = sample()
        val bravo = words(bytes).single { it.text == "Bravo" }
        Pdf.open("e.pdf", bytes).use { doc ->
            val r = around(bravo, 2f)
            doc.whiteout(0, r, 0xFF0000)
            val bmp = doc.view.render(0, 600)
            val cx = ((r.left + r.right) / 2 * bmp.width).toInt(); val cy = ((r.top + r.bottom) / 2 * bmp.height).toInt()
            val o = (cy * bmp.width + cx) * 4
            assertTrue((bmp.bgra[o].toInt() and 255) > 240 && (bmp.bgra[o + 1].toInt() and 255) < 20 && (bmp.bgra[o + 2].toInt() and 255) < 20)
        }
    }

    /** How many dark pixels the page shows inside [r] at 600 pixels wide. */
    private fun darkPixels(doc: leaf.pdf.PdfDocument, r: PageRect): Int {
        val bmp = doc.view.render(0, 600)
        var n = 0
        for (y in (r.top * bmp.height).toInt() until (r.bottom * bmp.height).toInt()) for (x in (r.left * bmp.width).toInt() until (r.right * bmp.width).toInt()) {
            val o = (y * bmp.width + x) * 4
            if ((bmp.bgra[o].toInt() and 255) < 100 && (bmp.bgra[o + 1].toInt() and 255) < 100 && (bmp.bgra[o + 2].toInt() and 255) < 100) n++
        }
        return n
    }

    @Test fun textThatIsPartOfAPictureIsNotErased() {
        // the scan has only a picture on each page (no text of its own): a box over it finds no words and changes nothing
        Pdf.open(File("../testdata/leaf-test-3-scan.pdf")).use { doc ->
            val r = runCatching { doc.eraseText(0, PageRect(0.1f, 0.1f, 0.9f, 0.5f)) }
            assertTrue(r.isFailure && r.exceptionOrNull()!!.message!!.contains("no words"), r.toString())
            assertFalse(doc.canUndo)
        }
    }

    @Test fun theReportsPageKeepsItsOtherLinesAfterAnErase() {
        Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { doc ->
            val hit = doc.view.search(2, "bee").matches.firstOrNull()?.rects?.firstOrNull() ?: return
            val before = doc.view.text(2)
            val said = doc.eraseText(2, PageRect(hit.left, hit.top, hit.right, hit.bottom))
            assertTrue(said.isNotBlank())
            val after = doc.view.text(2)
            assertTrue(after.length < before.length && after.length > before.length / 2, "most of the page is still there: ${before.length} -> ${after.length}")
        }
    }
}
