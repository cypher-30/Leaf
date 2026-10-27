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

/** A signature placed over a form field must not be half hidden by the field (PDFium draws form fields last; Leaf draws its pictures over them). */
class PictureOverFormTest {
    private val form = java.io.File("../testdata/leaf-test-2-form.pdf")
    private fun png(argb: (Int, Int) -> Int): ByteArray {
        val img = BufferedImage(100, 40, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 40) for (x in 0 until 100) img.setRGB(x, y, argb(x, y))
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }
    private fun dark(b: PageBitmap, x: Int, y: Int) = (b.bgra[(y * b.width + x) * 4].toInt() and 255) < 60

    @Test fun aSolidPictureCoversTheWholeFieldNotJustTheEdges() {
        Pdf.open(form).use { doc ->
            val b = doc.view.formFields().first { it.name == "signature_name" }.spots.single().bounds
            doc.addNotes(listOf(Note.Picture(1, PageRect(b.left, b.top - 0.02f, b.right, b.bottom + 0.02f), png { _, _ -> 0xFF000000.toInt() }, "S")))
            val bmp = doc.view.render(1, 800)
            val cx = ((b.left + b.right) / 2 * bmp.width).toInt()
            for (y in ((b.top - 0.015f) * bmp.height).toInt()..((b.bottom + 0.015f) * bmp.height).toInt()) assertTrue(dark(bmp, cx, y), "black at row $y, including inside the field")
        }
    }

    @Test fun aSeeThroughPictureLeavesTheFieldsTextVisible() {
        Pdf.open(form).use { doc ->
            val field = doc.view.formFields().first { it.name == "full_name" }.spots.single().bounds
            val before = doc.view.render(0, 1000)
            doc.addNotes(listOf(Note.Picture(0, PageRect(field.left, field.top, field.right, field.bottom), png { x, y -> if (x == 3 && y == 3) 0xFF000000.toInt() else 0 }, "S")))
            val after = doc.view.render(0, 1000)
            var same = 0; var total = 0
            for (y in (field.top * before.height).toInt() + 4..(field.bottom * before.height).toInt() - 4) for (x in (field.left * before.width).toInt() + 40..(field.right * before.width).toInt() - 4) { total++; if (dark(before, x, y) == dark(after, x, y)) same++ }
            assertTrue(same > total * 0.98, "the typed name still shows through an empty picture: $same of $total unchanged")
        }
    }

    @Test fun aDocumentWithoutAFormIsRenderedAsBefore() {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> d.addPage(PDPage(PDRectangle(300f, 200f))); d.save(out) }
        Pdf.open("flat.pdf", out.toByteArray()).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, PageRect(0.2f, 0.2f, 0.6f, 0.4f), png { _, _ -> 0xFF000000.toInt() }, "S")))
            val b = doc.view.render(0, 600)
            assertTrue(dark(b, (0.4f * b.width).toInt(), (0.3f * b.height).toInt()), "PDFium's own drawing of the stamp is used")
        }
    }
}

/** Moving and resizing a placed picture, and reading its image back. */
class PictureMoveTest {
    private fun marked(): ByteArray {
        val img = BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 40) for (x in 0 until 80) img.setRGB(x, y, if (x < 20 && y < 20) 0xFFFF0000.toInt() else 0xFF0000FF.toInt())
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }
    private fun page(turn: Int): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> val p = PDPage(PDRectangle(400f, 300f)); p.cropBox = PDRectangle(20f, 30f, 300f, 220f); p.rotation = turn; d.addPage(p); d.save(out) }
        return out.toByteArray()
    }
    private fun PageBitmap.px(x: Int, y: Int): Triple<Int, Int, Int> { val i = (y * width + x) * 4; return Triple(bgra[i].toInt() and 255, bgra[i + 1].toInt() and 255, bgra[i + 2].toInt() and 255) }

    @Test fun movingAndResizingKeepsThePictureUprightOnEveryTurnAndIsOneUndoStep() {
        for (turn in listOf(0, 90, 180, 270)) Pdf.open("p.pdf", page(turn)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, PageRect(0.1f, 0.1f, 0.4f, 0.25f), marked(), "Signature")))
            val id = doc.view.allNotes().single().id
            val to = PageRect(0.5f, 0.5f, 0.9f, 0.5f + 0.4f * 300f / 220f * 0.5f * (if (turn == 90 || turn == 270) 220f / 300f else 1f))
            doc.moveNote(id, to)
            val moved = doc.view.allNotes().single()
            assertTrue(kotlin.math.abs(moved.bounds.left - to.left) < 0.01f && kotlin.math.abs(moved.bounds.top - to.top) < 0.01f && kotlin.math.abs(moved.bounds.right - to.right) < 0.01f, "turn $turn: ${moved.bounds}")
            val bmp = doc.view.render(0, 1200)
            val x0 = (to.left * bmp.width).toInt(); val y0 = (to.top * bmp.height).toInt(); val w = ((to.right - to.left) * bmp.width).toInt(); val h = ((to.bottom - to.top) * bmp.height).toInt()
            val tl = bmp.px(x0 + w / 16, y0 + h / 8); val br = bmp.px(x0 + w - w / 16, y0 + h - h / 8)
            assertTrue(tl.first > 200 && tl.third < 80, "turn $turn: red corner stays top-left, was $tl")
            assertTrue(br.third > 200 && br.first < 80, "turn $turn: the rest is blue, was $br")
            val old = bmp.px((0.15f * bmp.width).toInt(), (0.15f * bmp.height).toInt())
            assertTrue(old.first > 240 && old.second > 240 && old.third > 240, "turn $turn: nothing is left at the old place, was $old")
            doc.undo(); assertTrue(kotlin.math.abs(doc.view.allNotes().single().bounds.left - 0.1f) < 0.01f, "undo brings it back")
        }
    }

    @Test fun thePictureCanBeReadBackUpright() {
        for (turn in listOf(0, 90, 180, 270)) Pdf.open("p.pdf", page(turn)).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, PageRect(0.1f, 0.1f, 0.4f, 0.25f), marked(), "Signature")))
            val png = doc.view.notePicture(doc.view.allNotes().single().id)!!
            val img = javax.imageio.ImageIO.read(png.inputStream())
            assertEquals(80, img.width); assertEquals(40, img.height)
            assertEquals(0xFFFF0000.toInt(), img.getRGB(5, 5), "turn $turn: red corner top-left"); assertEquals(0xFF0000FF.toInt(), img.getRGB(70, 30))
        }
    }

    @Test fun otherNotesCannotBeMovedAndNothingIsLeftBehind() {
        Pdf.open("p.pdf", page(0)).use { doc ->
            doc.addNotes(listOf(Note.Comment(0, 0xB4372B, leaf.pdf.PagePoint(0.3f, 0.3f), "hi")))
            val e = assertFailsWith<IllegalArgumentException> { doc.moveNote(doc.view.allNotes().single().id, PageRect(0.5f, 0.5f, 0.6f, 0.6f)) }
            assertTrue(e.message!!.contains("Only pictures and text boxes"), e.message)
            doc.undo(); assertEquals(0, doc.view.allNotes().size, "the failed move left no extra undo step")
            assertEquals(null, doc.view.notePicture("nm:nothing"))
        }
    }
}
