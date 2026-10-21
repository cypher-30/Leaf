import leaf.pdf.Note
import leaf.pdf.NoteKind
import leaf.pdf.PageBitmap
import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A picture (the signature) placed on a page: upright on all four turns with a crop box that does not start at the origin. */
class PictureNoteTest {
    /** 80x40: blue everywhere, with a red 20x20 square in the TOP-LEFT corner, so any wrong turn or flip shows. */
    private fun marked(): ByteArray {
        val img = BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 40) for (x in 0 until 80) img.setRGB(x, y, if (x < 20 && y < 20) 0xFFFF0000.toInt() else 0xFF0000FF.toInt())
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun pageWith(turn: Int): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val p = PDPage(PDRectangle(400f, 300f)); p.cropBox = PDRectangle(20f, 30f, 300f, 220f); p.rotation = turn
            d.addPage(p); d.save(out)
        }
        return out.toByteArray()
    }

    private fun PageBitmap.px(x: Int, y: Int): Triple<Int, Int, Int> { val i = (y * width + x) * 4; return Triple(bgra[i].toInt() and 255, bgra[i + 1].toInt() and 255, bgra[i + 2].toInt() and 255) }
    private fun red(c: Triple<Int, Int, Int>) = c.first > 200 && c.second < 80 && c.third < 80
    private fun blue(c: Triple<Int, Int, Int>) = c.third > 200 && c.first < 80 && c.second < 80

    @Test fun theSignatureReadsUprightOnEveryTurn() {
        for (turn in listOf(0, 90, 180, 270)) {
            Pdf.open("p.pdf", pageWith(turn)).use { doc ->
                val where = PageRect(0.2f, 0.3f, 0.8f, 0.6f)   // 2:1, like the picture, as displayed
                val shown = doc.view.pageSize(0)
                val aspectOk = (where.right - where.left) * shown.widthPt / ((where.bottom - where.top) * shown.heightPt)
                assertTrue(aspectOk > 0.5f)
                doc.addNotes(listOf(Note.Picture(0, where, marked(), "Signature")))
                val bmp = doc.view.render(0, 1200)
                val x0 = (where.left * bmp.width).toInt(); val x1 = (where.right * bmp.width).toInt()
                val y0 = (where.top * bmp.height).toInt(); val y1 = (where.bottom * bmp.height).toInt()
                val w = x1 - x0; val h = y1 - y0
                val topLeft = bmp.px(x0 + w / 16, y0 + h / 8)
                val bottomRight = bmp.px(x1 - w / 16, y1 - h / 8)
                val topRight = bmp.px(x1 - w / 16, y0 + h / 8)
                assertTrue(red(topLeft), "turn $turn: the red corner is at the top-left, was $topLeft")
                assertTrue(blue(bottomRight) && blue(topRight), "turn $turn: the rest is blue, was $bottomRight / $topRight")
                val n = doc.view.allNotes().single()
                assertEquals(NoteKind.Picture, n.kind)
                assertTrue(kotlin.math.abs(n.bounds.left - where.left) < 0.01f && kotlin.math.abs(n.bounds.bottom - where.bottom) < 0.01f, "turn $turn: bounds ${n.bounds}")
            }
        }
    }

    @Test fun aSeeThroughBackgroundShowsThePageUnderneath() {
        val img = BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB)   // all transparent except a black dot
        img.setRGB(5, 5, 0xFF000000.toInt())
        val png = ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, PageRect(0.2f, 0.3f, 0.8f, 0.6f), png, "Signature")))
            val bmp = doc.view.render(0, 800)
            val c = bmp.px((0.5f * bmp.width).toInt(), (0.45f * bmp.height).toInt())
            assertTrue(c.first > 240 && c.second > 240 && c.third > 240, "the empty part stays white, was $c")
        }
    }

    @Test fun oneUndoStepAndNothingIsLeftBehind() {
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, PageRect(0.2f, 0.3f, 0.8f, 0.6f), marked(), "Signature")))
            assertEquals(1, doc.view.allNotes().size)
            doc.undo(); assertEquals(0, doc.view.allNotes().size)
            doc.redo(); assertEquals(1, doc.view.allNotes().size)
            doc.deleteNote(doc.view.allNotes().single().id); assertEquals(0, doc.view.allNotes().size)
        }
    }

    @Test fun anUnreadablePictureIsRefusedInPlainWordsWithNoUndoStep() {
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            val e = assertFailsWith<IllegalArgumentException> { doc.addNotes(listOf(Note.Picture(0, PageRect(0.2f, 0.3f, 0.8f, 0.6f), byteArrayOf(1, 2, 3), "x"))) }
            assertTrue(e.message!!.contains("could not read"), e.message)
            assertTrue(!doc.canUndo && !doc.dirty)
        }
    }
}
