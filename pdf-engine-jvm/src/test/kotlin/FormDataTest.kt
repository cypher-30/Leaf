import leaf.pdf.FieldKind
import leaf.pdf.FormDataFormat
import leaf.pdf.jvm.Pdf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FormDataTest {
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private val dir = Files.createTempDirectory("leaf-formdata").toFile()

    private fun fillSome(doc: leaf.pdf.PdfDocument): Map<String, List<String>> {
        val want = LinkedHashMap<String, List<String>>()
        for (f in doc.view.formFields().filter { !it.readOnly }) when (f.kind) {
            FieldKind.Text -> if (!f.multiline || true) want[f.name] = listOf("Answer for ${f.name}".take(30))
            FieldKind.Check -> want[f.name] = listOf("Yes")
            FieldKind.Dropdown, FieldKind.List -> f.options.firstOrNull()?.let { want[f.name] = listOf(it) }
            FieldKind.Radio -> f.options.firstOrNull()?.let { want[f.name] = listOf(it) }
            FieldKind.Signature -> {}
        }
        for ((n, v) in want) doc.setFormValue(n, v)
        return want
    }

    private fun roundTrip(format: FormDataFormat) {
        val file = File(dir, "answers.${format.extension}")
        val want = Pdf.open(form).use { a -> val w = fillSome(a); a.exportFormData(file, format); w }
        assertTrue(file.length() > 20, "something was written")
        Pdf.open(form).use { b ->
            val before = b.view.formFields().associate { it.name to it.values }
            val r = b.importFormData(file)
            assertEquals(want.size, r.filled, "refused: ${r.refused}, missing: ${r.missing}")
            assertTrue(r.missing.isEmpty() && r.refused.isEmpty(), "${r.missing} ${r.refused}")
            val got = b.view.formFields().associate { it.name to it.values }
            for ((n, v) in want) assertEquals(v, got[n], "field $n")
            assertTrue(b.canUndo); b.undo(); assertEquals(before, b.view.formFields().associate { it.name to it.values }, "one undo step puts every answer back as it was")
        }
    }

    @Test fun answersSurviveAnFdfRoundTrip() = roundTrip(FormDataFormat.Fdf)
    @Test fun answersSurviveAnXfdfRoundTrip() = roundTrip(FormDataFormat.Xfdf)

    @Test fun xfdfIsPlainXmlText() {
        val file = File(dir, "plain.xfdf")
        Pdf.open(form).use { a -> fillSome(a); a.exportFormData(file, FormDataFormat.Xfdf) }
        val text = file.readText(); assertTrue(text.contains("<xfdf") && text.contains("<field name="), text.take(200))
    }

    @Test fun answersForFieldsTheFormDoesNotHaveAreReportedNotFatal() {
        val file = File(dir, "odd.xfdf")
        val first = Pdf.open(form).use { it.view.formFields().first { f -> f.kind == FieldKind.Text && !f.readOnly }.name }
        file.writeText("""<?xml version="1.0" encoding="UTF-8"?><xfdf xmlns="http://ns.adobe.com/xfdf/"><fields><field name="$first"><value>Hello</value></field><field name="Nothing.Like.This"><value>x</value></field></fields></xfdf>""")
        Pdf.open(form).use { doc ->
            val r = doc.importFormData(file)
            assertEquals(1, r.filled); assertEquals(listOf("Nothing.Like.This"), r.missing)
            assertEquals(listOf("Hello"), doc.view.formFields().first { it.name == first }.values)
        }
    }

    @Test fun aChoiceTheFieldDoesNotOfferIsRefusedWithItsReason() {
        val file = File(dir, "bad.xfdf")
        val radio = Pdf.open(form).use { it.view.formFields().firstOrNull { f -> f.kind == FieldKind.Radio }?.name }
        if (radio == null) return
        file.writeText("""<?xml version="1.0" encoding="UTF-8"?><xfdf xmlns="http://ns.adobe.com/xfdf/"><fields><field name="$radio"><value>NotAChoice</value></field></fields></xfdf>""")
        Pdf.open(form).use { doc -> val r = doc.importFormData(file); assertEquals(0, r.filled); assertTrue(r.refused.single().contains("not one of"), r.refused.toString()) }
    }

    @Test fun plainRefusalsForTheWrongFilesAndAFormlessPdf() {
        val junk = File(dir, "junk.fdf").also { it.writeText("this is not an answers file") }
        Pdf.open(form).use { doc -> assertTrue(assertFailsWith<IllegalArgumentException> { doc.importFormData(junk) }.message!!.contains("could not read")); assertTrue(!doc.canUndo) }
        Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { doc ->
            assertTrue(assertFailsWith<IllegalArgumentException> { doc.exportFormData(File(dir, "x.fdf"), FormDataFormat.Fdf) }.message!!.contains("no form fields"))
            assertTrue(assertFailsWith<IllegalArgumentException> { doc.importFormData(junk) }.message!!.contains("no form fields"))
        }
    }

    @Test fun exportIncludesChangesThatAreNotSavedYet() {
        val file = File(dir, "unsaved.fdf")
        Pdf.open(form).use { doc ->
            val t = doc.view.formFields().first { it.kind == FieldKind.Text && !it.readOnly }
            doc.setFormValue(t.name, listOf("Unsaved words")); doc.exportFormData(file, FormDataFormat.Fdf)
        }
        assertTrue(String(file.readBytes(), Charsets.ISO_8859_1).contains("Unsaved words"))
    }
}
