import leaf.pdf.*
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.Random
import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Split by bookmark and by size. */
class SplitSmartTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages, two levels of bookmarks
    private fun tmp() = Files.createTempDirectory("leaf-split2").toFile()

    private fun bm(level: Int, title: String, page: Int?) = BookmarkEntry(level, title, page)

    @Test fun theBookmarksOfARealFileComeOutInOrderWithTheirLevels() {
        val all = PdfBoxTools.bookmarks(report)
        assertEquals(24, all.size)
        assertEquals(listOf(1, 1, 1, 2, 2, 2), all.take(6).map { it.level })
        assertEquals("2. The colony", all[2].title); assertEquals(3, all[2].page)
        assertEquals(listOf(10, 14), bookmarkLevels(all))
    }

    @Test fun splitAtTopLevelBookmarksKeepsEveryPageAndNamesTheFiles() {
        val all = PdfBoxTools.bookmarks(report)
        val plan = planSplitByBookmarks(all, 1, "", 11)
        assertEquals(null, plan.problem)
        assertEquals((0 until 11).toList(), plan.pieces.flatten(), "every page is in exactly one file, in order")
        assertEquals(listOf(0), plan.pieces.first(), "the page before the first bookmark is a file of its own")
        assertEquals(null, plan.titles!!.first()); assertEquals("Contents", plan.titles!![1])
        val names = splitNames("Report", plan.pieces, true, true, false, plan.titles, true)
        assertEquals("Report-01", names[0]); assertTrue(names[1].startsWith("Report-02-Contents"), names[1])
        assertEquals(names.size, names.toSet().size)
    }

    @Test fun aTitleFilterPicksWhereFilesStartAndPatternsWork() {
        val all = PdfBoxTools.bookmarks(report)
        val chapters = planSplitByBookmarks(all, 1, "^\\d+\\.", 11)
        assertEquals(null, chapters.problem)
        assertEquals(listOf(0, 1), chapters.pieces.first(), "the title page and contents come before chapter 1")
        assertEquals("1. Introduction", chapters.titles!![1]); assertEquals(9, chapters.pieces.size)
        assertEquals(listOf(9, 10), chapters.pieces.last(), "the appendix stays with the glossary: it does not match")
        val plain = planSplitByBookmarks(all, 0, "SPRING", 11) // plain words, capitals ignored, any level
        assertEquals(null, plain.problem); assertEquals(2, plain.pieces.size); assertEquals("Spring", plain.titles!![1])
    }

    @Test fun deeperLevelsAndSeveralBookmarksOnOnePage() {
        val e = listOf(bm(1, "A", 0), bm(2, "A1", 0), bm(2, "A2", 3), bm(1, "B", 5), bm(2, "B1", 5))
        val l1 = planSplitByBookmarks(e, 1, "", 8); assertEquals(listOf((0..4).toList(), (5..7).toList()), l1.pieces); assertEquals(listOf("A", "B"), l1.titles)
        val l2 = planSplitByBookmarks(e, 2, "", 8); assertEquals(listOf((0..2).toList(), (3..4).toList(), (5..7).toList()), l2.pieces)
        val any = planSplitByBookmarks(e, 0, "", 8); assertEquals(listOf((0..2).toList(), (3..4).toList(), (5..7).toList()), any.pieces)
        assertEquals(listOf("A", "A2", "B"), any.titles, "the first bookmark on a page names the file")
        assertEquals(listOf(2, 3), bookmarkLevels(e))
    }

    @Test fun problemsAreSaidInPlainWords() {
        val e = listOf(bm(1, "A", 0), bm(1, "B", 4), bm(2, "Bx", 4))
        assertTrue(planSplitByBookmarks(emptyList(), 1, "", 10).problem!!.contains("no bookmarks"))
        assertTrue(planSplitByBookmarks(listOf(bm(1, "x", null)), 1, "", 10).problem!!.contains("no bookmarks"))
        assertTrue(planSplitByBookmarks(e, 3, "", 10).problem!!.contains("level 3"))
        assertTrue(planSplitByBookmarks(e, 1, "zzz", 10).problem!!.contains("zzz"))
        assertTrue(planSplitByBookmarks(e, 1, "(", 10).problem!!.contains("not a valid pattern"))
        assertTrue(planSplitByBookmarks(listOf(bm(1, "Only", 0)), 1, "", 10).problem!!.contains("only one file"))
        val many = (0 until 600).map { bm(1, "c$it", it) }
        assertTrue(planSplitByBookmarks(many, 1, "", 600).problem!!.contains("500"))
        assertEquals(2, planSplitByBookmarks(listOf(bm(1, "Beyond", 99), bm(1, "A", 0), bm(1, "B", 2)), 1, "", 5).pieces.size, "a bookmark to a page that is not there is ignored")
    }

    /** [pages] pages, each with its own incompressible picture of about [kb] KB; the first [shared] pages also draw the one shared picture. */
    private fun pictures(file: File, pages: Int, kb: Int, sharedKb: Int = 0) {
        val rnd = Random(7)
        fun noise(kbSize: Int): BufferedImage {
            val side = Math.sqrt(kbSize * 1024.0 / 3).toInt().coerceAtLeast(8)
            return BufferedImage(side, side, BufferedImage.TYPE_INT_RGB).also { im -> for (y in 0 until side) for (x in 0 until side) im.setRGB(x, y, rnd.nextInt(0xFFFFFF)) }
        }
        PDDocument().use { d ->
            val shared = if (sharedKb > 0) LosslessFactory.createFromImage(d, noise(sharedKb)) else null
            repeat(pages) {
                val page = PDPage(PDRectangle(300f, 400f)); d.addPage(page)
                val own = if (kb > 0) LosslessFactory.createFromImage(d, noise(kb)) else null
                PDPageContentStream(d, page).use { cs ->
                    own?.let { cs.drawImage(it, 10f, 10f, 100f, 100f) }
                    shared?.let { cs.drawImage(it, 120f, 10f, 100f, 100f) }
                }
            }
            d.save(file)
        }
    }

    @Test fun splitBySizeKeepsEveryFileUnderTheLimitAndTheRealFilesMatch() {
        val dir = tmp()
        try {
            val src = File(dir, "pics.pdf"); pictures(src, 10, 100)
            val limit = 350L * 1024
            val plan = PdfBoxTools.planSplitBySize(src, limit)
            assertEquals((0 until 10).toList(), plan.pieces.flatten(), "every page is in exactly one file, in order")
            assertTrue(plan.sizes.all { it <= limit }, "measured sizes ${plan.sizes}")
            assertTrue(plan.pieces.size in 3..5, "about three pages a file: ${plan.pieces}")
            assertTrue(plan.tooBig.isEmpty())
            assertTrue(plan.pieces.dropLast(1).all { p -> p.size >= 2 }, "files are filled up, not cut short: ${plan.pieces}")
            // and the files Split really writes are the size that was measured
            val made = PdfBoxTools.split(src, plan.pieces, plan.pieces.indices.map { "part-$it" }, File(dir, "out"))
            made.forEachIndexed { i, f -> assertTrue(f.length() <= limit, "${f.name} is ${f.length()} bytes"); assertEquals(plan.sizes[i], f.length(), "measured equals written for ${f.name}") }
        } finally { dir.deleteRecursively() }
    }

    @Test fun picturesSharedByPagesAreCountedOncePerFileNotOncePerPage() {
        val dir = tmp()
        try {
            val src = File(dir, "shared.pdf"); pictures(src, 12, 0, sharedKb = 200) // one 200 KB picture drawn on every page
            val plan = PdfBoxTools.planSplitBySize(src, 260L * 1024)
            assertEquals(1, plan.pieces.size, "twelve pages sharing one picture fit one file of 260 KB; adding up the pages would say twelve files: ${plan.sizes}")
            val plan2 = PdfBoxTools.planSplitBySize(src, 150L * 1024)
            assertEquals(12, plan2.pieces.size, "the shared picture alone is over 150 KB, so every page is a file on its own")
            assertEquals((0 until 12).toList(), plan2.tooBig, "and each one is reported as over the limit")
        } finally { dir.deleteRecursively() }
    }

    @Test fun aPageOverTheLimitGetsItsOwnFileAndIsListed() {
        val dir = tmp()
        try {
            val src = File(dir, "mixed.pdf")
            PDDocument().use { d ->
                val rnd = Random(3)
                fun add(side: Int) {
                    val page = PDPage(PDRectangle(300f, 400f)); d.addPage(page)
                    val img = LosslessFactory.createFromImage(d, BufferedImage(side, side, BufferedImage.TYPE_INT_RGB).also { im -> for (y in 0 until side) for (x in 0 until side) im.setRGB(x, y, rnd.nextInt(0xFFFFFF)) })
                    PDPageContentStream(d, page).use { it.drawImage(img, 10f, 10f, 100f, 100f) }
                }
                add(60); add(60); add(400); add(60) // the third page is a 480 KB picture
                d.save(src)
            }
            val plan = PdfBoxTools.planSplitBySize(src, 100L * 1024)
            assertEquals(listOf(1), plan.pieces.indices.filter { plan.pieces[it] == listOf(2) }, "the big page stands alone: ${plan.pieces}")
            assertEquals(1, plan.tooBig.size); assertEquals(listOf(2), plan.pieces[plan.tooBig[0]])
            assertEquals((0 until 4).toList(), plan.pieces.flatten())
        } finally { dir.deleteRecursively() }
    }

    @Test fun aSinglePageFileAndStoppingWork() {
        val dir = tmp()
        try {
            val src = File(dir, "one.pdf"); pictures(src, 1, 20)
            val one = PdfBoxTools.planSplitBySize(src, 1_000_000L)
            assertEquals(listOf(listOf(0)), one.pieces)
            val many = File(dir, "many.pdf"); pictures(many, 6, 50)
            assertFailsWith<CancellationException> { PdfBoxTools.planSplitBySize(many, 120L * 1024, cancelled = { true }) }
            assertFailsWith<IllegalArgumentException> { PdfBoxTools.planSplitBySize(many, 100L) }
        } finally { dir.deleteRecursively() }
    }
}
