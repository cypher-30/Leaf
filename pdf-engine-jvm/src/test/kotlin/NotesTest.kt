import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.displayedToUser
import leaf.pdf.jvm.normaliseLink
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.interactive.annotation.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NotesTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.001f

    @Test fun fractionsComeBackToUserSpaceOnAllTurns() {
        // A crop box that does not start at the origin; the corners of a box inside it go out as fractions and back.
        val corners = listOf(110f to 250f, 150f to 250f, 110f to 290f, 150f to 290f)
        for (rot in listOf(0, 90, 180, 270)) {
            for ((x, y) in corners) {
                val f = normaliseLink(x, y, x, y, 100f, 100f, 200f, 200f, rot, null, null)
                val (bx, by) = displayedToUser(f.left, f.top, 100f, 100f, 200f, 200f, rot)
                assertTrue(near(bx / 1000f, x / 1000f) && near(by / 1000f, y / 1000f), "turn $rot: ($x, $y) came back as ($bx, $by)")
            }
        }
    }

    /** [outer] contains [inner] and is at most [slack] bigger on every side (PDFBox widens a markup's box a little when it draws it). */
    private fun covers(outer: PageRect, inner: PageRect, slack: Float) =
        outer.left <= inner.left + 0.001f && outer.top <= inner.top + 0.001f && outer.right >= inner.right - 0.001f && outer.bottom >= inner.bottom - 0.001f &&
            inner.left - outer.left <= slack && inner.top - outer.top <= slack && outer.right - inner.right <= slack && outer.bottom - inner.bottom <= slack

    private fun blankPdf(rotation: Int = 0, crop: PDRectangle? = null): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val p = PDPage(PDRectangle(300f, 400f)); p.rotation = rotation
            if (crop != null) p.cropBox = crop
            d.addPage(p)
            d.save(out)
        }
        return out.toByteArray()
    }


    private fun allKinds(page: Int = 0): List<Note> = listOf(
        Note.Markup(page, NoteColours.markers[0], MarkupKind.Highlight, listOf(PageRect(0.1f, 0.1f, 0.5f, 0.15f))),
        Note.Markup(page, NoteColours.pens[2], MarkupKind.Underline, listOf(PageRect(0.1f, 0.2f, 0.5f, 0.25f))),
        Note.Markup(page, NoteColours.pens[4], MarkupKind.Strike, listOf(PageRect(0.1f, 0.3f, 0.5f, 0.35f))),
        Note.Comment(page, NoteColours.pens[3], PagePoint(0.7f, 0.1f), "Check this"),
        Note.Ink(page, NoteColours.pens[3], listOf(listOf(PagePoint(0.1f, 0.5f), PagePoint(0.2f, 0.55f), PagePoint(0.3f, 0.5f))), 3f),
        Note.Shape(page, NoteColours.pens[4], ShapeKind.Rectangle, PagePoint(0.1f, 0.6f), PagePoint(0.4f, 0.7f), 2f, false),
        Note.Shape(page, NoteColours.pens[5], ShapeKind.Ellipse, PagePoint(0.5f, 0.6f), PagePoint(0.9f, 0.7f), 2f, true),
        Note.Shape(page, NoteColours.pens[0], ShapeKind.Arrow, PagePoint(0.1f, 0.8f), PagePoint(0.6f, 0.85f), 2f, false),
        Note.Shape(page, NoteColours.pens[0], ShapeKind.Line, PagePoint(0.1f, 0.9f), PagePoint(0.6f, 0.9f), 2f, false),
    )

    @Test fun everyKindIsWrittenAndReadBack() {
        Pdf.open("blank.pdf", blankPdf()).use { doc ->
            doc.addNotes(allKinds())
            val got = doc.view.notes(0)
            assertEquals(
                listOf(NoteKind.Highlight, NoteKind.Underline, NoteKind.Strike, NoteKind.Comment, NoteKind.Drawing, NoteKind.Rectangle, NoteKind.Ellipse, NoteKind.Arrow, NoteKind.Line),
                got.map { it.kind },
            )
            assertEquals(NoteColours.markers[0], got[0].colour)
            assertEquals("Check this", got[3].text)
            assertTrue(got.all { it.id.startsWith("nm:leaf-") }, "ids ${got.map { it.id }}")
            // The highlight sits where it was put: 10%..50% across, 10%..15% down.
            val b = got[0].bounds
            assertTrue(covers(b, PageRect(0.1f, 0.1f, 0.5f, 0.15f), 0.05f), "bounds ${b.left} ${b.top} ${b.right} ${b.bottom}")
            // Leaf never writes who you are into the file.
            val saved = File.createTempFile("notes", ".pdf"); saved.delete()
            doc.saveCopy(saved)
            Loader.loadPDF(saved).use { d -> assertTrue(d.getPage(0).annotations.none { (it as? PDAnnotationMarkup)?.titlePopup?.isNotBlank() == true }) }
            saved.delete()
        }
    }

    @Test fun notesLandRightOnTurnedAndCroppedPages() {
        for (rot in listOf(0, 90, 180, 270)) {
            Pdf.open("t.pdf", blankPdf(rot, PDRectangle(20f, 30f, 240f, 320f))).use { doc ->
                doc.addNotes(listOf(Note.Markup(0, NoteColours.markers[1], MarkupKind.Highlight, listOf(PageRect(0.2f, 0.3f, 0.6f, 0.4f)))))
                val b = doc.view.notes(0).single().bounds
                assertTrue(covers(b, PageRect(0.2f, 0.3f, 0.6f, 0.4f), 0.05f), "turn $rot: ${b.left} ${b.top} ${b.right} ${b.bottom}")
            }
        }
    }

    @Test fun undoRemovesAndRedoReturns() {
        Pdf.open("blank.pdf", blankPdf()).use { doc ->
            doc.addNotes(allKinds().take(2))
            assertEquals(2, doc.view.notes(0).size)
            doc.undo(); assertEquals(0, doc.view.notes(0).size)
            doc.redo(); assertEquals(2, doc.view.notes(0).size)
            val id = doc.view.notes(0)[0].id
            doc.deleteNote(id); assertEquals(1, doc.view.notes(0).size)
            doc.undo(); assertEquals(2, doc.view.notes(0).size)
        }
    }

    @Test fun commentTextCanBeChanged() {
        Pdf.open("blank.pdf", blankPdf()).use { doc ->
            doc.addNotes(listOf(Note.Comment(0, NoteColours.pens[2], PagePoint(0.3f, 0.3f), "one")))
            doc.updateNoteText(doc.view.notes(0).single().id, "two")
            assertEquals("two", doc.view.notes(0).single().text)
        }
    }

    @Test fun anotherProgramsNoteSurvivesAnEdit() {
        val bytes = ByteArrayOutputStream().also { out ->
            PDDocument().use { d ->
                val p = PDPage(PDRectangle(300f, 400f)); d.addPage(p)
                val sq = PDAnnotationSquare(); sq.rectangle = PDRectangle(50f, 50f, 100f, 60f); sq.contents = "from elsewhere"
                p.annotations = listOf(sq)
                d.save(out)
            }
        }.toByteArray()
        Pdf.open("other.pdf", bytes).use { doc ->
            val first = doc.view.notes(0).single()
            assertEquals("ix:0:0", first.id); assertEquals("from elsewhere", first.text)
            doc.addNotes(listOf(Note.Markup(0, NoteColours.markers[0], MarkupKind.Highlight, listOf(PageRect(0.1f, 0.1f, 0.4f, 0.2f)))))
            doc.rotatePage(0, 90)
            val now = doc.view.notes(0)
            assertEquals(2, now.size); assertTrue(now.any { it.text == "from elsewhere" })
            doc.deleteNote(now.first { it.text == "from elsewhere" }.id)
            assertEquals(listOf(NoteKind.Highlight), doc.view.notes(0).map { it.kind })
        }
    }

    // ---- what PDFium draws ----

    private fun PageBitmap.pixel(x: Int, y: Int): Int { val i = (y * width + x) * 4; return ((bgra[i].toInt() and 255) shl 16) or ((bgra[i + 1].toInt() and 255) shl 8) or (bgra[i + 2].toInt() and 255) }
    private fun close(a: Int, b: Int, tol: Int = 24) = listOf(16, 8, 0).all { kotlin.math.abs(((a shr it) and 255) - ((b shr it) and 255)) <= tol }
    /** Pixels in a rectangle of the page (fractions) that are close to [colour]. */
    private fun PageBitmap.count(r: PageRect, colour: Int, tol: Int = 24): Int {
        var n = 0
        for (y in (r.top * height).toInt()..(r.bottom * height).toInt().coerceAtMost(height - 1))
            for (x in (r.left * width).toInt()..(r.right * width).toInt().coerceAtMost(width - 1)) if (close(pixel(x, y), colour, tol)) n++
        return n
    }

    /** Pixels that are dark on every channel: the text. */
    private fun PageBitmap.dark(r: PageRect): Int {
        var n = 0
        for (y in (r.top * height).toInt()..(r.bottom * height).toInt().coerceAtMost(height - 1))
            for (x in (r.left * width).toInt()..(r.right * width).toInt().coerceAtMost(width - 1)) { val p = pixel(x, y); if (listOf(16, 8, 0).all { ((p shr it) and 255) < 0x90 }) n++ }
        return n
    }

    @Test fun highlightIsDrawnOverTheText() {
        Pdf.open(report).use { doc ->
            val line = doc.view.search(0, "the").matches.first().rects.first()
            val plain = doc.view.render(0, 1190)
            val before = plain.count(line, NoteColours.markers[0])
            val darkBefore = plain.dark(line)
            doc.addNotes(listOf(Note.Markup(0, NoteColours.markers[0], MarkupKind.Highlight, listOf(line))))
            val after = doc.view.render(0, 1190).count(line, NoteColours.markers[0])
            assertTrue(after > before + 100, "marker pixels $before -> $after")
            // Text is still readable: some dark pixels remain inside the marker (multiply, not cover).
            val darkAfter = doc.view.render(0, 1190).dark(line)
            assertTrue(darkAfter >= darkBefore / 2 && darkAfter > 5, "text should still show through the marker: dark pixels $darkBefore -> $darkAfter")
        }
    }

    @Test fun inkAndShapesAreDrawn() {
        Pdf.open("blank.pdf", blankPdf()).use { doc ->
            doc.addNotes(allKinds())
            val img = doc.view.render(0, 900)
            fun has(r: PageRect, c: Int, min: Int, what: String) { val n = img.count(r, c); assertTrue(n >= min, "$what: only $n pixels of #${Integer.toHexString(c)}") }
            has(PageRect(0.05f, 0.45f, 0.35f, 0.6f), NoteColours.pens[3], 80, "ink")
            has(PageRect(0.05f, 0.58f, 0.45f, 0.72f), NoteColours.pens[4], 150, "rectangle outline")
            has(PageRect(0.45f, 0.58f, 0.95f, 0.72f), NoteColours.pens[5], 150, "ellipse outline")
            has(PageRect(0.05f, 0.78f, 0.65f, 0.88f), NoteColours.pens[0], 150, "arrow")
            has(PageRect(0.05f, 0.88f, 0.65f, 0.92f), NoteColours.pens[0], 100, "line")
            has(PageRect(0.1f, 0.1f, 0.5f, 0.15f), NoteColours.markers[0], 500, "highlight")
            has(PageRect(0.1f, 0.2f, 0.5f, 0.27f), NoteColours.pens[2], 50, "underline")
            has(PageRect(0.1f, 0.3f, 0.5f, 0.35f), NoteColours.pens[4], 50, "strikethrough")
            assertNotNull(img)
        }
    }

    @Test fun commentIconIsDrawn() {
        Pdf.open("blank.pdf", blankPdf()).use { doc ->
            val before = doc.view.render(0, 600)
            doc.addNotes(listOf(Note.Comment(0, NoteColours.pens[2], PagePoint(0.3f, 0.3f), "hi")))
            val after = doc.view.render(0, 600)
            var changed = 0
            for (i in before.bgra.indices step 4) if (before.bgra[i] != after.bgra[i] || before.bgra[i + 1] != after.bgra[i + 1]) changed++
            assertTrue(changed > 200, "the comment icon should change many pixels, changed $changed")
        }
    }
}
