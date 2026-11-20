import leaf.pdf.Note
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F020: a picture note turned by any angle keeps its middle and size; the box grows to hold the turned corners; one undo step. */
class PictureTiltTest {
    private fun png(w: Int = 200, h: Int = 100): ByteArray {
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        img.createGraphics().apply { color = java.awt.Color(20, 90, 60); fillRect(0, 0, w, h); dispose() }
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun tiltingKeepsTheMiddleAndGrowsTheBox() {
        Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { d ->
            d.addNotes(listOf(Note.Picture(1, PageRect(0.3f, 0.3f, 0.5f, 0.4f), png(), "Picture")))
            val before = d.view.allNotes().last { it.kind == NoteKind.Picture }
            d.tiltPicture(before.id, 30f)
            val after = d.view.allNotes().last { it.kind == NoteKind.Picture }
            val b = before.bounds; val a = after.bounds
            assertTrue(abs((a.left + a.right) / 2 - (b.left + b.right) / 2) < 0.005f && abs((a.top + a.bottom) / 2 - (b.top + b.bottom) / 2) < 0.005f, "same middle")
            assertTrue(a.right - a.left > b.right - b.left && a.bottom - a.top > b.bottom - b.top, "the box grows to hold the turned corners")
            assertEquals(2, d.revision)
            d.undo(); assertEquals(b.right - b.left, d.view.allNotes().last { it.kind == NoteKind.Picture }.bounds.let { it.right - it.left }, 0.001f)
            assertTrue(runCatching { d.tiltPicture(before.id, 0f) }.exceptionOrNull()!!.message!!.contains("between -180 and 180"))
        }
    }
}
