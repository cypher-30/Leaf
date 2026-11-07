import leaf.pdf.FieldKind
import leaf.pdf.FieldSpec
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FieldDetectTest {
    private val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
    private fun text(c: PDPageContentStream, x: Float, y: Float, s: String, size: Float = 12f) { c.beginText(); c.setFont(font, size); c.newLineAtOffset(x, y); c.showText(s); c.endText() }

    /** A flat form: an underscore line, a drawn line with a label, two empty squares with labels, an underlined heading and a words-filled box. */
    private fun flat(rotation: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val p = PDPage(PDRectangle.LETTER).also { it.rotation = rotation }; d.addPage(p)
            PDPageContentStream(d, p).use { c ->
                text(c, 72f, 720f, "Application form", 18f); c.setLineWidth(1f); c.moveTo(72f, 716f); c.lineTo(190f, 716f); c.stroke()   // underlined heading: not a field
                text(c, 72f, 660f, "Full name: ______________________")
                text(c, 72f, 610f, "Address"); c.moveTo(130f, 608f); c.lineTo(400f, 608f); c.stroke()
                c.addRect(72f, 540f, 10f, 10f); c.stroke(); text(c, 90f, 541f, "I agree to the terms")
                c.addRect(72f, 510f, 10f, 10f); c.stroke(); text(c, 90f, 511f, "Send me news")
                c.addRect(300f, 440f, 150f, 20f); c.stroke(); text(c, 305f, 446f, "already written here")   // box with words inside: not a field
            }
            d.save(out)
        }
        return out.toByteArray()
    }
    private fun byName(l: List<FieldSpec>) = l.associateBy { it.name }

    @Test fun findsUnderscoreLinesDrawnLinesAndEmptySquaresWithTheirLabels() {
        Pdf.open("f.pdf", flat()).use { doc ->
            val f = doc.detectFormFields(); val m = byName(f)
            assertEquals(setOf("Full name", "Address", "I agree to the terms", "Send me news"), m.keys, "found: ${f.map { it.name }}")
            assertEquals(FieldKind.Text, m.getValue("Full name").kind); assertEquals(FieldKind.Text, m.getValue("Address").kind)
            assertEquals(FieldKind.Check, m.getValue("I agree to the terms").kind)
            val n = m.getValue("Full name").rect; assertTrue(n.left in 0.19f..0.24f && n.top in 0.14f..0.17f, "Full name sits where the line is: ${n.left},${n.top}")
            val a = m.getValue("Address").rect; assertTrue(a.left in 0.2f..0.23f && a.right in 0.64f..0.67f, "Address spans the drawn line: ${a.left}..${a.right}")
        }
    }

    @Test fun anUnderlinedHeadingAndABoxWithWordsInItAreLeftAlone() {
        Pdf.open("f.pdf", flat()).use { doc -> assertTrue(doc.detectFormFields().none { it.name.contains("Application") || it.name.contains("already") }) }
    }

    @Test fun suggestionsAreAddedInOneStepAndThenFillable() {
        Pdf.open("f.pdf", flat()).use { doc ->
            val f = doc.detectFormFields(); doc.addFormFields(f)
            assertEquals(f.size, doc.view.formFields().size); assertTrue(doc.canUndo)
            doc.setFormValue("Full name", listOf("Wanjiru Kamau")); assertEquals(listOf("Wanjiru Kamau"), doc.view.formFields().first { it.name == "Full name" }.values)
            assertTrue(doc.detectFormFields().isEmpty(), "places that already have a field are not suggested again")
            doc.undo(); doc.undo(); assertTrue(doc.view.formFields().isEmpty(), "two steps take everything off (the fill and the add)")
        }
    }

    @Test fun worksOnATurnedPage() {
        Pdf.open("f.pdf", flat(90)).use { doc ->
            val f = doc.detectFormFields(); assertEquals(2, f.count { it.kind == FieldKind.Check }, f.map { it.name }.toString()); assertTrue(f.any { it.kind == FieldKind.Text }, "at least the underscore blank is found")
            doc.addFormFields(f); assertEquals(f.size, doc.view.formFields().size)
        }
    }

    @Test fun aGridOfBoxesLooksLikeATableAndIsNotFilledWithFields() {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> val p = PDPage(PDRectangle.LETTER); d.addPage(p); PDPageContentStream(d, p).use { c -> for (r in 0 until 5) for (k in 0 until 4) { c.addRect(72f + k * 110f, 600f - r * 30f, 110f, 30f); c.stroke() } }; d.save(out) }
        Pdf.open("t.pdf", out.toByteArray()).use { doc -> assertTrue(doc.detectFormFields().isEmpty(), "a table is not a form: ${doc.detectFormFields().map { it.name }}") }
    }

    @Test fun theRealFormAndReportGiveNoNonsense() {
        Pdf.open(File("../testdata/leaf-test-2-form.pdf")).use { doc -> val n = doc.detectFormFields().size; assertTrue(n <= 6, "an already fillable form gets few or no suggestions: $n") }
        Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { doc -> assertTrue(doc.detectFormFields().size <= 3, "a report has no blanks: ${doc.detectFormFields().map { it.name }}") }
    }

    @Test fun twoBlanksWithTheSameLabelGetDifferentNames() {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> val p = PDPage(PDRectangle.LETTER); d.addPage(p); PDPageContentStream(d, p).use { c -> text(c, 72f, 700f, "Name: ____________"); text(c, 72f, 650f, "Name: ____________") }; d.save(out) }
        Pdf.open("n.pdf", out.toByteArray()).use { doc -> val n = doc.detectFormFields().map { it.name }; assertEquals(listOf("Name", "Name 2"), n); doc.addFormFields(doc.detectFormFields()) }
    }

    /** Writes testdata/leaf-test-7-flatform.pdf (the flat form above) when LEAF_WRITE_SAMPLE_FLAT names the file. */
    @Test fun writeTheFlatFormSampleWhenAsked() { System.getenv("LEAF_WRITE_SAMPLE_FLAT")?.let { File(it).writeBytes(flat()) } }
}
