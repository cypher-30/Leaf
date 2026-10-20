import leaf.pdf.SplitMode
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.pagesLabel
import leaf.pdf.planSplit
import leaf.pdf.splitNames
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SplitTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private fun plan(m: SplitMode, s: String, n: Int = 11) = planSplit(m, s, n)
    private fun tmp() = Files.createTempDirectory("leaf-split").toFile().also { it.deleteOnExit() }

    @Test fun everyFewPagesMakesEvenPiecesAndAShorterLastOne() {
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4, 5, 6, 7), listOf(8, 9, 10)), plan(SplitMode.EveryFewPages, "4").pieces)
        assertEquals(11, plan(SplitMode.EveryFewPages, "1").pieces.size)
    }

    @Test fun otherModes() {
        assertEquals(11, plan(SplitMode.EverySinglePage, "").pieces.size)
        assertEquals(listOf(listOf(0, 2, 4, 6, 8, 10), listOf(1, 3, 5, 7, 9)), plan(SplitMode.OddAndEven, "").pieces)
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4, 5, 6), listOf(7, 8, 9, 10)), plan(SplitMode.AfterPages, "7, 3").pieces)
        assertEquals(listOf(listOf(0, 1, 2), listOf(4), listOf(6, 7)), plan(SplitMode.PageRanges, "1-3, 5, 7-8").pieces)
    }

    @Test fun problemsAreSaidInPlainWords() {
        val p = { m: SplitMode, s: String, n: Int -> planSplit(m, s, n).problem!! }
        assertTrue(p(SplitMode.EveryFewPages, "", 11).contains("how many pages")); assertTrue(p(SplitMode.EveryFewPages, "0", 11).contains("at least 1"))
        assertTrue(p(SplitMode.EveryFewPages, "11", 11).contains("just one file")); assertTrue(p(SplitMode.AfterPages, "11", 11).contains("1 to 10"))
        assertTrue(p(SplitMode.AfterPages, "x", 11).contains("not a page number")); assertTrue(p(SplitMode.PageRanges, "1-3,,5", 11).isNotEmpty())
        assertTrue(p(SplitMode.PageRanges, "4-2", 11).contains("backwards")); assertTrue(p(SplitMode.PageRanges, "", 11).contains("Each comma"))
        assertTrue(p(SplitMode.OddAndEven, "", 1).contains("one page")); assertTrue(p(SplitMode.EverySinglePage, "", 1).contains("only one file"))
        assertTrue(p(SplitMode.EverySinglePage, "", 600).contains("500"))
    }

    @Test fun namesFollowTheTickedPiecesAndNeverCollide() {
        val pcs = plan(SplitMode.EveryFewPages, "4").pieces
        assertEquals(listOf("Report-1", "Report-2", "Report-3"), splitNames("Report", pcs, true, true, false))
        assertEquals(listOf("Report-1-p1-4", "Report-2-p5-8", "Report-3-p9-11"), splitNames("Report", pcs, true, true, true))
        assertEquals(listOf("1", "2", "3"), splitNames("Report", pcs, false, false, false), "nothing ticked falls back to numbers")
        assertEquals((1..11).map { it.toString().padStart(2, '0') }, splitNames("x", plan(SplitMode.EverySinglePage, "").pieces, false, true, false))
        assertEquals(listOf("A", "A-2"), splitNames("A", listOf(listOf(0), listOf(1)), true, false, false), "same name twice is made unique")
        assertEquals(listOf("a_b-1", "a_b-2", "a_b-3"), splitNames("a:b", pcs, true, true, false), "characters Windows does not allow are replaced")
        assertEquals("pages 1-3, 5", pagesLabel(listOf(0, 1, 2, 4))); assertEquals("pages 1, 2", pagesLabel(listOf(0, 1))); assertEquals("page 4", pagesLabel(listOf(3)))
    }

    @Test fun splitWritesTheRightPagesAndLeavesTheSourceAlone() {
        val dir = tmp(); val size = report.length()
        val pcs = plan(SplitMode.EveryFewPages, "4").pieces
        val files = PdfBoxTools.split(report, pcs, splitNames("Report", pcs, true, true, false), File(dir, "out"))
        assertEquals(listOf("Report-1.pdf", "Report-2.pdf", "Report-3.pdf"), files.map { it.name })
        assertEquals(listOf(4, 4, 3), files.map { PdfBoxTools.pageCount(it) })
        val whole = Pdf.open(report).use { d -> (0 until 11).map { d.view.text(it).trim() } }
        files.forEachIndexed { i, f -> Pdf.open(f).use { d -> for (k in 0 until d.view.pageCount) assertEquals(whole[pcs[i][k]], d.view.text(k).trim(), "file ${i + 1} page ${k + 1}") } }
        assertEquals(size, report.length()); assertTrue(files.all { !File(it.path + ".leaf-tmp").exists() })
    }

    @Test fun neverReplacesAnExistingFile() {
        val dir = tmp(); val pcs = plan(SplitMode.AfterPages, "5").pieces
        File(dir, "R-1.pdf").writeText("keep me")
        val files = PdfBoxTools.split(report, pcs, listOf("R-1", "R-2"), dir)
        assertEquals("keep me", File(dir, "R-1.pdf").readText()); assertEquals("R-1-2.pdf", files[0].name)
    }

    @Test fun aFailureLeavesNothingBehind() {
        val dir = File(tmp(), "out")
        assertFailsWith<Exception> { PdfBoxTools.split(report, listOf(listOf(0), listOf(50)), listOf("a", "b"), dir) }
        assertFalse(dir.exists(), "the folder made for this split is removed when nothing was kept")
    }

    @Test fun aHundredPiecesOfABigScanAreFast() {
        val big = File("../spikes/testdata/scan120-small.pdf"); if (!big.exists()) return
        val pcs = plan(SplitMode.EverySinglePage, "", 120).pieces; val start = System.nanoTime()
        val files = PdfBoxTools.split(big, pcs, splitNames("scan", pcs, true, true, false), File(tmp(), "o"))
        println("SPLIT scan120-small.pdf (45 MB) into ${files.size} one-page files: ${(System.nanoTime() - start) / 1_000_000} ms")
        assertEquals(120, files.size)
    }
}
