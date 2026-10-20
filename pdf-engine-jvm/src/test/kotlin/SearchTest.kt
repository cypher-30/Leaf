import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.findMatches
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")

    /** Lays out [lines] of text as characters 10 wide and 12 high, one line per 20 units going down, newline characters between lines. */
    private class Fake(vararg lines: String) {
        val codes: IntArray; val boxes: FloatArray; val n: Int
        init {
            val c = ArrayList<Int>(); val b = ArrayList<Float>()
            lines.forEachIndexed { ln, text ->
                text.forEachIndexed { i, ch ->
                    c += ch.code; val y = 800f - ln * 20f
                    if (ch == ' ') b += listOf(0f, 0f, 0f, 0f) else b += listOf(10f * i, y, 10f * i + 10f, y + 12f)
                }
                if (ln < lines.size - 1) { c += 13; b += listOf(0f, 0f, 0f, 0f); c += 10; b += listOf(0f, 0f, 0f, 0f) }
            }
            codes = c.toIntArray(); boxes = b.toFloatArray(); n = c.size
        }
        fun find(q: String) = findMatches(codes, boxes, n, q)
    }

    @Test fun caseDoesNotMatterAndEveryOccurrenceIsFound() {
        val f = Fake("Two metres and TWO METRES again, two Metres")
        assertEquals(3, f.find("two metres").size)
        assertEquals(0, f.find("three").size)
        assertEquals(0, f.find("   ").size, "a blank query finds nothing")
    }
    @Test fun aMatchCanRunAcrossALineBreakAndGetsOneBoxPerLine() {
        val f = Fake("fences no higher than two", "metres in height")
        val m = f.find("two metres").single()
        assertEquals(2, m.lines.size, "one box on each line")
        assertTrue(m.lines[0][1] > m.lines[1][1], "the first line is higher on the page")
        assertEquals(220f, m.lines[0][0], "starts at the 't' of two")
    }
    @Test fun matchesDoNotOverlapAndTheSnippetShowsTheWordsAround() {
        val f = Fake("aaaa")
        assertEquals(2, f.find("aa").size)
        val m = Fake("The tenant may grow fruit and vegetables for personal use only.").find("vegetables").single()
        assertEquals("vegetables", m.snippet.substring(m.matchStart, m.matchEnd))
        assertTrue(m.snippet.contains("fruit and") && m.snippet.endsWith("use only."))
    }
    @Test fun theSnippetKeepsTheOriginalCapitals() {
        val m = Fake("Order from Greenway Association today").find("greenway")
        assertEquals("Greenway", m.single().snippet.substring(m.single().matchStart, m.single().matchEnd))
    }
    @Test fun aLongPageGivesEllipsesInTheSnippet() {
        val m = Fake("x".repeat(100) + " needle " + "y".repeat(100)).find("needle").single()
        assertTrue(m.snippet.startsWith("…") && m.snippet.endsWith("…"))
        assertEquals("needle", m.snippet.substring(m.matchStart, m.matchEnd))
    }
    @Test fun theNumberOfMatchesIsCapped() {
        assertEquals(5, findMatches(IntArray(100) { 'a'.code }, FloatArray(400) { 1f }, 100, "a", max = 5).size)
    }

    @Test fun realPageFindsTextAndPlacesTheBoxWhereTheTextIs() {
        Pdf.open(report).use { d ->
            val v = d.view
            val r = v.search(2, "the honey bee: a FIELD guide")
            assertTrue(r.hasText); val m = r.matches.first()
            val rect = m.rects.single()
            // The first character 'T' is at x 62.42 pt on a 595.28 x 841.89 pt page; its top edge is near y 808 pt.
            assertTrue(kotlin.math.abs(rect.left - 62.42f / 595.2756f) < 0.003f, "left was ${rect.left}")
            assertTrue(rect.top in 0.03f..0.05f, "top was ${rect.top}")
            assertTrue(rect.right > rect.left && rect.bottom > rect.top)
            val all = (0 until v.pageCount).sumOf { v.search(it, "bee").matches.size }
            val counted = (0 until v.pageCount).sumOf { Regex("bee", RegexOption.IGNORE_CASE).findAll(v.text(it).replace(Regex("[ \t\r\n]+"), " ")).count() }
            assertEquals(counted, all, "same number of hits as counting in the plain text")
        }
    }
    @Test fun aTurnedPageMovesTheBox() {
        Pdf.open(report).use { d ->
            val before = d.view.search(2, "the honey bee: a field guide").matches.single().rects.single()
            d.rotatePage(2, 90)
            val after = d.view.search(2, "the honey bee: a field guide").matches.single().rects.single()
            assertTrue((before.right - before.left) > (before.bottom - before.top), "horizontal line before")
            assertTrue((after.right - after.left) < (after.bottom - after.top), "vertical line after turning the page")
            assertTrue(after.left in 0f..1f && after.right in 0f..1f)
        }
    }
    @Test fun aScanHasNoTextAndSaysSo() {
        Pdf.open(scan).use { d -> assertFalse(d.view.search(0, "the").hasText) }
    }
}
