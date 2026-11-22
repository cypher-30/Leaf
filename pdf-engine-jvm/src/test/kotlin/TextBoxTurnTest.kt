import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** F020: turning a text box a quarter turn at a time, on pages turned all four ways; the words follow the box and keep their style. */
class TextBoxTurnTest {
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
    private val start = PageRect(0.2f, 0.3f, 0.8f, 0.36f)
    private fun open(rot: Int, text: String = "Turn me round") =
        Pdf.open("t.pdf", blank(rot)).also { it.addNotes(listOf(Note.TextBox(0, 0xC62828, start, text, 14f))) }
    /** Width and height of [r] in points as shown on a page of [rot]. */
    private fun pts(r: PageRect, rot: Int): Pair<Float, Float> {
        val (w, h) = if (rot % 180 == 0) 300f to 400f else 400f to 300f
        return (r.right - r.left) * w to (r.bottom - r.top) * h
    }
    private fun inside(dark: PageRect, box: PageRect) =
        dark.left >= box.left - 0.03f && dark.top >= box.top - 0.03f && dark.right <= box.right + 0.03f && dark.bottom <= box.bottom + 0.03f

    @Test fun aQuarterTurnStandsTheBoxAndItsWordsOnEndOnEveryPageTurn() {
        for (rot in listOf(0, 90, 180, 270)) open(rot).use { doc ->
            val before = doc.view.notes(0).single()
            assertEquals(0, before.turn, "page turn $rot: a new box is upright")
            val (w0, h0) = pts(before.bounds, rot)
            val darkBefore = darkBox(doc.view.render(0, 600))!!
            val (dw0, dh0) = pts(darkBefore, rot)
            assertTrue(dw0 > dh0 * 2, "page turn $rot: upright words run across: $darkBefore")

            doc.turnTextBox(before.id, 1)
            val n = doc.view.notes(0).single()
            assertEquals(90, n.turn, "page turn $rot: turned right once")
            assertEquals("Turn me round", n.text); assertEquals(0xC62828, n.colour); assertEquals(14f, n.sizePt)
            val (w1, h1) = pts(n.bounds, rot)
            assertTrue(kotlin.math.abs(w1 - h0) < 2f && kotlin.math.abs(h1 - w0) < 2f, "page turn $rot: width and height swap: $w0 x $h0 -> $w1 x $h1")
            val cx0 = (before.bounds.left + before.bounds.right) / 2; val cx1 = (n.bounds.left + n.bounds.right) / 2
            assertTrue(kotlin.math.abs(cx0 - cx1) < 0.02f, "page turn $rot: turns about its middle")
            val dark = darkBox(doc.view.render(0, 600))!!
            val (dw, dh) = pts(dark, rot)
            assertTrue(dh > dw * 2, "page turn $rot: the words now run down the page: $dark")
            assertTrue(inside(dark, n.bounds), "page turn $rot: the words are inside the box: $dark vs ${n.bounds}")

            doc.turnTextBox(n.id, 1)
            val upside = doc.view.notes(0).single()
            assertEquals(180, upside.turn)
            val dark2 = darkBox(doc.view.render(0, 600))!!
            assertTrue(pts(dark2, rot).let { it.first > it.second * 2 } && inside(dark2, upside.bounds), "page turn $rot: upside down, inside the box: $dark2 vs ${upside.bounds}")

            doc.turnTextBox(upside.id, -3) // three quarter turns to the left = one to the right
            assertEquals(270, doc.view.notes(0).single().turn)
            doc.undo(); doc.undo(); doc.undo()
            val back = doc.view.notes(0).single()
            assertEquals(0, back.turn, "page turn $rot: three Undos put it back")
            assertTrue(kotlin.math.abs(back.bounds.top - before.bounds.top) < 0.01f)
        }
    }

    @Test fun movingResizingAndRestylingKeepTheTurnAndATurnedBoxGrowsSideways() {
        open(0, "This sentence is long enough to wrap onto more than one line.").use { doc ->
            val id = doc.view.notes(0).single().id
            doc.turnTextBox(id, 1)
            val turned = doc.view.notes(0).single()
            doc.styleTextBox(id, 20f, null)
            assertEquals(90, doc.view.notes(0).single().turn, "restyling keeps the turn")
            val b = doc.view.notes(0).single().bounds
            // shorter: the lines now run along a shorter height, so more lines, and the box grows to the left (turned clockwise)
            doc.moveNote(id, PageRect(b.left, b.top, b.right, b.top + 0.25f))
            val moved = doc.view.notes(0).single()
            assertEquals(90, moved.turn, "moving keeps the turn")
            assertTrue(kotlin.math.abs(moved.bounds.right - b.right) < 0.01f, "the right edge, where the first line is, stays")
            assertTrue(moved.bounds.right - moved.bounds.left > b.right - b.left, "grows to the left for more lines: ${b} -> ${moved.bounds}")
            val dark = darkBox(doc.view.render(0, 600))!!
            assertTrue(inside(dark, moved.bounds), "all the words are inside: $dark vs ${moved.bounds}")
            assertTrue(turned.bounds.top >= 0f && moved.bounds.left >= 0f)
        }
    }

    @Test fun onlyTextBoxesTurnAndATurnOfNothingChangesNothing() {
        open(0).use { doc ->
            doc.addNotes(listOf(Note.Comment(0, 0xFFD54F, PagePoint(0.5f, 0.5f), "a comment")))
            val comment = doc.view.notes(0).first { it.kind == NoteKind.Comment }.id
            assertTrue(assertFailsWith<Exception> { doc.turnTextBox(comment, 1) }.message!!.contains("Only text boxes"))
            val box = doc.view.notes(0).first { it.kind == NoteKind.Text }
            val rev = doc.revision
            doc.turnTextBox(box.id, 4)
            assertEquals(0, doc.view.notes(0).first { it.kind == NoteKind.Text }.turn)
            assertTrue(doc.revision - rev <= 1)
        }
    }
}
