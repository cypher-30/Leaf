import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.RangeResult
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.parsePageRange
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MergeTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun out(name: String) = File.createTempFile(name, ".pdf").also { it.deleteOnExit() }
    private fun pages(s: String, n: Int) = (parsePageRange(s, n) as RangeResult.Pages).pages
    private fun problem(s: String, n: Int) = (parsePageRange(s, n) as RangeResult.Problem).message

    @Test fun rangesAreReadTheWayPeopleWriteThem() {
        assertEquals((0 until 5).toList(), pages("", 5)); assertEquals((0 until 5).toList(), pages(" All ", 5))
        assertEquals(listOf(2), pages("3", 5)); assertEquals(listOf(1, 2, 3), pages("2-4", 5))
        assertEquals(listOf(0, 3, 4), pages("1, 4-5", 5)); assertEquals(listOf(0, 1, 2), pages("3,1-2,2", 5), "document order, no repeats")
    }

    @Test fun badRangesGetPlainSentences() {
        assertTrue(problem("0", 5).contains("start at 1")); assertTrue(problem("6", 5).contains("only 5 pages"))
        assertTrue(problem("4-2", 5).contains("backwards")); assertTrue(problem("a", 5).contains("not a page")); assertTrue(problem("1,,2", 5).contains("extra comma"))
        assertTrue(problem("1-2-3", 5).contains("not a page")); assertTrue(problem("2", 1).contains("only 1 page,"))
    }

    @Test fun aContentsPageListsTheFilesAndItsLinksGoThere() {
        val target = out("contents"); val n = PdfBoxTools.merge(listOf(MergeInput(report, (0 until 11).toList()), MergeInput(form, listOf(0, 1)), MergeInput(scan, listOf(0))), MergeOptions(contentsPage = true, footer = true), target)
        assertEquals(15, n)
        Pdf.open(target).use { d -> assertEquals(15, d.view.pageCount)
            val t = d.view.text(0).replace(Regex("\\s+"), " "); assertTrue("Contents" in t && "leaf-test-2-form 13" in t && "leaf-test-3-scan 15" in t, t)
            assertEquals(listOf(1, 12, 14), d.view.links(0).map { it.destPage }.sortedBy { it }); assertEquals(listOf(1, 12, 14), d.view.outline().map { it.pageIndex })
            assertTrue("leaf-test-2-form" in d.view.text(13) && "14 / 15" in d.view.text(13)); assertFalse("/ 15" in d.view.text(0)) }
    }

    @Test fun manyFilesGetMoreThanOneContentsPage() {
        val target = out("many"); val n = PdfBoxTools.merge(List(40) { MergeInput(form, listOf(0)) }, MergeOptions(contentsPage = true, bookmarkPerFile = false), target)
        Pdf.open(target).use { d -> assertEquals(n, d.view.pageCount); val front = n - 40; assertTrue(front in 2..3, "$front"); assertEquals((front until n).toList(), (0 until front).flatMap { p -> d.view.links(p).mapNotNull { it.destPage } }.sorted()) }
    }

    @Test fun pagesCanGetOneSizeAndFormsBecomePartOfThePage() {
        val small = out("small").also { it.delete(); PdfBoxTools.blankPdf(leaf.pdf.BlankPaper.Letter, 1, it) }; val target = out("same")
        PdfBoxTools.merge(listOf(MergeInput(form, listOf(0)), MergeInput(small, listOf(0))), MergeOptions(samePageSize = true, flattenForms = true), target)
        Pdf.open(target).use { d -> val a = d.view.pageSize(0); val b = d.view.pageSize(1); assertTrue(kotlin.math.abs(a.widthPt - b.widthPt) < 1 && kotlin.math.abs(a.heightPt - b.heightPt) < 1); assertEquals(0, d.view.formFields().size); assertTrue("Greenway" in d.view.text(0)) }
        val plain = out("plain"); PdfBoxTools.merge(listOf(MergeInput(form, listOf(0)), MergeInput(small, listOf(0))), MergeOptions(), plain); Pdf.open(plain).use { d -> assertTrue(d.view.formFields().isNotEmpty()); assertTrue(d.view.pageSize(1).widthPt > 610f) }
    }

    @Test fun namesCanFollowAPattern() {
        val p = listOf(listOf(0, 1, 2), listOf(3), listOf(4)); val f = leaf.pdf.splitNamesFrom("{name} {number} {title} {pages} {date}", "Report", p, listOf("One/Two", null, "x"), "2026-12-24")
        assertEquals(listOf("Report 1 One_Two p1-3 2026-12-24", "Report 2  p4 2026-12-24", "Report 3 x p5 2026-12-24"), f)
        assertEquals(listOf("same", "same-2", "same-3"), leaf.pdf.splitNamesFrom("same", "a", p)); assertEquals("part 1", leaf.pdf.splitNamesFrom("{title}", "a", p)[0])
        assertEquals(null, leaf.pdf.namePatternProblem("{name} part {number}")); assertTrue("{nmae}" in leaf.pdf.namePatternProblem("{nmae}")!!); assertTrue("cannot have" in leaf.pdf.namePatternProblem("a/b")!!); assertTrue(leaf.pdf.namePatternProblem("{name") != null)
    }

    @Test fun mergesWholeFilesInOrderAndKeepsSourcesUntouched() {
        val before = report.length() to form.length()
        val target = out("merged")
        val n = PdfBoxTools.merge(listOf(MergeInput(report, (0 until 11).toList()), MergeInput(form, listOf(0)), MergeInput(scan, listOf(0))), MergeOptions(), target)
        assertEquals(13, n)
        Pdf.open(target).use { d -> assertEquals(13, d.view.pageCount)
            val o = d.view.outline(); assertEquals(listOf("leaf-test-1-report", "leaf-test-2-form", "leaf-test-3-scan"), o.map { it.title })
            assertEquals(listOf(0, 11, 12), o.map { it.pageIndex }, "each bookmark points at the first page of its file")
            assertTrue(d.view.text(0).contains("Honey"), "the first file comes first") }
        assertEquals(before, report.length() to form.length())
    }

    @Test fun pageRangesPickOnlyThosePagesAndOrderOfFilesCanChange() {
        val target = out("ranges")
        PdfBoxTools.merge(listOf(MergeInput(form, listOf(0)), MergeInput(report, listOf(2, 3, 4))), MergeOptions(bookmarkPerFile = false), target)
        Pdf.open(target).use { d -> assertEquals(4, d.view.pageCount); assertTrue(d.view.outline().isEmpty(), "no bookmarks when the option is off")
            val src = Pdf.open(report).use { it.view.text(2) }; assertEquals(src.trim(), d.view.text(1).trim(), "page 2 of the result is page 3 of the report") }
    }

    @Test fun formFieldsSurvive() {
        val target = out("forms")
        PdfBoxTools.merge(listOf(MergeInput(report, listOf(0)), MergeInput(form, listOf(0))), MergeOptions(), target)
        org.apache.pdfbox.Loader.loadPDF(target).use { d -> assertTrue((d.documentCatalog.acroForm?.fields?.size ?: 0) > 0, "the form fields are still there") }
    }

    @Test fun theSameFileTwiceWorks() {
        val target = out("twice")
        assertEquals(22, PdfBoxTools.merge(listOf(MergeInput(report, (0 until 11).toList()), MergeInput(report, (0 until 11).toList())), MergeOptions(), target))
        assertEquals(22, PdfBoxTools.pageCount(target))
    }

    @Test fun refusesToOverwriteASourceAndLeavesNoHalfFile() {
        val copy = out("src"); report.copyTo(copy, overwrite = true)
        val err = assertFailsWith<IllegalArgumentException> { PdfBoxTools.merge(listOf(MergeInput(copy, listOf(0))), MergeOptions(), copy) }
        assertTrue(err.message!!.contains("different name"))
        val bad = out("notpdf"); bad.writeText("not a pdf")
        val target = File(bad.parentFile, "never-written.pdf")
        assertFailsWith<Exception> { PdfBoxTools.merge(listOf(MergeInput(report, listOf(0)), MergeInput(bad, listOf(0))), MergeOptions(), target) }
        assertFalse(target.exists()); assertFalse(File(target.path + ".leaf-tmp").exists())
    }

    @Test fun twoHundredPagesMergeWellUnderFiveSeconds() {
        val t = out("big"); val start = System.nanoTime()
        PdfBoxTools.merge(listOf(MergeInput(report, (0 until 11).toList())), MergeOptions(), t) // warm up
        val big = File("../spikes/testdata/text300.pdf"); if (!big.exists()) return
        val target = out("big2"); val s2 = System.nanoTime()
        val n = PdfBoxTools.merge(listOf(MergeInput(big, (0 until 100).toList()), MergeInput(big, (100 until 200).toList())), MergeOptions(), target)
        val ms = (System.nanoTime() - s2) / 1_000_000
        println("MERGE 2x100 pages from text300.pdf: $ms ms ($n pages)")
        assertEquals(200, n); assertTrue(ms < 5000, "took $ms ms")
    }

    @Test fun scansMergeFastToo() {
        val small = File("../spikes/testdata/scan120-small.pdf"); if (!small.exists()) return
        val target = out("scans"); val start = System.nanoTime()
        val n = PdfBoxTools.merge(listOf(MergeInput(small, (0 until 100).toList()), MergeInput(small, (20 until 120).toList())), MergeOptions(), target)
        val ms = (System.nanoTime() - start) / 1_000_000
        println("MERGE 2x100 scanned pages from scan120-small.pdf (45 MB): $ms ms, result ${target.length() / 1_000_000} MB")
        assertEquals(200, n); assertTrue(ms < 5000, "took $ms ms")
    }
}
