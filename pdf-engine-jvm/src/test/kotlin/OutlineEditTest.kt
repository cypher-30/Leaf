import leaf.pdf.OutlineEdit
import leaf.pdf.OutlineItem
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutlineEditTest {
    private fun item(t: String, p: Int?, vararg kids: OutlineItem) = OutlineItem(t, p, kids.toList())
    private fun titles(l: List<OutlineItem>): List<String> = l.map { if (it.children.isEmpty()) it.title else it.title + titles(it.children) }
    private val sample = listOf(item("A", 0, item("A1", 1), item("A2", 2)), item("B", 3), item("C", 4))

    @Test fun renameAndRetargetKeepTheRest() {
        val r = assertNotNull(OutlineEdit.rename(sample, listOf(0, 1), "Second"))
        assertEquals(listOf("A1", "Second"), OutlineEdit.find(r.items, listOf(0))!!.children.map { it.title })
        assertEquals(listOf(0, 1), r.path)
        assertEquals(2, OutlineEdit.find(r.items, listOf(0, 1))!!.pageIndex)
        assertEquals(9, OutlineEdit.find(OutlineEdit.retarget(sample, listOf(1), 9)!!.items, listOf(1))!!.pageIndex)
        assertEquals("A2", OutlineEdit.find(sample, listOf(0, 1))!!.title, "the input is never changed")
    }

    @Test fun deleteTakesTheWholeBranchAndPicksANeighbour() {
        val r = assertNotNull(OutlineEdit.delete(sample, listOf(0)))
        assertEquals(listOf("B", "C"), titles(r.items)); assertEquals(listOf(0), r.path)
        val last = assertNotNull(OutlineEdit.delete(sample, listOf(2)))
        assertEquals(listOf(1), last.path, "after deleting the last item the one before it is chosen")
        val only = assertNotNull(OutlineEdit.delete(listOf(item("X", 0)), listOf(0)))
        assertTrue(only.items.isEmpty()); assertNull(only.path)
        val kid = assertNotNull(OutlineEdit.delete(listOf(item("P", 0, item("K", 1))), listOf(0, 0)))
        assertEquals(listOf(0), kid.path, "an only child is gone, so its parent is chosen")
        assertNull(OutlineEdit.delete(sample, listOf(7)))
    }

    @Test fun moveSwapsNeighboursAndStopsAtTheEnds() {
        val r = assertNotNull(OutlineEdit.move(sample, listOf(1), -1))
        assertEquals(listOf("B", "A", "C"), r.items.map { it.title }); assertEquals(listOf(0), r.path)
        assertNull(OutlineEdit.move(sample, listOf(0), -1)); assertNull(OutlineEdit.move(sample, listOf(2), 1))
        val inner = assertNotNull(OutlineEdit.move(sample, listOf(0, 0), 1)); assertEquals(listOf(0, 1), inner.path)
        assertEquals("A1", OutlineEdit.find(inner.items, listOf(0, 1))!!.title)
    }

    @Test fun indentNestsUnderTheItemAboveAndOutdentUndoesIt() {
        val ind = assertNotNull(OutlineEdit.indent(sample, listOf(1)))
        assertEquals(listOf(0, 2), ind.path); assertEquals("B", OutlineEdit.find(ind.items, ind.path!!)!!.title)
        assertEquals(2, ind.items.size)
        val out = assertNotNull(OutlineEdit.outdent(ind.items, ind.path!!))
        assertEquals(listOf(1), out.path); assertEquals(listOf("A", "B", "C"), out.items.map { it.title })
        assertNull(OutlineEdit.indent(sample, listOf(0)), "the first item has nothing above to nest under")
        assertNull(OutlineEdit.outdent(sample, listOf(1)), "a top item cannot go further out")
    }

    @Test fun addGoesAfterTheChosenItemOrLast() {
        val r = OutlineEdit.add(sample, listOf(0, 0), "New", 5)
        assertEquals(listOf(0, 1), r.path); assertEquals(listOf("A1", "New", "A2"), OutlineEdit.find(r.items, listOf(0))!!.children.map { it.title })
        val last = OutlineEdit.add(sample, null, "End", 6); assertEquals(listOf(3), last.path)
        assertEquals(5, OutlineEdit.count(sample)); assertEquals(6, OutlineEdit.count(r.items))
    }

    @Test fun savingTheEditedListIsOneUndoableStepAndReadsBack() {
        val report = File("../testdata/leaf-test-1-report.pdf")
        val copy = File.createTempFile("outline-edit-", ".pdf").also { it.deleteOnExit() }; report.copyTo(copy, overwrite = true)
        Pdf.open(copy).use { d ->
            val before = d.view.outline()
            assertTrue(before.isNotEmpty())
            val edited = OutlineEdit.add(OutlineEdit.rename(before, listOf(0), "Renamed first")!!.items, null, "My own", 3).items
            d.setOutline(edited)
            val after = d.view.outline()
            assertEquals("Renamed first", after[0].title); assertEquals("My own", after.last().title); assertEquals(3, after.last().pageIndex)
            assertEquals(OutlineEdit.count(edited), OutlineEdit.count(after), "every item is read back, sub-items included")
            assertTrue(d.dirty)
            d.undo()
            assertEquals(before.map { it.title }, d.view.outline().map { it.title }, "Undo brings the old list back")
            d.setOutline(emptyList()); assertTrue(d.view.outline().isEmpty(), "an empty list removes the contents")
        }
    }

    @Test fun aPageOutsideTheFileIsRefusedInPlainWords() {
        val report = File("../testdata/leaf-test-1-report.pdf")
        val copy = File.createTempFile("outline-bad-", ".pdf").also { it.deleteOnExit() }; report.copyTo(copy, overwrite = true)
        Pdf.open(copy).use { d ->
            val e = assertFailsWith<IllegalArgumentException> { d.setOutline(listOf(item("Far away", 99))) }
            assertTrue(e.message!!.contains("only 11 pages"), e.message)
        }
    }
}
