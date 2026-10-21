import leaf.app.AppState
import leaf.pdf.PageFit
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.RangeResult
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Convert page's behaviour: choosing files, pages, naming, running and what it never touches. */
class ConvertUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir(): File = Files.createTempDirectory("leaf-convert-ui").toFile().also { it.deleteOnExit() }
    private fun copy(name: String = "My report.pdf"): File = File(dir(), name).also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun picture(dir: File, name: String, colour: Color = Color.RED): File {
        val img = BufferedImage(120, 80, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.color = colour; g.fillRect(0, 0, 120, 80); g.dispose()
        return File(dir, name).also { ImageIO.write(img, name.substringAfterLast('.').replace("jpeg", "jpg"), it) }
    }

    @BeforeTest fun noOthers() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-convert-data").toFile() }

    @Test fun startsWithTheShownTabAndCountsPages() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.openConvert(); idle(s)
        assertEquals(f, s.convertSource?.file); assertEquals(11, s.convertSource?.pages); assertEquals(0, s.convertMode)
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun pageRangeIsCheckedInPlainWords() {
        val s = AppState(); s.openConvert(); s.setConvertSource(copy(), wait = true)
        assertEquals(11, (s.convertPages() as RangeResult.Pages).pages.size)
        s.convertRange = "2-4, 9"; assertEquals(listOf(1, 2, 3, 8), (s.convertPages() as RangeResult.Pages).pages)
        s.convertRange = "40"; assertTrue((s.convertPages() as RangeResult.Problem).message.contains("only 11 pages"))
        s.convertRange = "3-1"; assertTrue((s.convertPages() as RangeResult.Problem).message.contains("backwards"))
    }

    @Test fun badFilesGetPlainMessages() {
        val s = AppState(); s.openConvert(); assertNull(s.picturesFolder())
        s.setConvertSource(File("nope.txt")); assertEquals("That is not a PDF", s.message?.title)
        val junk = File.createTempFile("junk", ".pdf").also { it.writeText("x"); it.deleteOnExit() }
        s.setConvertSource(junk, wait = true); assertTrue(s.message!!.body.contains("damaged")); assertNull(s.convertSource)
    }

    @Test fun savingPagesMakesANewFolderNextToTheOriginalAndNeverReusesOne() {
        val f = copy(); val before = f.readBytes(); val s = AppState(); s.openConvert(); s.setConvertSource(f, wait = true)
        s.convertRange = "1-2"; s.pictureDetail = PictureDetail.Small
        val folder = s.picturesFolder()!!; assertEquals(File(f.parentFile, "My report (pictures)"), folder)
        s.pagesToPictures(wait = true)
        val d = s.picturesDone; assertNotNull(d); assertEquals(2, d.result.files); assertEquals(listOf("My report page 01.png", "My report page 02.png"), folder.list()!!.sorted())
        assertNull(s.convertProgress); assertTrue(before.contentEquals(f.readBytes()), "the original is untouched")
        assertEquals("My report (pictures) 2", s.picturesFolder()!!.name)
        s.pictureFormat = PictureFormat.Jpeg; s.convertRange = "5"; s.pagesToPictures(wait = true)
        assertEquals(listOf("My report page 05.jpg"), File(f.parentFile, "My report (pictures) 2").list()!!.toList())
    }

    @Test fun aBadRangeStartsNothing() {
        val s = AppState(); s.openConvert(); s.setConvertSource(copy(), wait = true); s.convertRange = "99"
        s.pagesToPictures(wait = true); assertNull(s.picturesDone); assertNull(s.convertProgress)
    }

    @Test fun picturesAreAddedOrderedAndRemoved() {
        val d = dir(); val a = picture(d, "a.png"); val b = picture(d, "b.jpg"); val c = picture(d, "c.png")
        val txt = File(d, "notes.txt").also { it.writeText("hi") }
        val s = AppState(); s.openConvert(); s.chooseConvertMode(1)
        s.addPictures(listOf(a, b, c, txt))
        assertEquals(listOf("a.png", "b.jpg", "c.png"), s.convertPictures.map { it.name }); assertEquals("Some files were left out", s.message?.title)
        s.addPictures(listOf(a)); assertEquals(3, s.convertPictures.size, "the same picture is not added twice"); assertNull(s.message)
        s.movePicture(2, 0); assertEquals(listOf("c.png", "a.png", "b.jpg"), s.convertPictures.map { it.name })
        s.movePicture(0, -1); s.movePicture(5, 0); assertEquals(3, s.convertPictures.size)
        s.removePicture(1); assertEquals(listOf("c.png", "b.jpg"), s.convertPictures.map { it.name })
    }

    @Test fun picturesBecomeAPdfNextToTheFirstOneAndTheOrderHolds() {
        val d = dir(); val a = picture(d, "holiday.png", Color.RED); val b = picture(d, "second.jpg", Color.GREEN)
        val s = AppState(); s.openConvert(); s.chooseConvertMode(1); s.addPictures(listOf(a, b)); s.movePicture(1, 0)
        val target = s.picturesPdfTarget()!!; assertEquals(File(d, "second.pdf"), target)
        s.pageFit = PageFit.Letter; s.picturesToPdf(wait = true)
        val done = s.pdfFromPicturesDone; assertNotNull(done); assertEquals(2, done.pages); assertTrue(target.isFile); assertNull(s.convertProgress)
        assertEquals("second 2.pdf", s.picturesPdfTarget()!!.name, "the name is taken now")
        assertEquals(2, leaf.pdf.jvm.PdfBoxTools.pageCount(target)); assertTrue(a.isFile && b.isFile)
    }

    @Test fun aBrokenPictureGivesAPlainErrorAndNoFile() {
        val d = dir(); val bad = File(d, "broken.png").also { it.writeText("nope") }
        val s = AppState(); s.openConvert(); s.chooseConvertMode(1); s.addPictures(listOf(bad)); val target = s.picturesPdfTarget()!!
        s.picturesToPdf(wait = true)
        assertEquals("Could not make the PDF", s.message?.title); assertTrue(s.message!!.body.contains("broken.png")); assertFalse(target.exists()); assertNull(s.convertProgress)
    }

    @Test fun switchingToolsAndModesClosesAndClears() {
        val s = AppState(); s.openConvert(); s.chooseConvertMode(1); s.addPictures(emptyList())
        s.openOcr(); assertFalse(s.convertOpen); s.openConvert(); assertFalse(s.ocrOpen); s.openCompress(); assertFalse(s.convertOpen); s.openSplit(); assertFalse(s.compressOpen)
        s.openConvert(); s.closeConvert(); assertFalse(s.convertOpen)
    }
}
