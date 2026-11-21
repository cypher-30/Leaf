import leaf.pdf.OcrQuality
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Performance threshold "OCR under 6 s a page at 300 dpi", on six dense pages (40 lines each) of the 1 GB test scan. Skipped without it. */
class OcrTimingTest {
    @Test fun densePagesAt300Dpi() {
        val big = File("../spikes/testdata/scan840.pdf")
        if (!big.isFile) { println("scan840.pdf not present (make it with GenBigScan); skipped"); return }
        PdfBoxTools.dataDir = File(System.getProperty("java.io.tmpdir"), "leaf-test-ocrtime").also { it.mkdirs() }
        val six = File.createTempFile("dense6-", ".pdf").also { it.deleteOnExit() }
        Loader.loadPDF(big).use { src -> PDDocument().use { d -> for (i in 0 until 6) d.importPage(src.getPage(i * 97)); d.save(six) } }
        val out = File(six.parentFile, six.nameWithoutExtension + "-ocr.pdf").also { it.delete(); it.deleteOnExit() }
        val t0 = System.nanoTime()
        PdfBoxTools.ocr(six, listOf("eng"), OcrQuality.Careful, false, out)
        val perPage = (System.nanoTime() - t0) / 1e9 / 6
        println("OCR at 300 dpi, 6 dense pages, ${Runtime.getRuntime().availableProcessors()} processors: ${"%.2f".format(perPage)} s a page (wall time, pages read side by side)")
        assertTrue(perPage < 6.0, "$perPage s a page")
    }
}
