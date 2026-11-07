import leaf.pdf.TextExportOptions
import leaf.pdf.TextFormat
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextExportTest {
    private val plain = PDType1Font(FontName.HELVETICA); private val bold = PDType1Font(FontName.HELVETICA_BOLD); private val italic = PDType1Font(FontName.HELVETICA_OBLIQUE)
    private fun dir() = File.createTempFile("textexport", "").apply { delete(); mkdirs() }
    private fun testFile(name: String) = File("../testdata/$name").also { require(it.exists()) { "missing ${it.absolutePath}" } }

    /** Draws [parts] one after another on one line starting at ([x], [y]). */
    private fun line(cs: PDPageContentStream, size: Float, x: Float, y: Float, vararg parts: Pair<PDFont, String>) {
        var cx = x
        for ((f, t) in parts) { cs.beginText(); cs.setFont(f, size); cs.newLineAtOffset(cx, y); cs.showText(t); cs.endText(); cx += f.getStringWidth(t) / 1000f * size }
    }

    /** Three pages: a running header, page numbers, headings, wrapped paragraphs, styles, a link, a hyphenated word, two lists, and a paragraph that runs over a page. */
    private fun sample(file: File) {
        PDDocument().use { d ->
            repeat(3) { n ->
                val page = PDPage(PDRectangle.A4); d.addPage(page)
                PDPageContentStream(d, page).use { cs ->
                    line(cs, 9f, 50f, 800f, plain to "Garden Club Report")
                    line(cs, 9f, 290f, 30f, plain to "${n + 1}")
                    when (n) {
                        0 -> {
                            line(cs, 24f, 50f, 740f, bold to "Growing Beans")
                            line(cs, 11f, 50f, 700f, plain to "Beans are easy to grow. Visit https://example.org/beans. Read the infor-")
                            line(cs, 11f, 50f, 686f, plain to "mation first.")
                            line(cs, 16f, 50f, 640f, bold to "Sowing")
                            line(cs, 11f, 50f, 610f, plain to "Sow seeds ", bold to "twice", plain to " as deep as they are wide ", italic to "in spring", plain to ".")
                            line(cs, 11f, 50f, 570f, plain to "• Water daily"); line(cs, 11f, 50f, 556f, plain to "• Mulch well"); line(cs, 11f, 50f, 542f, plain to "• Pick often")
                            line(cs, 11f, 50f, 510f, plain to "1. Dig the bed"); line(cs, 11f, 50f, 496f, plain to "2. Sow the seeds")
                            line(cs, 11f, 50f, 450f, plain to "Maths: 5 * 3 = 15 <ok> & [x]")
                        }
                        1 -> { line(cs, 16f, 50f, 740f, bold to "Harvest"); line(cs, 11f, 50f, 700f, plain to "The pods are ready when") }
                        else -> line(cs, 11f, 50f, 740f, plain to "they snap cleanly.")
                    }
                }
            }
            d.documentInformation.title = "Beans & Peas"
            d.save(file)
        }
    }

    private fun export(src: File, format: TextFormat, options: TextExportOptions = TextExportOptions(), pages: List<Int> = listOf(0, 1, 2)): Pair<String, leaf.pdf.TextExportResult> {
        val out = File(src.parentFile, "out-${System.nanoTime()}.${format.extension}")
        val r = PdfBoxTools.pdfToText(src, pages, format, options, out, { _, _ -> }, { false })
        return out.readText(Charsets.UTF_8) to r
    }

    @Test fun markdownRebuildsHeadingsStylesListsAndLinks() {
        val d = dir()
        try {
            val src = File(d, "s.pdf").also { sample(it) }
            val (md, r) = export(src, TextFormat.Markdown)
            assertEquals(3, r.pages); assertTrue(r.pagesWithoutText.isEmpty()); assertTrue(r.words > 40, "words ${r.words}")
            for (want in listOf("# Growing Beans", "## Sowing", "## Harvest", "**twice**", "*in spring*", "- Water daily", "- Pick often", "1. Dig the bed", "2. Sow the seeds",
                "<https://example.org/beans>.", "information first.", "<!-- Page 2 -->", "5 \\* 3 = 15 \\<ok\\> & \\[x\\]")) assertTrue(md.contains(want), "missing [$want] in:\n$md")
            assertFalse(md.contains("Garden Club Report"), "the running header should be left out"); assertFalse(Regex("(?m)^[123]$").containsMatchIn(md), "page numbers should be left out")
            assertTrue(md.contains("Beans are easy to grow."), md)
        } finally { d.deleteRecursively() }
    }

    @Test fun webPageHasStructureEscapesAndTheDocumentTitle() {
        val d = dir()
        try {
            val (html, _) = export(File(d, "s.pdf").also { sample(it) }, TextFormat.Web)
            for (want in listOf("<meta charset=\"utf-8\">", "<title>Beans &amp; Peas</title>", "<h1>Growing Beans</h1>", "<h2>Sowing</h2>", "<strong>twice</strong>", "<em>in spring</em>", "<ul>", "<li>Water daily</li>", "</ul>", "<ol>",
                "<li>Dig the bed</li>", "<a href=\"https://example.org/beans\">https://example.org/beans</a>.", "&lt;ok&gt; &amp; [x]", "id=\"page-2\"")) assertTrue(html.contains(want), "missing [$want] in:\n$html")
            assertFalse(html.contains("Garden Club Report"))
        } finally { d.deleteRecursively() }
    }

    @Test fun plainTextKeepsWordsAndListsWithoutMarks() {
        val d = dir()
        try {
            val (txt, _) = export(File(d, "s.pdf").also { sample(it) }, TextFormat.Text)
            for (want in listOf("Growing Beans", "Sowing", "- Water daily", "1. Dig the bed", "information first.", "[Page 3]", "5 * 3 = 15 <ok> & [x]")) assertTrue(txt.contains(want), "missing [$want] in:\n$txt")
            assertFalse(txt.contains("**") || txt.contains("<h1>") || txt.contains("\\*"))
        } finally { d.deleteRecursively() }
    }

    @Test fun withoutPageMarkersAParagraphOverAPageBreakIsOneParagraph() {
        val d = dir()
        try {
            val (md, _) = export(File(d, "s.pdf").also { sample(it) }, TextFormat.Markdown, TextExportOptions(pageMarkers = false))
            assertTrue(md.contains("The pods are ready when they snap cleanly."), md); assertFalse(md.contains("Page 2"))
        } finally { d.deleteRecursively() }
    }

    @Test fun runningTextIsKeptWhenAskedAndLinesStayWhenAsked() {
        val d = dir()
        try {
            val src = File(d, "s.pdf").also { sample(it) }
            assertTrue(export(src, TextFormat.Text, TextExportOptions(dropRunningText = false)).first.contains("Garden Club Report"))
            val kept = export(src, TextFormat.Text, TextExportOptions(keepLineBreaks = true)).first
            assertTrue(kept.contains("Read the infor-\nmation first."), kept)
        } finally { d.deleteRecursively() }
    }

    @Test fun onlyTheChosenPagesAreSaved() {
        val d = dir()
        try {
            val (md, r) = export(File(d, "s.pdf").also { sample(it) }, TextFormat.Markdown, pages = listOf(1))
            assertEquals(1, r.pages); assertTrue(md.contains("# Harvest"), md); assertFalse(md.contains("Growing Beans")) // the levels are worked out from the pages saved: here Harvest is the only heading size
        } finally { d.deleteRecursively() }
    }

    @Test fun pagesWithoutTextAreReportedAndAScanIsRefusedInPlainWords() {
        val d = dir()
        try {
            val mixed = File(d, "m.pdf")
            PDDocument().use { doc -> repeat(2) { doc.addPage(PDPage()) }; PDPageContentStream(doc, doc.getPage(0)).use { line(it, 12f, 50f, 700f, plain to "Only the first page has words") }; doc.save(mixed) }
            val (_, r) = export(mixed, TextFormat.Text, pages = listOf(0, 1))
            assertEquals(listOf(1), r.pagesWithoutText)
            val e = assertFailsWith<IllegalArgumentException> { export(testFile("leaf-test-3-scan.pdf").let { f -> File(d, "scan.pdf").also { f.copyTo(it) } }, TextFormat.Text) }
            assertTrue(e.message!!.contains("Scan to text"), e.message)
        } finally { d.deleteRecursively() }
    }

    @Test fun anExistingFileIsNotReplacedAndAStopLeavesNothingBehind() {
        val d = dir()
        try {
            val src = File(d, "s.pdf").also { sample(it) }
            val taken = File(d, "taken.txt").also { it.writeText("mine") }
            assertFailsWith<IllegalArgumentException> { PdfBoxTools.pdfToText(src, listOf(0), TextFormat.Text, TextExportOptions(), taken, { _, _ -> }, { false }) }
            assertEquals("mine", taken.readText())
            val target = File(d, "never.md")
            assertFailsWith<CancellationException> { PdfBoxTools.pdfToText(src, listOf(0, 1), TextFormat.Markdown, TextExportOptions(), target, { _, _ -> }, { true }) }
            assertFalse(target.exists()); assertFalse(File(d, "never.md.leaf-tmp").exists())
        } finally { d.deleteRecursively() }
    }

    /** Pages turned a quarter turn, with upright body words, numbered by Leaf's own page numbers (written upright on turned pages): the numbers must be recognised as page numbers and left out. */
    @Test fun pageNumbersOnTurnedPagesAreLeftOut() {
        val d = dir()
        try {
            for (turn in listOf(90, 180, 270)) {
                val bytes = java.io.ByteArrayOutputStream().also { out ->
                    PDDocument().use { doc ->
                        repeat(3) { n ->
                            val page = PDPage(PDRectangle(300f, 400f)).also { it.rotation = turn }; doc.addPage(page)
                            PDPageContentStream(doc, page).use { cs ->
                                cs.beginText(); cs.setFont(plain, 12f)
                                val a = Math.toRadians(turn.toDouble()); val c = Math.cos(a).toFloat(); val sn = Math.sin(a).toFloat()
                                cs.setTextMatrix(org.apache.pdfbox.util.Matrix(c, sn, -sn, c, 150f, 200f)); cs.showText("Body words on a turned page ${n + 1}"); cs.endText()
                            }
                        }
                        doc.save(out)
                    }
                }.toByteArray()
                leaf.pdf.jvm.Pdf.open("t.pdf", bytes).use { doc ->
                    doc.addPageNumbers(leaf.pdf.NumberSpec(style = leaf.pdf.NumberStyle.Plain, startAt = 41), listOf(0, 1, 2))
                    val src = File(d, "turned-$turn.pdf"); doc.saveCopy(src)
                    val (kept, _) = export(src, TextFormat.Text)
                    assertTrue(kept.contains("Body words on a turned page 2"), "turn $turn: body kept:\n$kept")
                    assertFalse(Regex("(?m)^(41|42|43)$").containsMatchIn(kept), "turn $turn: the page numbers should be left out:\n$kept")
                    val (all, _) = export(src, TextFormat.Text, TextExportOptions(dropRunningText = false))
                    assertTrue(all.contains("41") && all.contains("43"), "turn $turn: the numbers are there when asked to keep them:\n$all")
                }
            }
        } finally { d.deleteRecursively() }
    }

    /** A file whose owner switched off "Allow copying text" is refused unless the owner password is given. */
    @Test fun aFileThatLimitsCopyingNeedsTheOwnerPassword() {
        val d = dir()
        try {
            val plainFile = File(d, "p.pdf").also { sample(it) }
            val limited = File(d, "limited.pdf")
            PdfBoxTools.addPassword(plainFile, "", "owner-key-9", leaf.pdf.PdfPermissions(copyText = false), limited)
            assertTrue(PdfBoxTools.copyLimited(limited))
            assertFalse(PdfBoxTools.copyLimited(plainFile))
            assertFalse(PdfBoxTools.copyLimited(limited, "owner-key-9"))
            assertTrue(PdfBoxTools.copyLimited(limited, "wrong"))
            val none = runCatching { export(limited, TextFormat.Text) }
            assertTrue(none.isFailure && none.exceptionOrNull()!!.message!!.contains("owner password"), none.toString())
            val out = File(d, "o.txt")
            val bad = runCatching { PdfBoxTools.pdfToText(limited, listOf(0), TextFormat.Text, TextExportOptions(), out, { _, _ -> }, { false }, "wrong") }
            assertEquals("That password is not right.", bad.exceptionOrNull()?.message); assertFalse(out.exists())
            PdfBoxTools.pdfToText(limited, listOf(0), TextFormat.Text, TextExportOptions(), out, { _, _ -> }, { false }, "owner-key-9")
            assertTrue(out.length() > 0)
        } finally { d.deleteRecursively() }
    }

    /** Writes testdata/leaf-test-5-limited.pdf (the report with "Allow copying text" off, owner password owner-key-9) when LEAF_WRITE_SAMPLE_LIMITED names the file. */
    @Test fun writeTheLimitedSampleWhenAsked() {
        System.getenv("LEAF_WRITE_SAMPLE_LIMITED")?.let { out ->
            File(out).delete()
            PdfBoxTools.addPassword(testFile("leaf-test-1-report.pdf"), "", "owner-key-9", leaf.pdf.PdfPermissions(copyText = false), File(out))
        }
    }

    /** Opening with the open password strips the file's limits from Leaf's working copy: Leaf must remember them and refuse Save a copy. */
    @Test fun aLimitedFileOpenedWithItsOpenPasswordCannotBeSavedAsAnUnlimitedCopy() {
        val d = dir()
        try {
            val plainFile = File(d, "p.pdf").also { sample(it) }
            val both = File(d, "both.pdf")
            PdfBoxTools.addPassword(plainFile, "open-me-1", "owner-key-9", leaf.pdf.PdfPermissions(copyText = false), both)
            assertFalse(PdfBoxTools.copyLimited(both, ""), "needs a password to open at all")
            assertTrue(PdfBoxTools.copyLimited(both, "open-me-1"))
            leaf.pdf.jvm.Pdf.openProtected(both, "open-me-1").use { doc ->
                assertTrue(doc.copyLimited)
                val r = runCatching { doc.saveCopy(File(d, "copy.pdf")) }
                assertTrue(r.isFailure && r.exceptionOrNull()!!.message!!.contains("owner password"), r.toString())
                assertFalse(File(d, "copy.pdf").exists())
            }
            leaf.pdf.jvm.Pdf.openProtected(both, "owner-key-9").use { doc ->
                assertFalse(doc.copyLimited); doc.saveCopy(File(d, "copy.pdf")); assertTrue(File(d, "copy.pdf").exists())
            }
        } finally { d.deleteRecursively() }
    }

    @Test fun theReportComesOutWithItsHeadings() {
        val d = dir()
        try {
            val src = File(d, "r.pdf").also { testFile("leaf-test-1-report.pdf").copyTo(it) }
            val (md, r) = export(src, TextFormat.Markdown, pages = (0 until 11).toList())
            assertEquals(11, r.pages); assertTrue(r.pagesWithoutText.isEmpty())
            assertTrue(md.lines().any { it.startsWith("# ") && it.contains("Honey Bee") }, md.take(600))
            assertTrue(md.lines().count { it.startsWith("#") } >= 6, "headings: ${md.lines().filter { it.startsWith("#") }}")
            File("build/text-export-report.md").also { it.parentFile.mkdirs() }.writeText(md, Charsets.UTF_8)
        } finally { d.deleteRecursively() }
    }
}
