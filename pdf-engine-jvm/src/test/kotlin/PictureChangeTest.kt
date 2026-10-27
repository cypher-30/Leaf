import leaf.pdf.Note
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Turning and cropping a placed picture: the pixels, the place on the page, every page turn, and one undo step. */
class PictureChangeTest {
    /** 80x40: blue, with a red 20x20 square in the TOP-LEFT and a green 20x20 square in the BOTTOM-RIGHT, so any wrong turn, flip or crop shows. */
    private fun marked(): ByteArray {
        val img = BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 40) for (x in 0 until 80) img.setRGB(x, y, when { x < 20 && y < 20 -> 0xFFFF0000.toInt(); x >= 60 && y >= 20 -> 0xFF00FF00.toInt(); else -> 0xFF0000FF.toInt() })
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun pageWith(turn: Int): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> d.addPage(PDPage(PDRectangle(400f, 300f)).also { it.rotation = turn }); d.save(out) }
        return out.toByteArray()
    }

    private fun PageBitmap.px(x: Int, y: Int): Triple<Int, Int, Int> { val i = (y * width + x) * 4; return Triple(bgra[i].toInt() and 255, bgra[i + 1].toInt() and 255, bgra[i + 2].toInt() and 255) }
    private fun red(c: Triple<Int, Int, Int>) = c.first > 200 && c.second < 80 && c.third < 80
    private fun green(c: Triple<Int, Int, Int>) = c.second > 200 && c.first < 80 && c.third < 80
    private fun blue(c: Triple<Int, Int, Int>) = c.third > 200 && c.first < 80 && c.second < 80

    /** The colour a fraction (fx, fy) of the way across and down the picture's rectangle. */
    private fun at(bmp: PageBitmap, r: PageRect, fx: Float, fy: Float) =
        bmp.px(((r.left + (r.right - r.left) * fx) * bmp.width).toInt(), ((r.top + (r.bottom - r.top) * fy) * bmp.height).toInt())

    private val where = PageRect(0.2f, 0.3f, 0.8f, 0.6f)

    @Test fun aQuarterTurnRightMovesTheRedCornerToTheTopRightAndSwapsTheShapeAboutTheCentre() {
        for (pageTurn in listOf(0, 90, 180, 270)) Pdf.open("p.pdf", pageWith(pageTurn)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, where, marked(), "Picture")))
            val id = doc.view.allNotes().single().id
            val before = doc.view.allNotes().single().bounds
            doc.changePicture(id, 1, null)
            val n = doc.view.allNotes().single()
            val page = doc.view.pageSize(0)
            val wPt = (n.bounds.right - n.bounds.left) * page.widthPt; val hPt = (n.bounds.bottom - n.bounds.top) * page.heightPt
            val wBefore = (before.right - before.left) * page.widthPt; val hBefore = (before.bottom - before.top) * page.heightPt
            assertTrue(kotlin.math.abs(wPt - hBefore) < 1.5f && kotlin.math.abs(hPt - wBefore) < 1.5f, "page turn $pageTurn: width and height swap ($wPt x $hPt from $wBefore x $hBefore)")
            val cxBefore = (before.left + before.right) / 2; val cyBefore = (before.top + before.bottom) / 2
            assertTrue(kotlin.math.abs((n.bounds.left + n.bounds.right) / 2 - cxBefore) < 0.01f && kotlin.math.abs((n.bounds.top + n.bounds.bottom) / 2 - cyBefore) < 0.01f, "page turn $pageTurn: same centre")
            val bmp = doc.view.render(0, 1200)
            // clockwise: top-left goes to top-right, bottom-right goes to bottom-left
            assertTrue(red(at(bmp, n.bounds, 0.9f, 0.06f)), "page turn $pageTurn: red at the top-right, was ${at(bmp, n.bounds, 0.9f, 0.06f)}")
            assertTrue(green(at(bmp, n.bounds, 0.1f, 0.94f)), "page turn $pageTurn: green at the bottom-left, was ${at(bmp, n.bounds, 0.1f, 0.94f)}")
        }
    }

    @Test fun fourTurnsAreTheSamePictureAndANegativeTurnGoesTheOtherWay() {
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, where, marked(), "Picture")))
            val id = doc.view.allNotes().single().id
            doc.changePicture(id, -1, null) // counter-clockwise: top-left goes to the bottom-left
            var n = doc.view.allNotes().single(); var bmp = doc.view.render(0, 1200)
            assertTrue(red(at(bmp, n.bounds, 0.1f, 0.94f)), "red at the bottom-left, was ${at(bmp, n.bounds, 0.1f, 0.94f)}")
            doc.changePicture(id, 1, null)
            n = doc.view.allNotes().single(); bmp = doc.view.render(0, 1200)
            assertTrue(red(at(bmp, n.bounds, 0.06f, 0.1f)) && green(at(bmp, n.bounds, 0.94f, 0.9f)), "back as it was")
            assertTrue(kotlin.math.abs(n.bounds.left - where.left) < 0.01f && kotlin.math.abs(n.bounds.right - where.right) < 0.01f)
            doc.changePicture(id, 4, null) // a full turn changes nothing
            n = doc.view.allNotes().single(); bmp = doc.view.render(0, 1200)
            assertTrue(red(at(bmp, n.bounds, 0.06f, 0.1f)))
        }
    }

    @Test fun aCropKeepsThePartThatIsLeftWhereItWasAtTheSameSize() {
        for (pageTurn in listOf(0, 90, 180, 270)) Pdf.open("p.pdf", pageWith(pageTurn)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, where, marked(), "Picture")))
            val id = doc.view.allNotes().single().id
            // keep the right half: blue on the left of it, the green square at its bottom-right
            doc.changePicture(id, 0, PageRect(0.5f, 0f, 1f, 1f))
            val n = doc.view.allNotes().single()
            val width = where.right - where.left
            assertTrue(kotlin.math.abs(n.bounds.left - (where.left + width / 2)) < 0.01f && kotlin.math.abs(n.bounds.right - where.right) < 0.01f, "page turn $pageTurn: the right half stays put, was ${n.bounds}")
            assertTrue(kotlin.math.abs(n.bounds.top - where.top) < 0.01f && kotlin.math.abs(n.bounds.bottom - where.bottom) < 0.01f)
            val bmp = doc.view.render(0, 1200)
            assertTrue(blue(at(bmp, n.bounds, 0.1f, 0.1f)), "page turn $pageTurn: no red any more, was ${at(bmp, n.bounds, 0.1f, 0.1f)}")
            assertTrue(green(at(bmp, n.bounds, 0.9f, 0.9f)), "page turn $pageTurn: the green square is at the bottom-right")
        }
    }

    @Test fun aCropAndATurnTogetherAndOneUndoStepGoesBackToBoth() {
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, where, marked(), "Picture")))
            val id = doc.view.allNotes().single().id
            val before = doc.view.allNotes().single().bounds
            doc.changePicture(id, 1, PageRect(0f, 0f, 0.5f, 1f)) // the left half (red at top-left), then turned right: red at the top-right of a tall picture
            val n = doc.view.allNotes().single(); val bmp = doc.view.render(0, 1200)
            assertTrue(n.bounds.bottom - n.bounds.top > (n.bounds.right - n.bounds.left) * 0.5f, "the kept half, turned, is taller than wide")
            assertTrue(red(at(bmp, n.bounds, 0.9f, 0.06f)), "red at the top-right, was ${at(bmp, n.bounds, 0.9f, 0.06f)}")
            doc.undo()
            val back = doc.view.allNotes().single().bounds
            assertTrue(kotlin.math.abs(back.left - before.left) < 0.005f && kotlin.math.abs(back.right - before.right) < 0.005f, "one Undo goes back to the picture as placed")
            val b2 = doc.view.render(0, 1200)
            assertTrue(red(at(b2, back, 0.06f, 0.1f)) && green(at(b2, back, 0.94f, 0.9f)))
        }
    }

    @Test fun aTurnedPictureIsPulledBackOntoThePageAndBigOnesShrinkToFit() {
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            // wide picture hard against the left edge of a landscape page: a quarter turn makes it taller than it is wide, still on the page
            doc.addNotes(listOf(Note.Picture(0, PageRect(0f, 0.4f, 0.95f, 0.6f), marked(), "Picture")))
            val id = doc.view.allNotes().single().id
            doc.changePicture(id, 1, null)
            val n = doc.view.allNotes().single().bounds
            assertTrue(n.left >= -0.001f && n.right <= 1.001f && n.top >= -0.001f && n.bottom <= 1.001f, "still on the page: $n")
        }
    }

    @Test fun badRequestsAreRefusedInPlainWordsAndLeaveTheDocumentAlone() {
        Pdf.open("p.pdf", pageWith(0)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, where, marked(), "Picture"), Note.Comment(0, 0xFFD54F, leaf.pdf.PagePoint(0.1f, 0.1f), "hello")))
            val notes = doc.view.allNotes()
            val pic = notes.first { it.kind == leaf.pdf.NoteKind.Picture }.id; val comment = notes.first { it.kind == leaf.pdf.NoteKind.Comment }.id
            val e = assertFailsWith<Exception> { doc.changePicture(comment, 1, null) }
            assertTrue(e.message!!.contains("pictures"), e.message)
            assertFailsWith<Exception> { doc.changePicture(pic, 0, PageRect(0.4f, 0f, 0.42f, 1f)) } // too little left
            assertFailsWith<Exception> { doc.changePicture(pic, 0, PageRect(-0.1f, 0f, 1f, 1f)) }
            assertFailsWith<Exception> { doc.changePicture("ix:0:99", 1, null) }
            assertEquals(1, doc.view.allNotes().count { it.kind == leaf.pdf.NoteKind.Picture })
        }
    }
}
