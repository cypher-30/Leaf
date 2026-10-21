package leaf.pdf.jvm

import leaf.pdf.PrintFit
import leaf.pdf.PrintOptions
import leaf.pdf.PrintSides
import leaf.pdf.PrinterInfo
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.printing.PDFPrintable
import org.apache.pdfbox.printing.Scaling
import java.awt.Graphics
import java.awt.print.PageFormat
import java.awt.print.Pageable
import java.awt.print.Printable
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import java.io.File
import java.util.concurrent.CancellationException
import javax.print.PrintService
import javax.print.PrintServiceLookup
import javax.print.attribute.HashPrintRequestAttributeSet
import javax.print.attribute.standard.Chromaticity
import javax.print.attribute.standard.Copies
import javax.print.attribute.standard.JobName
import javax.print.attribute.standard.SheetCollate
import javax.print.attribute.standard.Sides

/** Printing through the Windows print system (Java print service), with PDFBox drawing the pages. */
internal object PdfPrinting {
    private fun services(): List<PrintService> = PrintServiceLookup.lookupPrintServices(null, null).toList()

    fun printers(): List<PrinterInfo> {
        val default = PrintServiceLookup.lookupDefaultPrintService()?.name
        return services().map { s ->
            PrinterInfo(
                s.name, s.name == default,
                canTwoSided = s.isAttributeValueSupported(Sides.TWO_SIDED_LONG_EDGE, null, null),
                canBlackAndWhite = s.isAttributeValueSupported(Chromaticity.MONOCHROME, null, null),
            )
        }.sortedWith(compareByDescending<PrinterInfo> { it.isDefault }.thenBy { it.name.lowercase() })
    }

    private fun scaling(fit: PrintFit) = when (fit) { PrintFit.Shrink -> Scaling.SHRINK_TO_FIT; PrintFit.Fit -> Scaling.SCALE_TO_FIT; PrintFit.Actual -> Scaling.ACTUAL_SIZE }

    /** The attributes asked of the printer; only the ones it supports are included, so a missing feature never makes the job fail. */
    fun attributes(service: PrintService?, o: PrintOptions): HashPrintRequestAttributeSet {
        val a = HashPrintRequestAttributeSet()
        a.add(JobName(o.jobName, null))
        if (o.copies > 1) { a.add(Copies(o.copies)); a.add(SheetCollate.COLLATED) }
        val sides = when (o.sides) { PrintSides.One -> null; PrintSides.LongEdge -> Sides.TWO_SIDED_LONG_EDGE; PrintSides.ShortEdge -> Sides.TWO_SIDED_SHORT_EDGE }
        if (sides != null && (service == null || service.isAttributeValueSupported(sides, null, null))) a.add(sides)
        if (o.blackAndWhite && (service == null || service.isAttributeValueSupported(Chromaticity.MONOCHROME, null, null))) a.add(Chromaticity.MONOCHROME)
        return a
    }

    /** The chosen pages as their own small document, so the printer is only ever sent those pages. Both documents stay open while printing. */
    internal fun subset(src: PDDocument, pages: List<Int>): PDDocument {
        val out = PDDocument()
        for (p in pages) out.importPage(src.getPage(p))
        return out
    }

    /**
     * The pages to print as a Pageable: every page gets the printer's paper turned to match the page (wide pages go landscape) and is drawn
     * by PDFBox with the chosen sizing. [printerPage] is the printer's default page; [onPage] is told when each page starts being drawn.
     */
    fun pageable(doc: PDDocument, fit: PrintFit, printerPage: PageFormat, onPage: (Int) -> Unit = {}): Pageable {
        val printable = PDFPrintable(doc, scaling(fit), false, 0f, true)
        val formats = (0 until doc.numberOfPages).map { i ->
            val page = doc.getPage(i); val rot = ((page.rotation % 360) + 360) % 360
            val box = page.cropBox
            val w = if (rot == 90 || rot == 270) box.height else box.width; val h = if (rot == 90 || rot == 270) box.width else box.height
            PageFormat().apply { this.paper = printerPage.paper; orientation = if (w > h) PageFormat.LANDSCAPE else PageFormat.PORTRAIT }
        }
        val counted = Printable { g: Graphics, pf: PageFormat, i: Int -> onPage(i); printable.print(g, pf, i) }
        return object : Pageable {
            override fun getNumberOfPages() = doc.numberOfPages
            override fun getPageFormat(i: Int) = formats[i]
            override fun getPrintable(i: Int) = counted
        }
    }

    fun print(source: File, o: PrintOptions, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean) {
        require(o.pages.isNotEmpty()) { "Choose at least one page to print." }
        require(o.copies in 1..99) { "Choose between 1 and 99 copies." }
        val service = services().firstOrNull { it.name == o.printer } ?: throw IllegalArgumentException("Leaf cannot find the printer \"${o.printer}\" any more. Choose another one.")
        Loader.loadPDF(RandomAccessReadBufferedFile(source)).use { d ->
            require(o.pages.all { it in 0 until d.numberOfPages }) { "A chosen page is not in this file." }
            subset(d, o.pages).use { sub ->
                val job = PrinterJob.getPrinterJob()
                job.printService = service
                job.jobName = o.jobName
                val attrs = attributes(service, o)
                val total = sub.numberOfPages
                var started = 0
                job.setPageable(pageable(sub, o.fit, job.defaultPage()) { i ->
                    if (cancelled()) { job.cancel(); return@pageable }
                    started = maxOf(started, i + 1); onProgress(started - 1, total)
                })
                try { job.print(attrs) } catch (e: PrinterException) {
                    if (cancelled()) throw CancellationException("Stopped.")
                    throw IllegalStateException("The printer did not accept the job. " + (e.message?.takeIf { it.isNotBlank() } ?: "Check that it is on and connected."))
                }
                if (cancelled()) throw CancellationException("Stopped.")
                onProgress(total, total)
            }
        }
    }
}
