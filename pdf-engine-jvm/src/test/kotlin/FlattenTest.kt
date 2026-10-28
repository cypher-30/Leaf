import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlattenTest {
    private fun testFile(name: String) = File("../testdata/$name").also { require(it.exists()) { "missing ${it.absolutePath}" } }

    private fun difference(a: PageBitmap, b: PageBitmap): Double {
        assertEquals(a.width, b.width); assertEquals(a.height, b.height)
        var diff = 0
        for (i in a.bgra.indices step 4) if ((0..2).any { k -> kotlin.math.abs((a.bgra[i + k].toInt() and 255) - (b.bgra[i + k].toInt() and 255)) > 24 }) diff++
        return diff.toDouble() / (a.width * a.height)
    }

    private fun png(): ByteArray {
        val img = BufferedImage(60, 30, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 30) for (x in 0 until 60) img.setRGB(x, y, if ((x / 6 + y / 6) % 2 == 0) 0xFFB4372B.toInt() else 0x00000000)
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun someNotes(page: Int = 0): List<Note> = listOf(
        Note.Markup(page, NoteColours.markers[0], MarkupKind.Highlight, listOf(PageRect(0.1f, 0.38f, 0.6f, 0.43f))),
        Note.Markup(page, NoteColours.pens[2], MarkupKind.Underline, listOf(PageRect(0.1f, 0.5f, 0.6f, 0.54f))),
        Note.Ink(page, NoteColours.pens[3], listOf(listOf(PagePoint(0.1f, 0.6f), PagePoint(0.2f, 0.65f), PagePoint(0.3f, 0.6f))), 3f),
        Note.Shape(page, NoteColours.pens[4], ShapeKind.Rectangle, PagePoint(0.1f, 0.7f), PagePoint(0.4f, 0.78f), 2f, false),
        Note.Shape(page, NoteColours.pens[5], ShapeKind.Arrow, PagePoint(0.5f, 0.7f), PagePoint(0.9f, 0.78f), 2f, false),
        Note.TextBox(page, NoteColours.pens[0], PageRect(0.1f, 0.8f, 0.6f, 0.86f), "Flatten me", 14f),
        Note.Picture(page, PageRect(0.65f, 0.86f, 0.9f, 0.93f), png(), "Leaf picture"),
    )

    @Test fun notesLookTheSameAfterFlatteningAndAreNoLongerNotes() {
        for (turn in listOf(0, 90, 180, 270)) {
            Pdf.open(testFile("leaf-test-1-report.pdf")).use { doc ->
                if (turn != 0) doc.rotatePage(0, turn)
                doc.addNotes(someNotes())
                val before = doc.view.render(0, 600)
                val survey = doc.flattenSurvey()
                assertEquals(7, survey.notes + survey.notesLeft, "turn $turn")
                val r = doc.flatten(notes = true, forms = false)
                assertEquals(survey.notes, r.notes); assertEquals(survey.notesLeft, r.notesLeft)
                assertEquals(r.notesLeft, doc.view.allNotes().size, "only the notes that could not be drawn stay notes (turn $turn)")
                assertTrue(r.notes >= 6, "turn $turn: ${r.notes} flattened")
                val d = difference(before, doc.view.render(0, 600))
                assertTrue(d < 0.005, "turn $turn: the page looks different ($d)")
            }
        }
    }

    @Test fun undoPutsTheNotesBack() {
        Pdf.open(testFile("leaf-test-1-report.pdf")).use { doc ->
            doc.addNotes(someNotes())
            val count = doc.view.allNotes().size
            doc.flatten(notes = true, forms = false)
            assertTrue(doc.view.allNotes().size < count)
            doc.undo()
            assertEquals(count, doc.view.allNotes().size)
        }
    }

    @Test fun aNoteWithoutAPictureOfItsOwnIsLeftAndCounted() {
        val bytes = ByteArrayOutputStream().also { o -> PDDocument().use { d -> val p = PDPage(PDRectangle(300f, 400f)); d.addPage(p)
            p.annotations = mutableListOf(PDAnnotationText().also { it.rectangle = PDRectangle(20f, 300f, 20f, 20f); it.contents = "no picture" }); d.save(o) } }.toByteArray()
        Pdf.open("t.pdf", bytes).use { doc ->
            val r = doc.flatten(notes = true, forms = false)
            assertEquals(0, r.notes); assertEquals(1, r.notesLeft)
            val copy = File.createTempFile("flat", ".pdf").also { it.delete(); it.deleteOnExit() }
            doc.saveCopy(copy)
            Loader.loadPDF(copy).use { assertEquals(1, it.getPage(0).annotations.size) }
        }
    }

    @Test fun formAnswersLookTheSameAndTheFieldsAreGone() {
        Pdf.open(testFile("leaf-test-2-form.pdf")).use { doc ->
            doc.setFormValue("email", listOf("amina@example.org"))
            val before = doc.view.render(0, 900)
            val survey = doc.flattenSurvey()
            assertTrue(survey.formFields >= 20, "fields ${survey.formFields}")
            val r = doc.flatten(notes = false, forms = true)
            assertEquals(survey.formFields, r.formFields)
            assertTrue(doc.view.formFields().isEmpty(), "fields remain")
            val d = difference(before, doc.view.render(0, 900))
            assertTrue(d < 0.01, "the form looks different ($d)")
            doc.undo()
            assertTrue(doc.view.formFields().isNotEmpty())
        }
    }

    @Test fun aPlainFileHasNothingToFlatten() {
        Pdf.open(testFile("leaf-test-1-report.pdf")).use { doc ->
            val s = doc.flattenSurvey(); assertEquals(0, s.notes); assertEquals(0, s.formFields)
        }
    }
}
