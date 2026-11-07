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

class BatesTest {
    private fun blank(pages: Int, rotation: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d -> repeat(pages) { d.addPage(PDPage(PDRectangle(400f, 500f)).also { it.rotation = rotation }) }; d.save(out) }
        return out.toByteArray()
    }

    @Test fun everyChosenPageGetsTheNextNumberPaddedWithZeros() {
        Pdf.open("b.pdf", blank(4)).use { doc ->
            doc.addBatesNumbers(BatesSpec(prefix = "ACME-", digits = 6, startAt = 120, suffix = "/X"), listOf(1, 2, 3))
            assertTrue(!doc.view.text(0).contains("ACME"), "page 1 was not chosen")
            assertTrue(doc.view.text(1).contains("ACME-000120/X"), doc.view.text(1))
            assertTrue(doc.view.text(2).contains("ACME-000121/X"), doc.view.text(2))
            assertTrue(doc.view.text(3).contains("ACME-000122/X"), doc.view.text(3))
        }
    }

    @Test fun theLabelFollowsTheSettings() {
        assertEquals("007", BatesSpec(digits = 3, startAt = 7).label(0))
        assertEquals("P-0010", BatesSpec(prefix = "P-", digits = 4, startAt = 9).label(1))
        assertEquals("12345678", BatesSpec(digits = 3, startAt = 12345678).label(0), "more digits than asked are never cut")
    }

    @Test fun itSitsWhereAskedAndUprightOnATurnedPage() {
        for (rot in listOf(0, 90, 180, 270)) Pdf.open("b.pdf", blank(1, rot)).use { doc ->
            doc.addBatesNumbers(BatesSpec(place = MarkPlace.TopLeft, digits = 4), listOf(0))
            val r = doc.view.search(0, "0001").matches.single().rects.first()
            assertTrue(r.left < 0.2f && r.top < 0.15f, "turn $rot: top left, got ${r.left},${r.top}")
        }
    }

    @Test fun itCanBeTakenOffAgainWithoutTouchingOtherMarks() {
        Pdf.open("b.pdf", blank(2)).use { doc ->
            doc.addPageNumbers(NumberSpec(), listOf(0, 1)); doc.addBatesNumbers(BatesSpec(prefix = "B-"), listOf(0, 1))
            assertEquals(2, doc.pageMarks().count(PageMarkKind.Bates)); assertEquals(2, doc.pageMarks().count(PageMarkKind.Numbers))
            assertEquals(2, doc.removePageMarks(setOf(PageMarkKind.Bates)))
            assertTrue(!doc.view.text(0).contains("B-0"), doc.view.text(0)); assertTrue(doc.view.text(0).contains("Page 1 of 2"), doc.view.text(0))
        }
    }

    @Test fun badSettingsAreRefusedInPlainWordsAndChangeNothing() {
        Pdf.open("b.pdf", blank(2)).use { doc ->
            assertFailsWith<IllegalArgumentException> { doc.addBatesNumbers(BatesSpec(digits = 0), listOf(0)) }
            assertFailsWith<IllegalArgumentException> { doc.addBatesNumbers(BatesSpec(digits = 10), listOf(0)) }
            val e = assertFailsWith<IllegalArgumentException> { doc.addBatesNumbers(BatesSpec(prefix = "A".repeat(30), suffix = "B".repeat(30), digits = 9, sizePt = 48f), listOf(0)) }
            assertTrue(e.message!!.contains("does not fit"), e.message)
            assertEquals(0, doc.pageMarks().total); assertTrue(!doc.canUndo)
        }
    }

    @Test fun oneStepUndoesAllPages() {
        Pdf.open("b.pdf", blank(3)).use { doc -> doc.addBatesNumbers(BatesSpec(), listOf(0, 1, 2)); assertTrue(doc.canUndo); doc.undo(); assertEquals(0, doc.pageMarks().total) }
    }
}
