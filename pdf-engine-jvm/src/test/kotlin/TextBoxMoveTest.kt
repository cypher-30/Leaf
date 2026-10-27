import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Moving, resizing and restyling a text box that is already on the page: the words stay, the box is drawn again, one undo step each. */
class TextBoxMoveTest {
    private fun blank(rotation: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> d.addPage(PDPage(PDRectangle(300f, 400f)).also { it.rotation = rotation }); d.save(out) }
        return out.toByteArray()
    }
    private fun darkBox(img: PageBitmap): PageRect? {
        var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = -1; var b = -1
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val i = (y * img.width + x) * 4
            if ((img.bgra[i].toInt() and 255) < 0x90 || (img.bgra[i + 1].toInt() and 255) < 0x90 || (img.bgra[i + 2].toInt() and 255) < 0x90) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
        }
        return if (r < 0) null else PageRect(l.toFloat() / img.width, t.toFloat() / img.height, (r + 1f) / img.width, (b + 1f) / img.height)
    }
    private val black = NoteColours.pens[0]
    private val start = PageRect(0.1f, 0.1f, 0.6f, 0.2f)
    private fun open(rot: Int = 0, text: String = "Hello Leaf", size: Float = 14f, colour: Int = black) =
        Pdf.open("t.pdf", blank(rot)).also { it.addNotes(listOf(Note.TextBox(0, colour, start, text, size))) }
    private fun near(a: Float, b: Float, tol: Float = 0.012f) = kotlin.math.abs(a - b) < tol

    @Test fun aMovedBoxKeepsItsWordsSizeAndColourAndTheTextFollowsIt() {
        for (rot in listOf(0, 90, 180, 270)) open(rot, colour = 0xC62828).use { doc ->
            val before = doc.view.notes(0).single()
            val to = PageRect(0.3f, 0.55f, 0.3f + (start.right - start.left), 0.55f + (start.bottom - start.top))
            doc.moveNote(before.id, to)
            val n = doc.view.notes(0).single()
            assertEquals("Hello Leaf", n.text); assertEquals(0xC62828, n.colour); assertEquals(14f, n.sizePt)
            assertTrue(near(n.bounds.left, to.left) && near(n.bounds.top, to.top), "turn $rot: at the new place ${n.bounds.left},${n.bounds.top}")
            val dark = darkBox(doc.view.render(0, 900))!!
            assertTrue(dark.left >= to.left - 0.02f && dark.top >= to.top - 0.02f && dark.right <= to.right + 0.02f, "turn $rot: the words are drawn inside the new box: $dark")
            doc.undo()
            assertTrue(near(doc.view.notes(0).single().bounds.top, start.top), "turn $rot: one Undo puts it back")
        }
    }

    @Test fun aNarrowerBoxWrapsTheWordsAndGrowsDownAWiderOneNeedsLess() {
        open(text = "This is a sentence that wraps when the box is narrow.", size = 12f).use { doc ->
            val id = doc.view.notes(0).single().id
            val wide = doc.view.notes(0).single().bounds
            doc.moveNote(id, PageRect(wide.left, wide.top, wide.left + 0.2f, wide.bottom))
            val narrow = doc.view.notes(0).single().bounds
            assertTrue(narrow.bottom - narrow.top > (wide.bottom - wide.top) * 1.5f, "taller when narrow: ${wide.bottom - wide.top} -> ${narrow.bottom - narrow.top}")
            assertTrue(near(narrow.right - narrow.left, 0.2f), "the width asked for")
            assertTrue(narrow.bottom <= 1f)
            val dark = darkBox(doc.view.render(0, 900))!!
            assertTrue(dark.right <= narrow.right + 0.02f && dark.bottom <= narrow.bottom + 0.03f, "all the words are inside the narrow box: $dark vs $narrow")
        }
    }

    @Test fun sizeAndColourChangeTheBoxAndKeepTheWords() {
        open().use { doc ->
            val id = doc.view.notes(0).single().id
            val small = darkBox(doc.view.render(0, 900))!!
            doc.styleTextBox(id, 28f, null)
            val big = darkBox(doc.view.render(0, 900))!!
            assertTrue((big.right - big.left) > (small.right - small.left) * 1.6f, "twice the size is about twice as wide")
            assertEquals(28f, doc.view.notes(0).single().sizePt); assertEquals("Hello Leaf", doc.view.notes(0).single().text); assertEquals(black, doc.view.notes(0).single().colour)
            doc.styleTextBox(id, null, 0x1565C0)
            assertEquals(0x1565C0, doc.view.notes(0).single().colour); assertEquals(28f, doc.view.notes(0).single().sizePt, "colour alone leaves the size")
            doc.undo(); assertEquals(black, doc.view.notes(0).single().colour); doc.undo(); assertEquals(14f, doc.view.notes(0).single().sizePt)
        }
    }

    @Test fun badRequestsAreRefusedInPlainWordsAndNothingChanges() {
        Pdf.open("t.pdf", blank()).use { doc ->
            doc.addNotes(listOf(Note.TextBox(0, black, start, "Hello", 14f), Note.Comment(0, 0xFFD54F, PagePoint(0.5f, 0.5f), "hi")))
            val notes = doc.view.notes(0)
            val text = notes.first { it.kind == NoteKind.Text }.id; val comment = notes.first { it.kind == NoteKind.Comment }.id
            assertTrue(assertFailsWith<Exception> { doc.styleTextBox(comment, 20f, null) }.message!!.contains("text boxes"))
            assertTrue(assertFailsWith<Exception> { doc.moveNote(comment, start) }.message!!.contains("text boxes"))
            assertFailsWith<Exception> { doc.styleTextBox(text, 2f, null) }
            assertFailsWith<Exception> { doc.styleTextBox(text, 500f, null) }
            assertFailsWith<Exception> { doc.moveNote(text, PageRect(0.1f, 0.1f, 0.11f, 0.2f)) } // too narrow
            assertEquals(14f, doc.view.notes(0).first { it.kind == NoteKind.Text }.sizePt)
            assertFalse(doc.canUndo.not())
        }
    }
}
