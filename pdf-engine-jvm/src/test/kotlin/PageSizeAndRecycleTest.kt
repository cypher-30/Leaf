import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfiumNative
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PageSizeAndRecycleTest {
    private val files = listOf("leaf-test-1-report.pdf", "leaf-test-2-form.pdf", "leaf-test-3-scan.pdf").map { File("../testdata/$it") }

    /** Sizes now come from PDFBox (cheap); they must agree with what PDFium would report for the same pages. */
    @Test fun pdfBoxSizesMatchPdfium() {
        for (f in files) {
            val map = FileChannel.open(f.toPath(), StandardOpenOption.READ).use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
            val d = PdfiumNative.openMemory(PdfiumNative.addressOf(map), map.capacity().toLong())
            Pdf.open(f).use { doc ->
                assertEquals(PdfiumNative.pageCount(d), doc.view.pageCount, f.name)
                for (i in 0 until doc.view.pageCount) {
                    val p = PdfiumNative.loadPage(d, i)
                    val w = PdfiumNative.width(p); val h = PdfiumNative.height(p)
                    PdfiumNative.closePage(p)
                    val s = doc.view.pageSize(i)
                    assertTrue(abs(s.widthPt - w) < 0.5f && abs(s.heightPt - h) < 0.5f, "${f.name} page ${i + 1}: Leaf ${s.widthPt}x${s.heightPt}, PDFium ${w}x$h")
                }
            }
            PdfiumNative.closeDoc(d); PdfiumNative.unmap(map)
        }
    }

    @Test fun aTurnedPageSwapsItsSides() {
        Pdf.open(files[0]).use { doc ->
            val before = doc.view.pageSize(0)
            doc.rotatePage(0, 90)
            val after = doc.view.pageSize(0)
            assertTrue(abs(after.widthPt - before.heightPt) < 0.5f && abs(after.heightPt - before.widthPt) < 0.5f)
        }
    }

    /** The PDFium handle is re-opened every few renders to free its cache; a page must look the same before and after. */
    @Test fun pagesLookTheSameAcrossHandleRecycling() {
        Pdf.open(files[2]).use { doc ->
            val v = doc.view
            val first = v.render(0, 400).bgra
            repeat(40) { i -> v.render(i % v.pageCount, 300) } // well past several recycles
            assertTrue(first.contentEquals(v.render(0, 400).bgra), "page 1 changed after the PDFium handle was re-opened")
            v.text(1); v.links(1)
            assertTrue(first.contentEquals(v.render(0, 400).bgra))
        }
    }
}
