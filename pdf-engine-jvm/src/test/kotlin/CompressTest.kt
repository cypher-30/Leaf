import leaf.pdf.CompressPreset
import leaf.pdf.Note
import leaf.pdf.PagePoint
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.image.BufferedImage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Compressing: the six-page scan in testdata, plus small made-up files for the cases a scan does not cover. */
class CompressTest {
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun tmp(name: String) = File.createTempFile(name, ".pdf").also { it.delete() }

    private fun meanDifference(a: File, b: File, page: Int): Double {
        val x = Pdf.open(a).use { it.view.render(page, 400) }; val y = Pdf.open(b).use { it.view.render(page, 400) }
        assertEquals(x.width, y.width); assertEquals(x.height, y.height)
        var sum = 0L; var n = 0
        for (i in 0 until x.width * x.height) { sum += kotlin.math.abs((x.bgra[i * 4].toInt() and 255) - (y.bgra[i * 4].toInt() and 255)); n++ }
        return sum.toDouble() / n
    }

    @Test fun theSurveyCountsPicturesAndTheirShareOfTheFile() {
        val s = PdfBoxTools.survey(scan)
        assertEquals(6, s.pages); assertEquals(6, s.images)
        assertTrue(s.imageBytes > s.fileBytes * 0.5, "a scan is mostly pictures: ${s.imageBytes} of ${s.fileBytes}")
        val r = PdfBoxTools.survey(report)
        assertTrue(r.imageBytes < r.fileBytes, "the report is not all pictures")
    }

    @Test fun aScanGetsSmallerAndStillLooksTheSameAndKeepsItsPages() {
        val out = tmp("scanb")
        val r = PdfBoxTools.compress(scan, CompressPreset.Balanced, out)
        assertTrue(r.written && out.isFile, "something was saved")
        assertTrue(r.afterBytes < r.beforeBytes * 0.85, "at least 15% smaller: ${r.beforeBytes} -> ${r.afterBytes}")
        assertEquals(out.length(), r.afterBytes); assertEquals(6, r.imagesChanged); assertEquals(6, r.imagesTotal)
        assertEquals(6, Loader.loadPDF(out).use { it.numberOfPages })
        for (p in 0 until 6) assertTrue(meanDifference(scan, out, p) < 12.0, "page $p looks like the original")
        assertFalse(File(out.path + ".leaf-tmp").exists())
        assertEquals(scan.length(), r.beforeBytes); out.delete()
    }

    @Test fun strongerPresetsMakeSmallerFiles() {
        val sizes = CompressPreset.entries.map { p -> val o = tmp("scanp"); PdfBoxTools.compress(scan, p, o).also { o.delete() } }
        // The test scan is 200 dpi, which Light (220) leaves alone, so Light saves nothing here; the others do.
        assertFalse(sizes[0].written, "Light leaves a 200 dpi scan as it is")
        assertTrue(sizes[1].written && sizes[2].written)
        assertTrue(sizes[2].afterBytes < sizes[1].afterBytes, "Strong is smaller than Balanced: ${sizes.map { it.afterBytes }}")
        assertTrue(sizes[2].savedPercent > sizes[1].savedPercent)
    }

    @Test fun aFileWithNothingToSaveWritesNothing() {
        val out = tmp("report")
        val r = PdfBoxTools.compress(report, CompressPreset.Strong, out)
        if (!r.written) { assertFalse(out.exists()); assertEquals(0, r.savedPercent) }
        else { assertTrue(r.afterBytes < r.beforeBytes); assertEquals(Loader.loadPDF(report).use { PDFTextStripper().getText(it) }, Loader.loadPDF(out).use { PDFTextStripper().getText(it) }, "text is untouched"); out.delete() }
        assertFalse(File(out.path + ".leaf-tmp").exists())
    }

    /** A page with one picture drawn 4 x 3 inches. */
    private fun withPicture(w: Int, h: Int, alpha: Boolean): File {
        val img = BufferedImage(w, h, if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        val rnd = java.util.Random(7)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, (0xFF shl 24) or ((x * 255 / w) shl 16) or ((y * 255 / h) shl 8) or (128 + rnd.nextInt(40)))
        val f = tmp("pic")
        PDDocument().use { d ->
            val p = PDPage(PDRectangle(612f, 792f)); d.addPage(p)
            PDPageContentStream(d, p).use { cs -> cs.drawImage(LosslessFactory.createFromImage(d, img), 50f, 400f, 288f, 216f) }
            d.save(f)
        }
        return f
    }

    @Test fun aHugeLosslessPictureIsRedrawnSmallerAtTheSameSizeOnThePage() {
        val f = withPicture(1800, 1350, false) // 450 dpi on a 4 inch wide drawing
        val out = tmp("picout")
        val r = PdfBoxTools.compress(f, CompressPreset.Balanced, out)
        assertTrue(r.written && r.imagesChanged == 1, "changed ${r.imagesChanged}")
        assertTrue(r.afterBytes < r.beforeBytes * 0.5, "${r.beforeBytes} -> ${r.afterBytes}")
        assertTrue(meanDifference(f, out, 0) < 6.0, "same look and same place on the page")
        f.delete(); out.delete()
    }

    @Test fun seeThroughPicturesAreLeftAlone() {
        val f = withPicture(1800, 1350, true)
        val out = tmp("alpha")
        val r = PdfBoxTools.compress(f, CompressPreset.Strong, out)
        assertEquals(0, r.imagesChanged, "a picture with see-through parts keeps its edges")
        f.delete(); out.delete()
    }

    @Test fun notesSurviveACompression() {
        val marked = tmp("marked")
        Pdf.open(scan).use { doc -> doc.addNotes(listOf(Note.Comment(0, 0xB4372B, PagePoint(0.3f, 0.3f), "keep me"))); doc.saveCopy(marked) }
        val out = tmp("markedout")
        val r = PdfBoxTools.compress(marked, CompressPreset.Balanced, out)
        assertTrue(r.written)
        Pdf.open(out).use { doc -> assertEquals(listOf("keep me"), doc.view.allNotes().map { it.text }) }
        marked.delete(); out.delete()
    }

    @Test fun theCopyCannotReplaceTheOriginal() {
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.compress(scan, CompressPreset.Light, scan) }
        assertTrue(e.message!!.contains("cannot replace"), e.message)
    }

    @Test fun progressRunsFromStartToFinish() {
        val seen = ArrayList<Pair<Int, Int>>()
        val out = tmp("prog")
        PdfBoxTools.compress(scan, CompressPreset.Balanced, out, onProgress = { a, b -> seen += a to b })
        out.delete()
        assertTrue(seen.isNotEmpty() && seen.last().first == seen.last().second, "ends complete: ${seen.last()}")
        assertTrue(seen.zipWithNext().all { (a, b) -> b.first >= a.first }, "never goes backwards")
    }
}
