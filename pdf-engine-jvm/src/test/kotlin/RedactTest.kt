import leaf.pdf.RedactBox
import leaf.pdf.RedactOptions
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSStream
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDDocumentInformation
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Redaction: the covered words must be gone from the file itself, not just hidden. */
class RedactTest {
    private val secret = "TOPSECRET4411"
    private fun dir() = Files.createTempDirectory("leaf-redact").toFile()
    private val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)

    @BeforeTest fun dataFolder() { PdfBoxTools.dataDir = Files.createTempDirectory("leaf-redact-data").toFile() }

    /** Page 1: "Account TOPSECRET4411 is public" at 24 pt with a note, a form field and page details holding the secret; page 2: ordinary words. Returns the file and the secret's box. */
    private fun sample(rotation: Int = 0): Pair<File, RedactBox> {
        val f = File(dir(), "sample.pdf")
        val x = 72f; val y = 700f; val size = 24f
        val before = font.getStringWidth("Account ") / 1000f * size; val word = font.getStringWidth(secret) / 1000f * size
        PDDocument().use { d ->
            val p1 = PDPage(PDRectangle.LETTER); p1.rotation = rotation; d.addPage(p1)
            PDPageContentStream(d, p1).use { cs ->
                cs.beginText(); cs.setFont(font, size); cs.newLineAtOffset(x, y); cs.showText("Account $secret is public"); cs.endText()
            }
            p1.annotations.add(PDAnnotationText().apply { contents = "note about $secret"; rectangle = PDRectangle(300f, 300f, 20f, 20f) })
            val form = PDAcroForm(d); d.documentCatalog.acroForm = form
            form.defaultResources = PDResources().also { it.put(COSName.getPDFName("Helv"), font) }; form.defaultAppearance = "/Helv 12 Tf 0 g"
            val field = PDTextField(form); field.partialName = "secretfield"; form.fields.add(field)
            field.widgets[0].rectangle = PDRectangle(72f, 500f, 200f, 24f); field.widgets[0].page = p1; p1.annotations.add(field.widgets[0])
            field.value = "field $secret"
            d.documentInformation = PDDocumentInformation().also { it.title = "About $secret"; it.author = "Someone" }
            val p2 = PDPage(PDRectangle.LETTER); d.addPage(p2)
            PDPageContentStream(d, p2).use { cs -> cs.beginText(); cs.setFont(font, 20f); cs.newLineAtOffset(72f, 600f); cs.showText("Plain second page words visible"); cs.endText() }
            d.save(f)
        }
        // the secret's box in page fractions as the unturned page is shown, then moved to where it is shown when the page is turned
        val l = (x + before) / 612f; val r = (x + before + word) / 612f; val t = (792f - (y + 0.75f * size)) / 792f; val b = (792f - (y - 0.25f * size)) / 792f
        val box = when (rotation) {
            90 -> RedactBox(0, 1f - b, l, 1f - t, r)
            180 -> RedactBox(0, 1f - r, 1f - b, 1f - l, 1f - t)
            270 -> RedactBox(0, t, 1f - r, b, 1f - l)
            else -> RedactBox(0, l, t, r, b)
        }
        return f to box
    }

    /** Everything a person or tool could read out of the file: every decoded stream, and the raw bytes (strings, details, notes). */
    private fun everything(f: File): String {
        val sb = StringBuilder(String(f.readBytes(), Charsets.ISO_8859_1))
        Loader.loadPDF(f).use { d -> for (k in d.document.xrefTable.keys.toList()) { val base = d.document.getObjectFromPool(k).getObject(); if (base is COSStream) runCatching { base.createInputStream().use { sb.append(String(it.readBytes(), Charsets.ISO_8859_1)) } } } }
        return sb.toString()
    }

    private fun darkAt(f: File, page: Int, fx: Float, fy: Float): Int = Pdf.open(f).use { d ->
        val b = d.view.render(page, 600)
        b.bgra[((fy * b.height).toInt() * b.width + (fx * b.width).toInt()) * 4].toInt() and 255
    }

    @Test fun theCoveredWordIsGoneFromTheFileNotJustHidden() {
        val (src, box) = sample(); val out = File(dir(), "out.pdf")
        assertTrue(everything(src).contains(secret), "the source really contains the secret everywhere it should")
        val r = PdfBoxTools.redact(src, listOf(box), RedactOptions(keepSearchableText = false), out)
        assertEquals(1, r.pages); assertEquals(1, r.boxes); assertEquals(0, r.wordsKept)
        val all = everything(out)
        assertFalse(all.contains("TOPSECRET"), "not in any stream or string of the file"); assertFalse(all.contains("About"), "page details are cleared")
        assertFalse(all.contains("secretfield"), "the form field is gone")
        Loader.loadPDF(out).use { d ->
            assertEquals(2, d.numberOfPages)
            assertEquals("", PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(d).trim(), "no text left on the redrawn page")
            assertTrue(PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(d).contains("Plain second page words visible"), "the other page keeps its real text")
            assertTrue(d.getPage(0).annotations.isEmpty()); assertNull(d.documentInformation.title); assertNull(d.documentInformation.author)
            assertTrue(d.documentCatalog.acroForm?.fields.orEmpty().isEmpty())
            assertEquals(0, d.getPage(0).rotation)
        }
    }

    @Test fun theBoxIsBlackAndTheRestOfThePageStillShows() {
        val (src, box) = sample(); val out = File(dir(), "out.pdf")
        PdfBoxTools.redact(src, listOf(box), RedactOptions(keepSearchableText = false), out)
        val cx = (box.left + box.right) / 2; val cy = (box.top + box.bottom) / 2
        assertTrue(darkAt(out, 0, cx, cy) < 15, "black in the middle of the box")
        Pdf.open(out).use { d ->
            val b = d.view.render(0, 800); var darkBefore = 0
            val bx = (box.left * b.width).toInt() - 6
            for (y in 0 until b.height) for (x in 0 until bx.coerceAtLeast(0)) if ((b.bgra[(y * b.width + x) * 4].toInt() and 255) < 100) darkBefore++
            assertTrue(darkBefore > 150, "the word Account before the box is still drawn ($darkBefore dark pixels)")
        }
        val plainBefore = Pdf.open(src).use { it.view.render(1, 300) }; val plainAfter = Pdf.open(out).use { it.view.render(1, 300) }
        assertTrue(plainBefore.bgra.contentEquals(plainAfter.bgra), "a page with no box looks exactly the same")
    }

    @Test fun searchableTextIsReadBackWithoutTheCoveredWord() {
        val (src, box) = sample(); val out = File(dir(), "out.pdf")
        val r = PdfBoxTools.redact(src, listOf(box), RedactOptions(keepSearchableText = true), out)
        assertTrue(r.wordsKept >= 2, "words kept: ${r.wordsKept}")
        val text = Loader.loadPDF(out).use { PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(it) }
        assertTrue(text.contains("Account") && text.contains("public"), "the words around the box can be searched: $text")
        assertFalse(everything(out).contains("TOPSECRET"), "and the secret is still nowhere")
    }

    @Test fun aTurnedPageIsBlackedWhereItIsShown() {
        for (turn in listOf(90, 180, 270)) {
            val (src, box) = sample(turn); val out = File(dir(), "out.pdf")
            PdfBoxTools.redact(src, listOf(box), RedactOptions(keepSearchableText = false), out)
            assertTrue(darkAt(out, 0, (box.left + box.right) / 2, (box.top + box.bottom) / 2) < 15, "turn $turn: black where the word was shown")
            assertFalse(everything(out).contains("TOPSECRET"), "turn $turn")
            Loader.loadPDF(out).use { assertEquals(0, it.getPage(0).rotation) }
        }
    }

    @Test fun clearingDetailsCanBeSwitchedOff() {
        val (src, box) = sample(); val out = File(dir(), "out.pdf")
        PdfBoxTools.redact(src, listOf(box), RedactOptions(keepSearchableText = false, clearDetails = false), out)
        Loader.loadPDF(out).use { assertEquals("Someone", it.documentInformation.author) }
    }

    @Test fun theSourceIsUntouchedAndNoTempFilesRemain() {
        val (src, box) = sample(); val before = src.readBytes(); val d = dir(); val out = File(d, "out.pdf")
        PdfBoxTools.redact(src, listOf(box), RedactOptions(), out)
        assertTrue(before.contentEquals(src.readBytes())); assertEquals(listOf("out.pdf"), d.list()!!.toList())
    }

    @Test fun refusalsArePlainAndStoppingWritesNothing() {
        val (src, box) = sample(); val d = dir(); val out = File(d, "o.pdf")
        fun say(f: () -> Unit) = assertFailsWith<IllegalArgumentException> { f() }.message!!
        assertTrue(say { PdfBoxTools.redact(src, emptyList(), RedactOptions(), out) }.contains("Mark at least one area"))
        assertTrue(say { PdfBoxTools.redact(src, listOf(RedactBox(7, 0.1f, 0.1f, 0.2f, 0.2f)), RedactOptions(), out) }.contains("page 8"))
        assertTrue(say { PdfBoxTools.redact(src, listOf(RedactBox(0, 0.3f, 0.1f, 0.2f, 0.2f)), RedactOptions(), out) }.contains("not a proper box"))
        assertTrue(say { PdfBoxTools.redact(src, listOf(box), RedactOptions(), src) }.contains("cannot replace"))
        assertTrue(say { PdfBoxTools.redact(src, listOf(box), RedactOptions(languages = emptyList()), out) }.contains("at least one language"))
        assertTrue(say { PdfBoxTools.redact(src, listOf(box), RedactOptions(dpi = 10), out) }.contains("between 72 and 600"))
        assertFailsWith<CancellationException> { PdfBoxTools.redact(src, listOf(box), RedactOptions(), out, cancelled = { true }) }
        assertFalse(out.exists()); assertEquals(listOf("sample.pdf").size, src.parentFile.list()!!.size)
    }

    @Test fun manyBoxesOnManyPagesAreAllApplied() {
        val (src, box) = sample()
        val out = File(dir(), "out.pdf"); val progress = ArrayList<Pair<Int, Int>>()
        val r = PdfBoxTools.redact(src, listOf(box, RedactBox(0, 0.1f, 0.5f, 0.3f, 0.55f), RedactBox(1, 0.1f, 0.2f, 0.9f, 0.4f)), RedactOptions(keepSearchableText = false), out, { a, b -> progress += a to b })
        assertEquals(2, r.pages); assertEquals(3, r.boxes); assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertFalse(everything(out).contains("Plain second"), "page 2 was redrawn too, so its words are gone")
        assertTrue(darkAt(out, 1, 0.5f, 0.3f) < 15)
    }
}
