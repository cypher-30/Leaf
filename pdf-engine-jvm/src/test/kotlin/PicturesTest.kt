import leaf.pdf.PageFit
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** PDF pages to pictures and pictures to PDF pages. */
class PicturesTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun dir() = Files.createTempDirectory("leaf-pic").toFile()

    private fun colourPicture(dir: File, name: String, w: Int, h: Int, colour: Color, format: String = "png"): File {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.color = colour; g.fillRect(0, 0, w, h); g.dispose()
        return File(dir, name).also { ImageIO.write(img, format, it) }
    }

    @Test fun pagesBecomeNumberedPngsAtTheChosenSharpness() {
        val out = File(dir(), "Report (pictures)")
        val progress = ArrayList<Pair<Int, Int>>()
        val r = PdfBoxTools.pdfToPictures(report, listOf(0, 2, 10), PictureFormat.Png, PictureDetail.Normal, out, onProgress = { a, b -> progress += a to b })
        assertEquals(3, r.files); assertEquals(out, r.folder); assertTrue(r.bytes > 10_000)
        assertEquals(listOf("leaf-test-1-report page 01.png", "leaf-test-1-report page 03.png", "leaf-test-1-report page 11.png"), out.list()!!.sorted())
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        val first = ImageIO.read(File(out, "leaf-test-1-report page 01.png"))
        val page = Loader.loadPDF(report).use { it.getPage(0).cropBox }
        assertTrue(kotlin.math.abs(first.width - page.width * 150 / 72f) < 3f && kotlin.math.abs(first.height - page.height * 150 / 72f) < 3f, "size follows the sharpness: ${first.width}x${first.height}")
        var dark = 0; for (y in 0 until first.height step 3) for (x in 0 until first.width step 3) if ((first.getRGB(x, y) and 255) < 100) dark++
        assertTrue(dark > 200, "the page picture has drawn content, not a blank sheet")
        val small = File(dir(), "s"); PdfBoxTools.pdfToPictures(report, listOf(0), PictureFormat.Png, PictureDetail.Small, small)
        assertTrue(ImageIO.read(small.listFiles()!!.first()).width < first.width, "Small is smaller than Normal")
    }

    @Test fun jpgsAreSmallerThanPngsAndReallyJpegs() {
        val p = File(dir(), "p"); val j = File(dir(), "j")
        val a = PdfBoxTools.pdfToPictures(scan, listOf(0), PictureFormat.Png, PictureDetail.Normal, p)
        val b = PdfBoxTools.pdfToPictures(scan, listOf(0), PictureFormat.Jpeg, PictureDetail.Normal, j)
        val f = j.listFiles()!!.single(); assertTrue(f.name.endsWith("page 1.jpg") || f.name.endsWith("page 01.jpg"), f.name)
        val head = f.readBytes().take(3); assertEquals(listOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), head)
        assertTrue(ImageIO.read(f) != null)
        assertTrue(b.bytes < a.bytes, "on a scanned page jpg ${b.bytes} is smaller than png ${a.bytes}")
    }

    @Test fun aStoppedOrRefusedRunLeavesNoFolderAndTheSourceAlone() {
        val before = report.readBytes()
        val out = File(dir(), "stopped"); var calls = 0
        assertFailsWith<CancellationException> { PdfBoxTools.pdfToPictures(report, listOf(0, 1, 2), PictureFormat.Png, PictureDetail.Small, out, { _, _ -> calls++ }, { calls >= 1 }) }
        assertFalse(out.exists())
        val exists = dir()
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.pdfToPictures(report, listOf(0), PictureFormat.Png, PictureDetail.Small, exists) }.message!!.contains("already exists"))
        assertTrue(exists.isDirectory, "an existing folder is not removed")
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.pdfToPictures(report, emptyList(), PictureFormat.Png, PictureDetail.Small, File(dir(), "x")) }.message!!.contains("at least one page"))
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.pdfToPictures(report, listOf(99), PictureFormat.Png, PictureDetail.Small, File(dir(), "y")) }.message!!.contains("not in this file"))
        assertTrue(before.contentEquals(report.readBytes()))
    }

    @Test fun picturesBecomePagesInOrderAtTheirOwnSize() {
        val d = dir()
        val red = colourPicture(d, "a.png", 600, 300, Color.RED)
        val green = colourPicture(d, "b.jpg", 300, 600, Color.GREEN, "jpg")
        val out = File(d, "out.pdf")
        val progress = ArrayList<Pair<Int, Int>>()
        assertEquals(2, PdfBoxTools.picturesToPdf(listOf(red, green), PageFit.PictureSize, out, onProgress = { a, b -> progress += a to b }))
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        Loader.loadPDF(out).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(600 * 72f / 150f, doc.getPage(0).mediaBox.width, 0.5f); assertEquals(300 * 72f / 150f, doc.getPage(0).mediaBox.height, 0.5f)
            assertEquals(300 * 72f / 150f, doc.getPage(1).mediaBox.width, 0.5f)
        }
        Pdf.open(out).use { doc ->
            val a = doc.view.render(0, 200); val b = doc.view.render(1, 200)
            fun px(p: leaf.pdf.PageBitmap) = (p.bgra[(p.height / 2 * p.width + p.width / 2) * 4].toInt() and 255) to (p.bgra[(p.height / 2 * p.width + p.width / 2) * 4 + 1].toInt() and 255)
            assertTrue(px(a).first > 200 && px(a).second < 60, "page 1 is red: ${px(a)}"); assertTrue(px(b).first < 60 && px(b).second > 150, "page 2 is green: ${px(b)}")
        }
        assertFalse(File(out.path + ".leaf-tmp").exists())
    }

    @Test fun aJpegIsKeptAsIsNotReEncoded() {
        val d = dir(); val j = colourPicture(d, "photo.jpg", 400, 300, Color.BLUE, "jpg"); val out = File(d, "j.pdf")
        PdfBoxTools.picturesToPdf(listOf(j), PageFit.PictureSize, out)
        Loader.loadPDF(out).use { doc ->
            val res = doc.getPage(0).resources; val name = res.xObjectNames.first()
            val img = res.getXObject(name) as org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
            assertEquals("jpg", img.suffix, "stored as a JPEG stream")
            assertTrue(img.cosObject.getFilters().toString().contains("DCTDecode"))
        }
    }

    @Test fun a4AndLetterFitCentredWithTurnedPagesForWidePictures() {
        val d = dir(); val wide = colourPicture(d, "w.png", 2000, 500, Color.BLACK); val tall = colourPicture(d, "t.png", 500, 2000, Color.BLACK)
        val a4 = File(d, "a4.pdf"); PdfBoxTools.picturesToPdf(listOf(wide, tall), PageFit.A4, a4)
        Loader.loadPDF(a4).use { doc ->
            assertEquals(842f, doc.getPage(0).mediaBox.width, 0.5f); assertEquals(595f, doc.getPage(0).mediaBox.height, 0.5f)
            assertEquals(595f, doc.getPage(1).mediaBox.width, 0.5f); assertEquals(842f, doc.getPage(1).mediaBox.height, 0.5f)
        }
        Pdf.open(a4).use { doc ->
            val b = doc.view.render(1, 300)
            fun lum(x: Int, y: Int) = b.bgra[(y * b.width + x) * 4].toInt() and 255
            assertTrue(lum(b.width / 2, b.height / 2) < 40, "the picture is in the middle"); assertTrue(lum(2, 2) > 240, "and there is a white margin")
        }
        val letter = File(d, "l.pdf"); PdfBoxTools.picturesToPdf(listOf(tall), PageFit.Letter, letter)
        Loader.loadPDF(letter).use { assertEquals(612f, it.getPage(0).mediaBox.width, 0.5f); assertEquals(792f, it.getPage(0).mediaBox.height, 0.5f) }
    }

    @Test fun transparencyIsKept() {
        val d = dir(); val img = BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics(); g.color = Color(255, 0, 0, 255); g.fillRect(0, 0, 100, 200); g.dispose()
        val f = File(d, "alpha.png"); ImageIO.write(img, "png", f); val out = File(d, "alpha.pdf")
        PdfBoxTools.picturesToPdf(listOf(f), PageFit.PictureSize, out)
        Pdf.open(out).use { doc -> val b = doc.view.render(0, 200)
            val right = b.bgra[(100 * b.width + b.width - 10) * 4].toInt() and 255
            assertTrue(right > 240, "the see-through half shows the white page: $right") }
    }

    @Test fun refusalsArePlainAndNothingIsLeftBehind() {
        val d = dir(); val ok = colourPicture(d, "ok.png", 50, 50, Color.RED)
        val bad = File(d, "bad.png").also { it.writeText("not a picture") }
        val out = File(d, "o.pdf")
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.picturesToPdf(listOf(ok, bad), PageFit.A4, out) }
        assertTrue(e.message!!.contains("bad.png") && e.message!!.contains("could not read"), e.message)
        assertFalse(out.exists()); assertFalse(File(out.path + ".leaf-tmp").exists())
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.picturesToPdf(emptyList(), PageFit.A4, out) }.message!!.contains("at least one picture"))
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.picturesToPdf(listOf(File(d, "gone.png")), PageFit.A4, out) }.message!!.contains("gone.png"))
        val taken = File(d, "taken.pdf").also { it.writeText("x") }
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.picturesToPdf(listOf(ok), PageFit.A4, taken) }.message!!.contains("already exists"))
        var calls = 0
        assertFailsWith<CancellationException> { PdfBoxTools.picturesToPdf(listOf(ok, ok, ok), PageFit.A4, out, { _, _ -> calls++ }, { calls >= 1 }) }
        assertFalse(out.exists())
    }
}
