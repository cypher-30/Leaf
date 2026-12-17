import leaf.pdf.FieldChange
import leaf.pdf.FieldKind
import leaf.pdf.FieldSpec
import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FormBuildTest {
    private val flat: ByteArray get() = ByteArrayOutputStream().also { o -> PDDocument().use { d -> d.addPage(PDPage(PDRectangle.LETTER)); d.addPage(PDPage(PDRectangle.LETTER)); d.save(o) } }.toByteArray()
    private fun box(x: Float, y: Float, w: Float = 0.3f, h: Float = 0.04f) = PageRect(x, y, x + w, y + h)
    private fun fields(doc: leaf.pdf.PdfDocument) = doc.view.formFields()
    private fun saved(doc: leaf.pdf.PdfDocument): ByteArray { val f = File.createTempFile("leaf-formbuild", ".pdf"); f.deleteOnExit(); doc.saveCopy(f); return f.readBytes() }

    /** How many pixels of the page differ from the paper in [r] (R,G,B,A bytes). */
    private fun ink(doc: leaf.pdf.PdfDocument, page: Int, r: PageRect): Int {
        val bmp = doc.view.render(page, 612)
        var n = 0
        for (y in (r.top * bmp.height).toInt() until (r.bottom * bmp.height).toInt()) for (x in (r.left * bmp.width).toInt() until (r.right * bmp.width).toInt()) {
            val o = (y * bmp.width + x) * 4
            if ((bmp.bgra[o].toInt() and 255) < 235 || (bmp.bgra[o + 1].toInt() and 255) < 235 || (bmp.bgra[o + 2].toInt() and 255) < 235) n++
        }
        return n
    }

    @Test fun everyKindOfFieldRoundTripsOnAFlatPdf() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Text, "Full name", 0, box(0.1f, 0.1f)))
            doc.addFormField(FieldSpec(FieldKind.Text, "Notes", 0, box(0.1f, 0.2f, 0.5f, 0.1f), multiline = true))
            doc.addFormField(FieldSpec(FieldKind.Check, "Agree", 0, box(0.1f, 0.4f, 0.04f, 0.03f)))
            doc.addFormField(FieldSpec(FieldKind.Dropdown, "Colour", 0, box(0.1f, 0.5f), options = listOf("Red", "Green", "Blue"), defaultValue = "Green"))
            doc.addFormField(FieldSpec(FieldKind.List, "Days", 0, box(0.1f, 0.6f, 0.3f, 0.1f), options = listOf("Mon", "Tue", "Wed"), multiSelect = true))
            val all = fields(doc).associateBy { it.name }
            assertEquals(setOf("Full name", "Notes", "Agree", "Colour", "Days"), all.keys)
            assertEquals(FieldKind.Text, all.getValue("Full name").kind); assertFalse(all.getValue("Full name").multiline)
            assertTrue(all.getValue("Notes").multiline)
            assertEquals(FieldKind.Check, all.getValue("Agree").kind)
            assertEquals(listOf("Red", "Green", "Blue"), all.getValue("Colour").options); assertEquals(listOf("Green"), all.getValue("Colour").values)
            assertTrue(all.getValue("Days").multiSelect)
            // they are fillable by the existing Fill in form code
            doc.setFormValue("Full name", listOf("Wanjiru Kamau")); doc.setFormValue("Agree", listOf("Yes")); doc.setFormValue("Days", listOf("Mon", "Wed"))
            val after = fields(doc).associateBy { it.name }
            assertEquals(listOf("Wanjiru Kamau"), after.getValue("Full name").values)
            assertEquals(listOf("Yes"), after.getValue("Agree").values)
            assertEquals(listOf("Mon", "Wed"), after.getValue("Days").values)
            // and they survive a save and a reopen
            Pdf.open("g.pdf", saved(doc)).use { again -> assertEquals(5, fields(again).size); assertEquals(listOf("Wanjiru Kamau"), fields(again).first { it.name == "Full name" }.values) }
        }
    }

    @Test fun aTickAndARadioAreDrawnByLeafSoTheyShowUp() {
        Pdf.open("f.pdf", flat).use { doc ->
            val tick = box(0.1f, 0.4f, 0.05f, 0.04f)
            doc.addFormField(FieldSpec(FieldKind.Check, "Agree", 0, tick))
            val off = ink(doc, 0, tick)
            assertTrue(off > 20, "the empty box is drawn: $off ink pixels")
            doc.setFormValue("Agree", listOf("Yes"))
            assertTrue(ink(doc, 0, tick) > off, "ticking adds the tick mark")
            // a group of three
            val rect = { y: Float -> box(0.1f, y, 0.04f, 0.03f) }
            for ((i, c) in listOf("Small", "Medium", "Large").withIndex()) doc.addFormField(FieldSpec(FieldKind.Radio, "Size", 0, rect(0.5f + i * 0.05f), options = listOf(c)))
            val size = fields(doc).single { it.name == "Size" }
            assertEquals(FieldKind.Radio, size.kind); assertEquals(3, size.spots.size)
            assertEquals(listOf("Small", "Medium", "Large"), size.options)
            val round = ink(doc, 0, rect(0.5f)); assertTrue(round > 10, "the round button is drawn: $round")
            doc.setFormValue("Size", listOf("Medium"))
            assertEquals(listOf("Medium"), fields(doc).single { it.name == "Size" }.values)
            assertTrue(ink(doc, 0, rect(0.55f)) > round, "the chosen button has its dot")
            assertEquals("Small", size.spots[0].choice); assertEquals("Large", size.spots[2].choice)
        }
    }

    @Test fun aRadioChoiceThatAlreadyExistsOrIsCalledOffIsRefused() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Radio, "Size", 0, box(0.1f, 0.5f, 0.04f, 0.03f), options = listOf("Small")))
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Radio, "Size", 0, box(0.1f, 0.6f, 0.04f, 0.03f), options = listOf("Small"))) }
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Radio, "Size", 0, box(0.1f, 0.6f, 0.04f, 0.03f), options = listOf("Off"))) }
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Text, "Size", 0, box(0.1f, 0.7f))) }
            assertEquals(1, fields(doc).single { it.name == "Size" }.spots.size)
        }
    }

    @Test fun namesAreCheckedInPlainWordsAndNothingIsChanged() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Text, "Name", 0, box(0.1f, 0.1f)))
            val dup = assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Text, "Name", 0, box(0.1f, 0.2f))) }
            assertTrue(dup.message!!.contains("already exists"), dup.message)
            val dot = assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Text, "a.b", 0, box(0.1f, 0.2f))) }
            assertTrue(dot.message!!.contains("full stop"), dot.message)
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Text, "  ", 0, box(0.1f, 0.2f))) }
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Text, "Tiny", 0, PageRect(0.1f, 0.1f, 0.101f, 0.101f))) }
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Dropdown, "Pick", 0, box(0.1f, 0.3f), options = emptyList())) }
            assertEquals(1, fields(doc).size)
        }
    }

    @Test fun lettersTheFormFontCannotDrawAreRefusedInPlainWords() {
        Pdf.open("f.pdf", flat).use { doc ->
            val e = assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Text, "Имя", 0, box(0.1f, 0.1f))) }
            assertTrue(e.message!!.contains("Latin letters"), e.message)
            assertFailsWith<IllegalArgumentException> { doc.addFormField(FieldSpec(FieldKind.Dropdown, "Pick", 0, box(0.1f, 0.3f), options = listOf("Ένα", "Δύο"))) }
            doc.addFormField(FieldSpec(FieldKind.Text, "Name", 0, box(0.1f, 0.1f)))
            assertFailsWith<IllegalArgumentException> { doc.setFormValue("Name", listOf("Привет")) }
            doc.setFormValue("Name", listOf("Zoë Müller"))
            assertEquals(listOf("Zoë Müller"), fields(doc).single().values)
            assertEquals(1, fields(doc).size)
        }
    }

    @Test fun changeRenameRequiredAndChoices() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Dropdown, "Colour", 0, box(0.1f, 0.5f), options = listOf("Red", "Green")))
            doc.changeFormField("Colour", FieldChange(newName = "Favourite colour", required = true, options = listOf("Red", "Green", "Blue"), defaultValue = "Blue"))
            val f = fields(doc).single()
            assertEquals("Favourite colour", f.name); assertTrue(f.required); assertEquals(listOf("Red", "Green", "Blue"), f.options); assertEquals(listOf("Blue"), f.values)
            // a text field can be made multi-line, and a default that is not a choice is refused
            doc.addFormField(FieldSpec(FieldKind.Text, "Notes", 0, box(0.1f, 0.2f)))
            doc.changeFormField("Notes", FieldChange(multiline = true, defaultValue = "Hello"))
            assertTrue(fields(doc).first { it.name == "Notes" }.multiline); assertEquals(listOf("Hello"), fields(doc).first { it.name == "Notes" }.values)
            assertFailsWith<IllegalArgumentException> { doc.changeFormField("Favourite colour", FieldChange(defaultValue = "Pink")) }
            assertFailsWith<IllegalArgumentException> { doc.changeFormField("Notes", FieldChange(newName = "Favourite colour")) }
            assertFailsWith<IllegalArgumentException> { doc.changeFormField("Nothing here", FieldChange(required = true)) }
            doc.undo(); assertFalse(fields(doc).first { it.name == "Notes" }.multiline)
        }
    }

    @Test fun movingAFieldMovesItsBoxAndRedrawsATickToFit() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Check, "Agree", 0, box(0.1f, 0.4f, 0.04f, 0.03f)))
            doc.setFormValue("Agree", listOf("Yes"))
            val to = box(0.5f, 0.1f, 0.08f, 0.06f)
            doc.moveFormField("Agree", 0, to)
            val spot = fields(doc).single().spots.single()
            assertTrue(kotlin.math.abs(spot.bounds.left - 0.5f) < 0.003f && kotlin.math.abs(spot.bounds.top - 0.1f) < 0.003f && kotlin.math.abs(spot.bounds.right - 0.58f) < 0.003f, "${spot.bounds.left}..${spot.bounds.right}")
            assertTrue(ink(doc, 0, to) > 30, "drawn at its new place, still ticked")
            assertEquals(0, ink(doc, 0, box(0.1f, 0.4f, 0.04f, 0.03f)), "nothing is left at the old place")
            assertEquals(listOf("Yes"), fields(doc).single().values, "it keeps being ticked")
        }
    }

    @Test fun deletingTakesAFieldOutOfTheFormAndThePage() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Text, "Name", 0, box(0.1f, 0.1f)))
            for ((i, c) in listOf("A", "B").withIndex()) doc.addFormField(FieldSpec(FieldKind.Radio, "Group", 0, box(0.1f, 0.3f + i * 0.05f, 0.04f, 0.03f), options = listOf(c)))
            doc.deleteFormField("Group")
            assertEquals(listOf("Name"), fields(doc).map { it.name })
            Loader.loadPDF(saved(doc)).use { d ->
                assertEquals(1, d.documentCatalog.acroForm!!.fields.size)
                assertEquals(1, d.getPage(0).annotations.filterIsInstance<PDAnnotationWidget>().size, "the radio buttons are gone from the page too")
            }
            doc.undo(); assertEquals(setOf("Name", "Group"), fields(doc).map { it.name }.toSet())
            assertFailsWith<IllegalArgumentException> { doc.deleteFormField("Nothing") }
        }
    }

    @Test fun anEmptySignatureBoxIsDrawnMovedAndKeptApartFromFillInFields() {
        Pdf.open("f.pdf", flat).use { doc ->
            doc.addFormField(FieldSpec(FieldKind.Text, "Name", 0, box(0.1f, 0.1f)))
            val at = box(0.1f, 0.7f, 0.4f, 0.08f)
            doc.addFormField(FieldSpec(FieldKind.Signature, "Applicant signs", 0, at, required = true))
            assertEquals(listOf("Name"), fields(doc).map { it.name }, "Fill in form does not list a signature box")
            val sig = doc.view.signatureBoxes().single()
            assertEquals("Applicant signs", sig.name); assertEquals(FieldKind.Signature, sig.kind); assertTrue(sig.values.isEmpty(), "not signed yet"); assertTrue(sig.required)
            assertTrue(ink(doc, 0, at) > 50, "the box and \"Sign here\" show on the page")
            val to = box(0.5f, 0.5f, 0.35f, 0.07f)
            doc.moveFormField("Applicant signs", 0, to)
            assertTrue(ink(doc, 0, to) > 50); assertEquals(0, ink(doc, 0, at), "nothing is left at the old place")
            doc.changeFormField("Applicant signs", FieldChange(newName = "Signature of applicant"))
            assertEquals("Signature of applicant", doc.view.signatureBoxes().single().name)
            Loader.loadPDF(saved(doc)).use { d ->
                val f = d.documentCatalog.acroForm!!.getField("Signature of applicant")
                assertTrue(f is org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField && f.signature == null)
            }
            doc.deleteFormField("Signature of applicant")
            assertTrue(doc.view.signatureBoxes().isEmpty())
            doc.undo(); assertEquals(1, doc.view.signatureBoxes().size)
        }
    }

    @Test fun theTabOrderIsTheOrderOfTheWidgetsOnThePage() {
        Pdf.open("f.pdf", flat).use { doc ->
            for ((i, n) in listOf("One", "Two", "Three").withIndex()) doc.addFormField(FieldSpec(FieldKind.Text, n, 0, box(0.1f, 0.1f + i * 0.1f)))
            doc.setFormTabOrder(0, listOf("Three", "One", "Two"))
            Loader.loadPDF(saved(doc)).use { d ->
                val names = d.getPage(0).annotations.filterIsInstance<PDAnnotationWidget>().map { w -> d.documentCatalog.acroForm!!.fieldTree.first { f -> (f as? org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField)?.widgets?.any { it.cosObject === w.cosObject } == true }.partialName }
                assertEquals(listOf("Three", "One", "Two"), names)
                assertTrue(d.getPage(0).cosObject.getDictionaryObject(org.apache.pdfbox.cos.COSName.getPDFName("Tabs")) == null, "/Tabs is left out on purpose")
            }
        }
    }

    @Test fun fieldsCanBeAddedToTheFormTestPdfAndThePageKeepsItsOtherFields() {
        Pdf.open(File("../testdata/leaf-test-2-form.pdf")).use { doc ->
            val before = fields(doc).size
            doc.addFormField(FieldSpec(FieldKind.Text, "Extra comment", 1, box(0.1f, 0.85f)))
            assertEquals(before + 1, fields(doc).size)
            assertNotNull(fields(doc).firstOrNull { it.name == "Extra comment" })
            doc.setFormValue("Extra comment", listOf("hello"))
            assertEquals(listOf("hello"), fields(doc).first { it.name == "Extra comment" }.values)
        }
    }
}
