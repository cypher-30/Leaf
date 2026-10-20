import leaf.pdf.Arrange
import leaf.pdf.PageSpec
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OrganiseTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun texts(d: leaf.pdf.PdfDocument) = (0 until d.view.pageCount).map { d.view.text(it).trim() }

    // ---- planning (pure) ----
    @Test fun rotateKeepsOrderAndSelection() {
        val p = Arrange.rotate(5, setOf(1, 3), 90)
        assertEquals(listOf(0, 1, 2, 3, 4), p.specs.map { it.source }); assertEquals(listOf(0, 90, 0, 90, 0), p.specs.map { it.turn }); assertEquals(setOf(1, 3), p.selectAfter)
    }

    @Test fun deleteRefusesToEmptyTheDocument() {
        assertEquals(listOf(0, 2, 4), Arrange.delete(5, setOf(1, 3))!!.specs.map { it.source })
        assertNull(Arrange.delete(3, setOf(0, 1, 2)))
    }

    @Test fun duplicatePutsACopyRightAfterAndSelectsTheCopies() {
        val p = Arrange.duplicate(4, setOf(0, 2))
        assertEquals(listOf(0, 0, 1, 2, 2, 3), p.specs.map { it.source }); assertEquals(setOf(1, 4), p.selectAfter)
    }

    @Test fun moveKeepsRelativeOrderAndSaysWhereTheyLand() {
        val p = Arrange.move(6, setOf(1, 4), 0); assertEquals(listOf(1, 4, 0, 2, 3, 5), p.specs.map { it.source }); assertEquals(setOf(0, 1), p.selectAfter)
        val q = Arrange.move(6, setOf(0, 1), 6); assertEquals(listOf(2, 3, 4, 5, 0, 1), q.specs.map { it.source }); assertEquals(setOf(4, 5), q.selectAfter)
        val r = Arrange.move(6, setOf(1), 4); assertEquals(listOf(0, 2, 3, 1, 4, 5), r.specs.map { it.source }); assertEquals(setOf(3), r.selectAfter)
        val same = Arrange.move(4, setOf(1), 2); assertEquals(listOf(0, 1, 2, 3), same.specs.map { it.source }, "dropping where it already is changes nothing")
    }

    @Test fun nudgeMovesTheBlockOneStepAndStopsAtTheEdge() {
        assertEquals(listOf(1, 0, 2, 3), Arrange.nudge(4, setOf(0), 1).specs.map { it.source })
        val up = Arrange.nudge(5, setOf(2, 3), -1); assertEquals(listOf(0, 2, 3, 1, 4), up.specs.map { it.source }); assertEquals(setOf(1, 2), up.selectAfter)
        val down = Arrange.nudge(5, setOf(3, 4), 1); assertEquals(listOf(0, 1, 2, 3, 4), down.specs.map { it.source }, "already last: stays"); assertEquals(setOf(3, 4), down.selectAfter)
        val mid = Arrange.nudge(5, setOf(1, 2), 1); assertEquals(listOf(0, 3, 1, 2, 4), mid.specs.map { it.source }); assertEquals(setOf(2, 3), mid.selectAfter)
    }

    @Test fun reverseAndBlank() {
        assertEquals(listOf(3, 2, 1, 0), Arrange.reverse(4).specs.map { it.source })
        val b = Arrange.blankAfter(3, 0); assertEquals(listOf(0, null, 1, 2), b.specs.map { it.source }); assertEquals(setOf(1), b.selectAfter); assertEquals(0, b.specs[1].like)
        assertEquals(listOf(null, 0, 1, 2), Arrange.blankAfter(3, -1).specs.map { it.source })
    }

    // ---- engine ----
    @Test fun arrangeReordersDeletesDuplicatesAndTurnsInOneUndoableStep() {
        Pdf.open(report).use { d ->
            val orig = texts(d)
            d.arrange(Arrange.move(11, setOf(0), 3).specs)
            assertEquals(orig[1], texts(d)[0]); assertEquals(orig[0], texts(d)[2]); assertEquals(11, d.view.pageCount); assertTrue(d.dirty)
            d.undo(); assertEquals(orig, texts(d)); assertFalse(d.dirty)
            d.arrange(Arrange.duplicate(11, setOf(2)).specs)
            assertEquals(12, d.view.pageCount); assertEquals(texts(d)[2], texts(d)[3], "the copy shows the same text")
            d.undo()
            d.arrange(Arrange.delete(11, setOf(0, 1, 2)).let { it!!.specs }); assertEquals(8, d.view.pageCount); assertEquals(orig[3], texts(d)[0])
            d.undo(); d.arrange(Arrange.rotate(11, setOf(4), 90).specs)
            assertEquals(orig - orig[4], texts(d) - texts(d)[4], "the other pages are untouched (a turned page may read its text in another order)"); assertTrue(d.view.pageSize(4).widthPt > 0)
            d.undo(); d.arrange(Arrange.reverse(11).specs); assertEquals(orig.reversed(), texts(d))
        }
    }

    @Test fun aTurnAddsToThePagesOwnTurn() {
        Pdf.open(report).use { d ->
            val w0 = d.view.pageSize(5).widthPt; val h0 = d.view.pageSize(5).heightPt
            d.arrange(Arrange.rotate(11, setOf(5), 90).specs)
            assertEquals(h0, d.view.pageSize(5).widthPt, 0.5f); assertEquals(w0, d.view.pageSize(5).heightPt, 0.5f)
            d.arrange(Arrange.rotate(11, setOf(5), 270).specs)
            assertEquals(w0, d.view.pageSize(5).widthPt, 0.5f)
        }
    }

    @Test fun blankPageHasTheSizeOfItsNeighbourAndNoText() {
        Pdf.open(report).use { d ->
            val s = d.view.pageSize(2)
            d.arrange(Arrange.blankAfter(11, 2).specs)
            assertEquals(12, d.view.pageCount); assertEquals("", d.view.text(3)); assertEquals(s.widthPt, d.view.pageSize(3).widthPt, 0.5f); assertEquals(s.heightPt, d.view.pageSize(3).heightPt, 0.5f)
            val px = d.view.render(3, 100); assertTrue(px.bgra.all { it == 0xFF.toByte() }, "a blank page renders white")
        }
    }

    @Test fun savingAnArrangedFileKeepsItReadableWithEveryPage() {
        val out = File.createTempFile("arranged", ".pdf").also { it.deleteOnExit() }
        Pdf.open(report).use { d ->
            d.arrange(Arrange.duplicate(11, setOf(0, 10)).specs); d.arrange(Arrange.reverse(13).specs); d.saveCopy(out)
        }
        Pdf.open(out).use { d -> assertEquals(13, d.view.pageCount); assertContains(d.view.text(12), "Honey") }
    }

    @Test fun extractWritesJustThosePagesIncludingUnsavedEdits() {
        val out = File.createTempFile("extract", ".pdf").also { it.deleteOnExit() }
        Pdf.open(report).use { d ->
            val orig = texts(d)
            d.arrange(Arrange.reverse(11).specs)
            d.extractPages(listOf(0, 1), out)
            Pdf.open(out).use { e -> assertEquals(listOf(orig[10], orig[9]), texts(e)) }
            assertFailsWith<IllegalArgumentException> { d.extractPages(listOf(99), out) }
            assertFailsWith<IllegalArgumentException> { d.extractPages(emptyList(), out) }
        }
    }

    @Test fun insertFromAnotherFileGoesWhereAsked() {
        Pdf.open(report).use { d ->
            val orig = texts(d); val formText = Pdf.open(form).use { texts(it) }
            d.insertPagesFrom(form, listOf(0), 2)
            assertEquals(12, d.view.pageCount); assertEquals(orig[0], texts(d)[0]); assertEquals(orig[1], texts(d)[1]); assertEquals(formText[0], texts(d)[2]); assertEquals(orig[2], texts(d)[3])
            d.undo(); assertEquals(11, d.view.pageCount)
            d.insertPagesFrom(form, listOf(0, 1), 11); assertEquals(13, d.view.pageCount); assertEquals(formText[1], texts(d)[12])
            d.undo(); d.insertPagesFrom(form, listOf(1), 0); assertEquals(formText[1], texts(d)[0])
            assertFailsWith<IllegalArgumentException> { d.insertPagesFrom(form, listOf(9), 0) }
            assertFailsWith<IllegalArgumentException> { d.insertPagesFrom(form, listOf(0), 50) }
        }
    }

    @Test fun aHundredPageScanArrangesQuickly() {
        val big = File("../spikes/testdata/scan120-small.pdf"); if (!big.exists()) return
        Pdf.open(big).use { d ->
            val t = System.nanoTime(); d.arrange(Arrange.reverse(d.view.pageCount).specs); val ms = (System.nanoTime() - t) / 1_000_000
            println("ORGANISE reverse 120 scanned pages (45 MB): $ms ms")
            assertEquals(120, d.view.pageCount)
        }
    }
}
