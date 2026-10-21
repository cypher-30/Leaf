import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SelectionTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")

    /** Two lines of "ab cd" / "ef": character boxes laid out by hand. */
    private fun tiny(): PageChars {
        val codes = "ab cdef".map { it.code }.toIntArray()
        fun box(col: Int, row: Int) = PageRect(0.1f + col * 0.1f, 0.1f + row * 0.1f, 0.19f + col * 0.1f, 0.18f + row * 0.1f)
        val boxes = listOf(box(0, 0), box(1, 0), box(2, 0), box(3, 0), box(4, 0), box(0, 1), box(1, 1))
        return PageChars(codes, boxes, intArrayOf(0, 0, -1, 0, 0, 1, 1))
    }

    @Test fun nearestCharIsTheOneUnderThePointOrClosest() {
        val c = tiny()
        assertEquals(1, nearestChar(c, 0.25f, 0.14f, 1f))
        assertEquals(5, nearestChar(c, 0.05f, 0.26f, 1f)) // left of the second line
        assertEquals(4, nearestChar(c, 0.9f, 0.1f, 1f)) // right of the first line
        assertEquals(-1, nearestChar(PageChars(IntArray(0), emptyList(), IntArray(0)), 0.5f, 0.5f, 1f))
    }

    @Test fun selectionGivesOneBoxPerLine() {
        val c = tiny()
        val one = selectionRects(c, 0, 4)
        assertEquals(1, one.size)
        assertTrue(one[0].left == 0.1f && one[0].right > 0.49f)
        val two = selectionRects(c, 6, 3) // backwards across the line break
        assertEquals(2, two.size)
        assertEquals("cd ef", selectedText(c, 3, 6))
        assertEquals(emptyList(), selectionRects(c, -1, 3))
    }

    @Test fun realPageSelectionFollowsTheLines() {
        Pdf.open(report).use { doc ->
            val chars = doc.view.chars(0)
            assertTrue(chars.count > 100, "the report's first page has text")
            assertEquals(chars.count, chars.boxes.size); assertEquals(chars.count, chars.lines.size)
            val hit = doc.view.search(0, "the").matches.first()
            val line = hit.rects.first()
            val x = (line.left + line.right) / 2; val y = (line.top + line.bottom) / 2
            val s = nearestChar(chars, x, y, 595f / 842f)
            assertTrue(s >= 0 && chars.boxes[s].let { x >= it.left - 0.01f && x <= it.right + 0.01f && y >= it.top && y <= it.bottom }, "found a character at the point")
            val rects = selectionRects(chars, s, s + 20)
            assertTrue(rects.isNotEmpty() && rects.size <= 3, "twenty characters cover one to three lines, got ${rects.size}")
            assertTrue(selectedText(chars, s, s + 20).length >= 10)
        }
    }

    @Test fun selectionOnATurnedPageStillGroupsIntoLines() {
        Pdf.open(report).use { doc ->
            doc.rotatePage(0, 90)
            val chars = doc.view.chars(0)
            val straight = chars.lines.filter { it >= 0 }.distinct().size
            Pdf.open(report).use { plain -> assertEquals(plain.view.chars(0).lines.filter { it >= 0 }.distinct().size, straight, "the same lines, turned") }
        }
    }
}
