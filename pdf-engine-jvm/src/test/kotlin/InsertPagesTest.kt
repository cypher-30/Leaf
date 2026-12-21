import leaf.pdf.InsertPlace
import leaf.pdf.insertPlaces
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F047: pages from another PDF at a named place or after every N pages, as one undoable step. */
class InsertPagesTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private val form = File("../testdata/leaf-test-2-form.pdf") // 2 pages

    @Test fun placesAreWorkedOutInPlainWords() {
        assertEquals(listOf(0), insertPlaces(11, InsertPlace.At(0)).getOrThrow())
        assertEquals(listOf(11), insertPlaces(11, InsertPlace.At(11)).getOrThrow())
        assertTrue(insertPlaces(11, InsertPlace.At(12)).exceptionOrNull()!!.message!!.contains("no page 12"))
        assertEquals(listOf(3, 6, 9), insertPlaces(11, InsertPlace.Every(3)).getOrThrow())
        assertEquals(listOf(5, 10), insertPlaces(10, InsertPlace.Every(5)).getOrThrow(), "after the last page too when it divides evenly")
        assertTrue(insertPlaces(11, InsertPlace.Every(0)).isFailure)
        assertTrue(insertPlaces(4, InsertPlace.Every(9)).exceptionOrNull()!!.message!!.contains("would add nothing"))
        assertTrue(insertPlaces(2000, InsertPlace.Every(1)).exceptionOrNull()!!.message!!.contains("at most 500"))
    }

    @Test fun everyFewPagesAddsACopyAfterEachGroupInOneStep() {
        Pdf.open(report).use { d ->
            val orig = (0 until 11).map { d.view.text(it).trim().take(40) }
            val formFirst = Pdf.open(form).use { it.view.text(0).trim().take(40) }
            d.insertPagesAt(form, listOf(0), insertPlaces(11, InsertPlace.Every(4)).getOrThrow())
            assertEquals(13, d.view.pageCount); assertEquals(1, d.revision)
            val now = (0 until 13).map { d.view.text(it).trim().take(40) }
            assertEquals(orig.subList(0, 4), now.subList(0, 4)); assertEquals(formFirst, now[4])
            assertEquals(orig.subList(4, 8), now.subList(5, 9)); assertEquals(formFirst, now[9])
            assertEquals(orig.subList(8, 11), now.subList(10, 13))
            d.undo(); assertEquals(11, d.view.pageCount)
        }
    }

    @Test fun aRangeAtANamedPlace() {
        Pdf.open(report).use { d ->
            val orig = (0 until 11).map { d.view.text(it).trim().take(40) }
            val f = Pdf.open(form).use { v -> (0 until 2).map { v.view.text(it).trim().take(40) } }
            d.insertPagesAt(form, listOf(1, 0), listOf(0))
            assertEquals(13, d.view.pageCount)
            assertEquals(listOf(f[0], f[1]), (0 until 2).map { d.view.text(it).trim().take(40) }, "document order, before page 1")
            assertEquals(orig[0], d.view.text(2).trim().take(40))
        }
    }

    /** F038: chosen pages come out and the other file's pages go where the first of them was, in one undoable step. */
    @Test fun replacePagesPutsTheNewOnesWhereTheFirstOldOneWas() {
        Pdf.open(report).use { d ->
            val orig = (0 until 11).map { d.view.text(it).trim().take(40) }
            val f = Pdf.open(form).use { v -> (0 until 2).map { v.view.text(it).trim().take(40) } }
            d.replacePages(listOf(4, 2, 3), form, listOf(0, 1)) // pages 3-5 out, the form's two pages in
            assertEquals(10, d.view.pageCount); assertEquals(1, d.revision)
            val now = (0 until 10).map { d.view.text(it).trim().take(40) }
            assertEquals(orig.subList(0, 2), now.subList(0, 2))
            assertEquals(f, now.subList(2, 4))
            assertEquals(orig.subList(5, 11), now.subList(4, 10))
            d.undo(); assertEquals(orig, (0 until 11).map { d.view.text(it).trim().take(40) })
        }
    }

    @Test fun replacingPagesThatAreApartAndTheLastPage() {
        Pdf.open(report).use { d ->
            val orig = (0 until 11).map { d.view.text(it).trim().take(40) }
            val f = Pdf.open(form).use { v -> (0 until 2).map { v.view.text(it).trim().take(40) } }
            d.replacePages(listOf(10), form, listOf(1))
            assertEquals(11, d.view.pageCount); assertEquals(f[1], d.view.text(10).trim().take(40)); assertEquals(orig[9], d.view.text(9).trim().take(40))
            d.undo()
            d.replacePages(listOf(1, 6), form, listOf(0)) // apart: both come out, the new page goes where page 2 was
            assertEquals(10, d.view.pageCount)
            val expected = listOf(orig[0], f[0]) + orig.subList(2, 6) + orig.subList(7, 11)
            assertEquals(expected, (0 until 10).map { d.view.text(it).trim().take(40) })
            assertTrue(runCatching { d.replacePages(listOf(0), form, listOf(5)) }.exceptionOrNull()!!.message!!.contains("has 2 pages"))
            assertTrue(runCatching { d.replacePages(emptyList(), form, listOf(0)) }.isFailure)
        }
    }

    @Test fun replacingEveryPage() {
        Pdf.open(report).use { d ->
            d.replacePages((0 until 11).toList(), form, listOf(0, 1))
            assertEquals(2, d.view.pageCount)
            d.undo(); assertEquals(11, d.view.pageCount)
        }
    }
}
