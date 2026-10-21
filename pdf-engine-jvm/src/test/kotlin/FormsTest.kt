import leaf.pdf.FieldKind
import leaf.pdf.PageBitmap
import leaf.pdf.PageRect
import leaf.pdf.PdfDocument
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reading and filling in the fields of testdata/leaf-test-2-form.pdf (made-up form, see testdata/README.md). Tests run from the module folder. */
class FormsTest {
    private val form = File("../testdata/leaf-test-2-form.pdf")

    private fun PdfDocument.field(name: String) = view.formFields().first { it.name == name }

    /** Dark pixels (any channel below 0x90) inside [r], a rectangle given as page fractions. */
    private fun ink(bmp: PageBitmap, r: PageRect, margin: Int = 3): Int {
        var n = 0
        val x0 = (r.left * bmp.width).toInt() + margin; val x1 = (r.right * bmp.width).toInt() - margin
        val y0 = (r.top * bmp.height).toInt() + margin; val y1 = (r.bottom * bmp.height).toInt() - margin
        for (y in y0..y1) for (x in x0..x1) {
            val i = (y * bmp.width + x) * 4
            if ((bmp.bgra[i].toInt() and 255) < 0x90 || (bmp.bgra[i + 1].toInt() and 255) < 0x90 || (bmp.bgra[i + 2].toInt() and 255) < 0x90) n++
        }
        return n
    }

    @Test fun fieldsAreReadWithKindsValuesAndPlaces() {
        Pdf.open(form).use { doc ->
            val all = doc.view.formFields()
            assertEquals(20, all.size)
            val name = doc.field("full_name")
            assertEquals(FieldKind.Text, name.kind); assertEquals(listOf("Amina Wanjiru"), name.values); assertEquals(0, name.spots.single().page)
            assertEquals(emptyList(), doc.field("email").values)
            assertEquals(FieldKind.Check, doc.field("veg").kind); assertEquals(listOf("Yes"), doc.field("veg").values); assertEquals(emptyList(), doc.field("fruit").values)
            val radio = doc.field("heard")
            assertEquals(FieldKind.Radio, radio.kind); assertEquals(listOf("A poster"), radio.values)
            assertEquals(4, radio.spots.size); assertTrue(radio.spots.all { it.choice != null }, "each radio spot knows its choice")
            assertEquals(radio.options.toSet(), radio.spots.map { it.choice }.toSet())
            val combo = doc.field("plot_size")
            assertEquals(FieldKind.Dropdown, combo.kind); assertEquals(listOf("Half plot (125 m2)"), combo.values); assertTrue(combo.options.size >= 2)
            assertEquals(1, doc.field("agree_rules").spots.single().page, "second-page fields know their page")
            val box = doc.field("full_name").spots.single().bounds
            assertTrue(box.left in 0f..1f && box.top in 0f..1f && box.right > box.left && box.bottom > box.top)
        }
    }

    @Test fun aTextValueIsWrittenDrawnAndUndone() {
        Pdf.open(form).use { doc ->
            val where = doc.field("email").spots.single().bounds
            val before = ink(doc.view.render(0, 1000), where)
            doc.setFormValue("email", listOf("amina@example.org"))
            assertEquals(listOf("amina@example.org"), doc.field("email").values)
            assertTrue(doc.dirty)
            val after = ink(doc.view.render(0, 1000), where)
            assertTrue(after > before + 40, "the typed text is drawn inside the field: $before -> $after dark pixels")
            doc.undo()
            assertEquals(emptyList(), doc.field("email").values)
            assertEquals(before, ink(doc.view.render(0, 1000), where), "undo draws the empty field again")
            doc.redo(); assertEquals(listOf("amina@example.org"), doc.field("email").values)
        }
    }

    @Test fun clearingAFieldEmptiesIt() {
        Pdf.open(form).use { doc ->
            doc.setFormValue("full_name", emptyList())
            assertEquals(emptyList(), doc.field("full_name").values)
            assertTrue(ink(doc.view.render(0, 1000), doc.field("full_name").spots.single().bounds) < 40)
        }
    }

    @Test fun checkBoxesRadioGroupsAndChoicesChange() {
        Pdf.open(form).use { doc ->
            doc.setFormValue("fruit", listOf("Yes")); assertEquals(listOf("Yes"), doc.field("fruit").values)
            doc.setFormValue("veg", emptyList()); assertEquals(emptyList(), doc.field("veg").values)
            val choices = doc.field("heard").options
            val other = choices.first { it != "A poster" }
            doc.setFormValue("heard", listOf(other)); assertEquals(listOf(other), doc.field("heard").values)
            doc.setFormValue("plot_size", listOf(doc.field("plot_size").options.last()))
            assertEquals(listOf(doc.field("plot_size").options.last()), doc.field("plot_size").values)
            val tools = doc.field("tools")
            doc.setFormValue("tools", listOf(tools.options.first())); assertEquals(listOf(tools.options.first()), doc.field("tools").values)
            // each of those was its own undo step
            repeat(5) { doc.undo() }
            assertEquals(emptyList(), doc.field("fruit").values); assertEquals(listOf("Yes"), doc.field("veg").values); assertEquals(listOf("A poster"), doc.field("heard").values)
            assertEquals(listOf("Half plot (125 m2)"), doc.field("plot_size").values); assertEquals(listOf("Wheelbarrow"), doc.field("tools").values)
        }
    }

    @Test fun aTickedBoxIsDrawnTicked() {
        Pdf.open(form).use { doc ->
            val where = doc.field("fruit").spots.single().bounds
            val before = ink(doc.view.render(0, 1200), where, margin = 2)
            doc.setFormValue("fruit", listOf("Yes"))
            assertTrue(ink(doc.view.render(0, 1200), where, margin = 2) > before + 8, "the tick shows")
        }
    }

    @Test fun badValuesAreRefusedInPlainWordsAndLeaveNoUndoStep() {
        Pdf.open(form).use { doc ->
            val wrongChoice = assertFailsWith<IllegalArgumentException> { doc.setFormValue("heard", listOf("Not a choice")) }
            assertTrue(wrongChoice.message!!.contains("not one of"), wrongChoice.message)
            val missing = assertFailsWith<IllegalArgumentException> { doc.setFormValue("no_such_field", listOf("x")) }
            assertTrue(missing.message!!.contains("not in the document"), missing.message)
            assertFalse(doc.canUndo); assertFalse(doc.dirty)
        }
    }

    @Test fun letterTheFieldFontCannotDrawGetsAPlainMessage() {
        Pdf.open(form).use { doc ->
            val e = assertFailsWith<IllegalArgumentException> { doc.setFormValue("email", listOf("Привет")) }
            assertTrue(e.message!!.contains("Latin-alphabet"), e.message)
            assertFalse(doc.canUndo); assertEquals(emptyList(), doc.field("email").values)
        }
    }

    @Test fun aLockedFieldCannotBeChanged() {
        val copy = File.createTempFile("lockedform", ".pdf")
        org.apache.pdfbox.Loader.loadPDF(form).use { d ->
            d.documentCatalog.acroForm.getField("email").isReadOnly = true
            d.save(copy)
        }
        Pdf.open(copy).use { doc ->
            assertTrue(doc.field("email").readOnly)
            val e = assertFailsWith<IllegalArgumentException> { doc.setFormValue("email", listOf("x@y.z")) }
            assertTrue(e.message!!.contains("locked"), e.message)
        }
        copy.delete()
    }

    @Test fun otherNotesAndTheRestOfTheFormSurviveAFill() {
        Pdf.open(form).use { doc ->
            doc.setFormValue("email", listOf("a@b.c"))
            assertEquals(listOf("Amina Wanjiru"), doc.field("full_name").values)
            assertEquals(listOf("Nairobi"), doc.field("city").values)
            assertEquals(20, doc.view.formFields().size)
            assertNull(doc.view.allNotes().firstOrNull(), "filling a form adds no note")
        }
    }

    private fun assertFalse(v: Boolean) = kotlin.test.assertFalse(v)
}
