import leaf.pdf.SplitMode
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.planSplitByText
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SplitByTextTest {
    private val pages = listOf("Cover page", "Invoice 101\nTotal 5", "second page of 101", "invoice 102", "Notes", "INVOICE 103 final")

    @Test fun aNewFileStartsOnEachPageWithTheWordsAndEarlierPagesKeepTheirOwnFile() {
        val p = planSplitByText(pages, "Invoice")
        assertNull(p.problem); assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), p.pieces)
    }

    @Test fun capitalLettersDoNotMatterAndAPatternWorks() {
        assertEquals(listOf(listOf(0), listOf(1, 2, 3, 4, 5)), planSplitByText(pages, "TOTAL").pieces)
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4), listOf(5)), planSplitByText(pages, "^invoice 10[23]").pieces)
    }

    @Test fun everyPageIsInExactlyOneFile() {
        val p = planSplitByText(pages, "Invoice"); assertEquals(pages.indices.toList(), p.pieces.flatten())
    }

    @Test fun problemsAreSaidInPlainWords() {
        assertTrue(planSplitByText(pages, " ").problem!!.contains("Type the words"))
        assertTrue(planSplitByText(pages, "(").problem!!.contains("not a valid pattern"))
        assertTrue(planSplitByText(pages, "zebra").problem!!.contains("No page has"))
        assertTrue(planSplitByText(listOf("", " ", ""), "a").problem!!.contains("OCR"))
        assertTrue(planSplitByText(pages, "Cover").problem!!.contains("only one file"), "only page 1 matches")
        assertTrue(planSplitByText(List(600) { "Invoice $it" }, "Invoice").problem!!.contains("500"))
    }

    @Test fun theReportIsReadPageByPageAndSplitsWhereAChapterHeadingIs() {
        val src = File("../testdata/leaf-test-1-report.pdf")
        val texts = PdfBoxTools.pageTexts(src)
        assertEquals(PdfBoxTools.pageCount(src), texts.size); assertTrue(texts[0].contains("Honey Bee"))
        val plan = planSplitByText(texts, """^\d+\. [A-Z]""")
        assertNull(plan.problem, plan.problem); assertTrue(plan.pieces.size >= 3, "chapters found: ${plan.pieces}")
        assertEquals(texts.indices.toList(), plan.pieces.flatten())
        val dir = Files.createTempDirectory("leaf-split-text").toFile()
        val files = PdfBoxTools.split(src, plan.pieces, plan.pieces.indices.map { "part ${it + 1}" }, dir)
        assertEquals(plan.pieces.size, files.size); assertEquals(texts.size, files.sumOf { PdfBoxTools.pageCount(it) })
    }

    @Test fun aScanHasNoWordsToFind() {
        val texts = PdfBoxTools.pageTexts(File("../testdata/leaf-test-3-scan.pdf"))
        assertTrue(texts.all { it.isBlank() }, "scan pages have no text layer")
        assertTrue(planSplitByText(texts, "Hosepipes").problem!!.contains("OCR"))
    }

    @Test fun theModeExists() { assertNotNull(SplitMode.valueOf("ByText")) }
}
