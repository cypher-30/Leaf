import leaf.pdf.PrintFit
import leaf.pdf.PrintOptions
import leaf.pdf.PrintSides
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.jvm.PdfPrinting
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.awt.Color
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Paper
import java.awt.print.Printable
import java.io.File
import java.nio.file.Files
import javax.print.attribute.standard.Chromaticity
import javax.print.attribute.standard.Copies
import javax.print.attribute.standard.JobName
import javax.print.attribute.standard.SheetCollate
import javax.print.attribute.standard.Sides
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Printing without a printer: the pages Leaf hands to the print system are drawn onto a picture of A4 paper and looked at, and the
 * job attributes are checked. The real hand-off to Windows is checked by the user.
 */
class PrintingTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun a4(): PageFormat = PageFormat().apply { paper = Paper().apply { setSize(595.0, 842.0); setImageableArea(0.0, 0.0, 595.0, 842.0) } }

    /** A document with one page of the given size filled black in the box [x0, x1] x [0, h] (user space), so where it lands on paper shows. */
    private fun blackBox(w: Float, h: Float, x0: Float, x1: Float): PDDocument = PDDocument().also { d ->
        val p = PDPage(PDRectangle(w, h)); d.addPage(p)
        PDPageContentStream(d, p).use { cs -> cs.setNonStrokingColor(0f, 0f, 0f); cs.addRect(x0, 0f, x1 - x0, h); cs.fill() }
    }

    /** Draws page [i] of [pageable] on a white picture of A4 paper (portrait or turned, as the page format says) and returns it. */
    private fun paint(doc: PDDocument, fit: PrintFit, i: Int = 0): BufferedImage {
        val pageable = PdfPrinting.pageable(doc, fit, a4())
        val pf = pageable.getPageFormat(i)
        val w = pf.width.toInt(); val h = pf.height.toInt()
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, w, h)
        assertEquals(Printable.PAGE_EXISTS, pageable.getPrintable(i).print(g, pf, i)); g.dispose()
        return img
    }
    private fun dark(img: BufferedImage, x: Int, y: Int) = (img.getRGB(x, y) and 255) < 80

    @Test fun printersAreListedWithTheDefaultFirstAndNeverThrow() {
        val list = PdfBoxTools.printers()
        if (list.isNotEmpty()) { assertTrue(list.count { it.isDefault } <= 1); if (list.any { it.isDefault }) assertTrue(list.first().isDefault) }
        assertEquals(list.map { it.name }.toSet().size, list.size, "no printer is listed twice")
    }

    @Test fun jobAttributesCarryCopiesSidesColourAndName() {
        val a = PdfPrinting.attributes(null, PrintOptions("p", listOf(0), copies = 3, sides = PrintSides.ShortEdge, blackAndWhite = true, jobName = "Leaf: plan.pdf"))
        assertEquals(3, (a.get(Copies::class.java) as Copies).value); assertEquals(SheetCollate.COLLATED, a.get(SheetCollate::class.java))
        assertEquals(Sides.TWO_SIDED_SHORT_EDGE, a.get(Sides::class.java)); assertEquals(Chromaticity.MONOCHROME, a.get(Chromaticity::class.java))
        assertEquals("Leaf: plan.pdf", (a.get(JobName::class.java) as JobName).value)
        val one = PdfPrinting.attributes(null, PrintOptions("p", listOf(0)))
        assertEquals(null, one.get(Copies::class.java)); assertEquals(null, one.get(Sides::class.java)); assertEquals(null, one.get(Chromaticity::class.java))
        assertEquals(Sides.TWO_SIDED_LONG_EDGE, PdfPrinting.attributes(null, PrintOptions("p", listOf(0), sides = PrintSides.LongEdge)).get(Sides::class.java))
    }

    @Test fun aPrinterThatCannotDoAFeatureIsNeverAskedForIt() {
        // a service that supports nothing: the attributes Leaf adds must be left out, not fail the job
        val none = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(javax.print.PrintService::class.java)) { _, m, _ -> if (m.name == "isAttributeValueSupported") false else null } as javax.print.PrintService
        val a = PdfPrinting.attributes(none, PrintOptions("p", listOf(0), copies = 2, sides = PrintSides.LongEdge, blackAndWhite = true))
        assertEquals(null, a.get(Sides::class.java)); assertEquals(null, a.get(Chromaticity::class.java)); assertNotNull(a.get(Copies::class.java))
    }

    @Test fun onlyTheChosenPagesAreInTheJobInTheOrderGiven() {
        val src = Loader.loadPDF(report)
        val pageable = PdfPrinting.pageable(PdfPrinting.subset(src, listOf(4, 0, 2)), PrintFit.Shrink, a4())
        assertEquals(3, pageable.numberOfPages)
        val titles = (0 until 3).map { i -> val img = BufferedImage(595, 842, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, 595, 842)
            pageable.getPrintable(i).print(g, pageable.getPageFormat(i), i); g.dispose(); (0 until 842 step 2).sumOf { y -> (0 until 595 step 2).count { x -> (img.getRGB(x, y) and 255) < 128 } } }
        assertEquals(3, titles.size); assertTrue(titles.all { it > 300 }, "every page really draws: $titles"); assertTrue(titles[1] != titles[0] && titles[1] != titles[2], "the pages differ, so they are the ones asked for")
        src.close()
    }

    @Test fun wideAndTallPagesGetTheRightPaperTurn() {
        val wide = blackBox(800f, 400f, 0f, 800f); val tall = blackBox(400f, 800f, 0f, 400f)
        assertEquals(PageFormat.LANDSCAPE, PdfPrinting.pageable(wide, PrintFit.Shrink, a4()).getPageFormat(0).orientation)
        assertEquals(PageFormat.PORTRAIT, PdfPrinting.pageable(tall, PrintFit.Shrink, a4()).getPageFormat(0).orientation)
        wide.close(); tall.close()
    }

    @Test fun shrinkKeepsABigPageInsideThePaperButActualSizeCutsItOff() {
        val big = blackBox(1200f, 1200f, 1100f, 1200f) // black only at the right edge of a page twice as wide as the paper
        val shrunk = paint(big, PrintFit.Shrink); val actual = paint(big, PrintFit.Actual)
        assertTrue(dark(shrunk, 590, 300), "shrunk: the right edge of the page lands at the right edge of the paper")
        assertTrue(!(0 until 595 step 5).any { x -> dark(actual, x, 300) }, "actual size: the black strip is off the paper")
        big.close()
    }

    @Test fun fitEnlargesASmallPageAndShrinkLeavesItSmall() {
        val small = blackBox(200f, 200f, 0f, 200f)
        val fit = paint(small, PrintFit.Fit); val shrink = paint(small, PrintFit.Shrink)
        assertTrue(dark(fit, 500, 421) && dark(fit, 297, 421), "fit: the small page now spans the paper width")
        assertTrue(dark(shrink, 297, 421) && !dark(shrink, 500, 421), "shrink: a small page keeps its size, in the middle of the paper")
        small.close()
    }

    @Test fun refusalsArePlainAndNothingIsPrinted() {
        fun say(f: () -> Unit) = assertFailsWith<IllegalArgumentException> { f() }.message!!
        assertTrue(say { PdfBoxTools.print(report, PrintOptions("x", emptyList())) }.contains("at least one page"))
        assertTrue(say { PdfBoxTools.print(report, PrintOptions("x", listOf(0), copies = 0)) }.contains("between 1 and 99"))
        assertTrue(say { PdfBoxTools.print(report, PrintOptions("x", listOf(0), copies = 100)) }.contains("between 1 and 99"))
        assertTrue(say { PdfBoxTools.print(report, PrintOptions("No such printer 123", listOf(0))) }.contains("cannot find the printer"))
    }
}
