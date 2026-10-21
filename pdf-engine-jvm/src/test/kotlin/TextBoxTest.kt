import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextBoxTest {
    private fun blank(rotation: Int = 0, crop: PDRectangle? = null): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val p = PDPage(PDRectangle(300f, 400f)); p.rotation = rotation
            if (crop != null) p.cropBox = crop
            d.addPage(p); d.save(out)
        }
        return out.toByteArray()
    }

    /** Box around every pixel that is not light (any colour channel dark: black, red or blue text alike) of the render, as page fractions (left, top, right, bottom), or null when nothing is dark. */
    private fun darkBox(img: PageBitmap): PageRect? {
        var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = -1; var b = -1
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val i = (y * img.width + x) * 4
            if ((img.bgra[i].toInt() and 255) < 0x90 || (img.bgra[i + 1].toInt() and 255) < 0x90 || (img.bgra[i + 2].toInt() and 255) < 0x90) {
                if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
            }
        }
        return if (r < 0) null else PageRect(l.toFloat() / img.width, t.toFloat() / img.height, (r + 1f) / img.width, (b + 1f) / img.height)
    }

    private val ink = NoteColours.pens[0]
    private fun box(page: Int = 0, text: String = "Hello Leaf", r: PageRect = PageRect(0.2f, 0.3f, 0.7f, 0.4f), size: Float = 14f, colour: Int = ink) =
        Note.TextBox(page, colour, r, text, size)

    @Test fun aTextBoxIsWrittenReadBackAndDrawn() {
        Pdf.open("t.pdf", blank()).use { doc ->
            doc.addNotes(listOf(box()))
            val n = doc.view.notes(0).single()
            assertEquals(NoteKind.Text, n.kind); assertEquals("Hello Leaf", n.text)
            val dark = darkBox(doc.view.render(0, 900))!!
            val b = n.bounds
            assertTrue(dark.left >= b.left - 0.01f && dark.right <= b.right + 0.01f && dark.top >= b.top - 0.01f && dark.bottom <= b.bottom + 0.01f, "text ${dark.left} ${dark.top} ${dark.right} ${dark.bottom} inside box ${b.left} ${b.top} ${b.right} ${b.bottom}")
            assertTrue(dark.right - dark.left > 0.1f, "the words are wide enough to be real text")
        }
    }

    @Test fun theTextStaysInsideItsBoxOnTurnedAndCroppedPages() {
        for (rot in listOf(0, 90, 180, 270)) {
            Pdf.open("t.pdf", blank(rot, PDRectangle(20f, 30f, 240f, 320f))).use { doc ->
                val asked = PageRect(0.15f, 0.25f, 0.75f, 0.35f)
                doc.addNotes(listOf(box(r = asked, text = "Turned page text")))
                val dark = darkBox(doc.view.render(0, 900))
                assertTrue(dark != null, "turn $rot: something is drawn")
                assertTrue(dark!!.left >= asked.left - 0.02f && dark.right <= asked.right + 0.02f && dark.top >= asked.top - 0.02f && dark.bottom <= asked.bottom + 0.05f,
                    "turn $rot: text ${dark.left} ${dark.top} ${dark.right} ${dark.bottom} vs asked ${asked.left} ${asked.top} ${asked.right} ${asked.bottom}")
                // The words read upright in the displayed page: wider than tall.
                assertTrue(dark.right - dark.left > (dark.bottom - dark.top) * 1.5f * (240f / 320f).coerceAtLeast(0.5f) / 1f, "turn $rot: reads left to right")
            }
        }
    }

    @Test fun aBoxThatIsTooSmallGrowsDownAndWrapsTheWords() {
        Pdf.open("t.pdf", blank()).use { doc ->
            val small = PageRect(0.1f, 0.1f, 0.4f, 0.13f) // about 90 x 12 points
            doc.addNotes(listOf(box(r = small, text = "This is a long sentence that cannot fit on one line of a small box.", size = 12f)))
            val b = doc.view.notes(0).single().bounds
            assertTrue(b.bottom > 0.2f, "the box grew from ${small.bottom} to ${b.bottom}")
            assertTrue(b.bottom <= 1f)
            val dark = darkBox(doc.view.render(0, 900))!!
            assertTrue(dark.bottom <= b.bottom + 0.01f && dark.right <= b.right + 0.01f, "all the text is inside the grown box")
        }
    }

    @Test fun changingTheWordsRedrawsAndKeepsSizeAndColour() {
        Pdf.open("t.pdf", blank()).use { doc ->
            doc.addNotes(listOf(box(text = "First", size = 20f, colour = NoteColours.pens[4])))
            val id = doc.view.notes(0).single().id
            val before = darkBox(doc.view.render(0, 900))!!
            doc.updateNoteText(id, "Second words here")
            val n = doc.view.notes(0).single()
            assertEquals("Second words here", n.text)
            val after = darkBox(doc.view.render(0, 900)) ?: error("nothing drawn after the change")
            assertTrue(after.right - after.left > before.right - before.left, "longer text is wider")
            assertTrue(doc.view.render(0, 900).let { img -> (0 until img.width * img.height).any { i -> (img.bgra[i * 4].toInt() and 255) > 0x90 && (img.bgra[i * 4 + 1].toInt() and 255) < 0x60 } }, "still red-ish text")
        }
    }

    @Test fun blankTextAndUnsupportedLettersAreRefusedInPlainWordsAndNothingIsWritten() {
        Pdf.open("t.pdf", blank()).use { doc ->
            val blankText = assertFailsWith<IllegalArgumentException> { doc.addNotes(listOf(box(text = "   "))) }
            assertTrue(blankText.message!!.contains("Type some text"))
            val cjk = assertFailsWith<IllegalArgumentException> { doc.addNotes(listOf(box(text = "\u4f60\u597d"))) }
            assertTrue(cjk.message!!.contains("cannot write") && cjk.message!!.contains("text box"), cjk.message)
            assertEquals(0, doc.view.notes(0).size, "a refused box leaves no note behind")
            assertTrue(!doc.dirty && !doc.canUndo, "and no undo step")
        }
    }

    @Test fun otherAlphabetsAreRefusedInPlainWordsAndLatinAccentsWork() {
        Pdf.open("t.pdf", blank()).use { doc ->
            val greek = assertFailsWith<IllegalArgumentException> { doc.addNotes(listOf(box(text = "αβγ"))) }
            assertTrue(greek.message!!.contains("α") && greek.message!!.contains("Latin-alphabet"), greek.message)
            assertTrue(doc.noteTextProblem("Привет") != null)
            assertNull(doc.noteTextProblem("Café üñç — “quotes” €5 łódź"))
            doc.addNotes(listOf(box(text = "Café üñç — “quotes” €5")))
            assertEquals(1, doc.view.notes(0).size)
        }
    }

    // The saved text must use a font that is really inside the file. PDFBox's subsetting did not survive its free-text builder (the file had
    // no font program, so PDFium drew a substitute font with the wrong letters) and pixel counts alone did not notice.
    private fun fontPrograms(file: File): List<Boolean> = Loader.loadPDF(file).use { d ->
        d.pages.flatMap { pg -> pg.annotations.filterIsInstance<org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFreeText>() }.flatMap { a ->
            val res = a.appearance.normalAppearance.appearanceStream.resources
            res.fontNames.map { (res.getFont(it) as org.apache.pdfbox.pdmodel.font.PDType0Font).descendantFont.fontDescriptor.fontFile2 != null }
        }
    }

    @Test fun theFontIsReallyEmbeddedAndReusedByLaterBoxes() {
        Pdf.open("t.pdf", blank()).use { doc ->
            doc.addNotes(listOf(box(text = "First box")))
            val one = File.createTempFile("tbfont1", ".pdf"); one.delete(); doc.saveCopy(one)
            assertEquals(listOf(true), fontPrograms(one), "the font program is in the file")
            doc.addNotes(listOf(box(text = "Second box", r = PageRect(0.2f, 0.6f, 0.7f, 0.7f))))
            val two = File.createTempFile("tbfont2", ".pdf"); two.delete(); doc.saveCopy(two)
            assertEquals(listOf(true, true), fontPrograms(two))
            assertTrue(two.length() - one.length() < 15_000, "the second box reuses the font: file grew by ${two.length() - one.length()} bytes")
            doc.addNotes(listOf(box(text = "Third", r = PageRect(0.2f, 0.8f, 0.7f, 0.9f)), box(text = "Fourth", r = PageRect(0.2f, 0.45f, 0.7f, 0.55f))))
            val three = File.createTempFile("tbfont3", ".pdf"); three.delete(); doc.saveCopy(three)
            assertEquals(4, fontPrograms(three).size); assertTrue(fontPrograms(three).all { it })
            one.delete(); two.delete(); three.delete()
        }
    }

    /** The ink of a render cut to its own box, as rows of booleans. */
    private fun inkGrid(img: PageBitmap): Array<BooleanArray> {
        var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = -1; var b = -1
        fun ink(x: Int, y: Int): Boolean { val i = (y * img.width + x) * 4; return (img.bgra[i].toInt() and 255) < 0x90 || (img.bgra[i + 1].toInt() and 255) < 0x90 || (img.bgra[i + 2].toInt() and 255) < 0x90 }
        for (y in 0 until img.height) for (x in 0 until img.width) if (ink(x, y)) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
        return Array(b - t + 1) { y -> BooleanArray(r - l + 1) { x -> ink(l + x, t + y) } }
    }

    /** Overlap (intersection over union) of two ink grids after stretching [b] to the size of [a]. Same letters score high; other letters score low. */
    private fun overlap(a: Array<BooleanArray>, b: Array<BooleanArray>): Float {
        var inter = 0; var union = 0
        for (y in a.indices) for (x in a[0].indices) {
            val va = a[y][x]
            val vb = b[y * b.size / a.size][x * b[0].size / a[0].size]
            if (va && vb) inter++; if (va || vb) union++
        }
        return inter.toFloat() / union
    }

    @Test fun theLettersAreTheRightLetters() {
        val bytes = File("src/main/resources/fonts/AtkinsonHyperlegibleNext.ttf").readBytes()
        val phrase = "Draft Remember dates"
        // Reference: the same font, written straight into a page by PDFBox, which is known to draw correctly.
        val ref = ByteArrayOutputStream()
        PDDocument().use { d ->
            val p = PDPage(PDRectangle(300f, 120f)); d.addPage(p)
            val f = org.apache.pdfbox.pdmodel.font.PDType0Font.load(d, bytes.inputStream(), false)
            org.apache.pdfbox.pdmodel.PDPageContentStream(d, p).use { cs -> cs.beginText(); cs.setFont(f, 18f); cs.newLineAtOffset(10f, 50f); cs.showText(phrase); cs.endText() }
            d.save(ref)
        }
        val refGrid = Pdf.open("ref.pdf", ref.toByteArray()).use { inkGrid(it.view.render(0, 1200)) }
        val blankPage = ByteArrayOutputStream().also { out -> PDDocument().use { d -> d.addPage(PDPage(PDRectangle(300f, 120f))); d.save(out) } }
        val ourGrid = Pdf.open("ours.pdf", blankPage.toByteArray()).use { doc ->
            doc.addNotes(listOf(Note.TextBox(0, 0x000000, PageRect(0.03f, 0.1f, 0.97f, 0.5f), phrase, 18f)))
            inkGrid(doc.view.render(0, 1200))
        }
        val widthRatio = ourGrid[0].size.toFloat() / refGrid[0].size
        assertTrue(widthRatio in 0.93f..1.07f, "same size as the reference: width ratio $widthRatio")
        val same = overlap(refGrid, ourGrid)
        // The wrong letters (the substitute-font bug) score about 0.25 here; the right ones about 0.5 or more (anti-aliasing keeps it from 1).
        val other = Pdf.open("other.pdf", ByteArrayOutputStream().also { out -> PDDocument().use { d -> d.addPage(PDPage(PDRectangle(300f, 120f))); d.save(out) } }.toByteArray()).use { doc ->
            doc.addNotes(listOf(Note.TextBox(0, 0x000000, PageRect(0.03f, 0.1f, 0.97f, 0.5f), "Qkxjzw Gpbvyo ufiqs", 18f)))
            inkGrid(doc.view.render(0, 1200))
        }
        val different = overlap(refGrid, other)
        assertTrue(same > different + 0.12f && same > 0.4f, "right letters overlap the reference ($same) clearly more than other letters do ($different)")
    }

    @Test fun theDocumentIsLeftTidyAndAFormSurvives() {
        // A plain document gets no form added by a text box.
        Pdf.open("t.pdf", blank()).use { doc ->
            doc.addNotes(listOf(box()))
            val copy = File.createTempFile("tbox", ".pdf"); copy.delete(); doc.saveCopy(copy)
            Loader.loadPDF(copy).use { d -> assertNull(d.documentCatalog.acroForm, "no form was left behind") }
            copy.delete()
        }
        // A real form keeps all its fields and gets no extra font in its default resources.
        val formFile = File("../testdata/leaf-test-2-form.pdf")
        val (fieldsBefore, fontsBefore) = Loader.loadPDF(formFile).use { d -> d.documentCatalog.acroForm.fields.size to (d.documentCatalog.acroForm.defaultResources?.fontNames?.count() ?: 0) }
        Pdf.open(formFile).use { doc ->
            doc.addNotes(listOf(box(text = "Note on a form")))
            val copy = File.createTempFile("tform", ".pdf"); copy.delete(); doc.saveCopy(copy)
            Loader.loadPDF(copy).use { d ->
                assertEquals(fieldsBefore, d.documentCatalog.acroForm.fields.size)
                assertEquals(fontsBefore, d.documentCatalog.acroForm.defaultResources?.fontNames?.count() ?: 0, "the temporary font is gone from the default resources")
            }
            copy.delete()
        }
    }

    @Test fun undoRemovesTheBox() {
        Pdf.open("t.pdf", blank()).use { doc ->
            doc.addNotes(listOf(box())); doc.undo()
            assertEquals(0, doc.view.notes(0).size)
        }
    }
}
