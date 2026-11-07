import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PageImagesTest {
    @BeforeTest fun dataFolder() { PdfBoxTools.dataDir = java.nio.file.Files.createTempDirectory("leaf-images-data").toFile() }

    private fun jpeg(w: Int, h: Int, fill: Color): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply { color = fill; fillRect(0, 0, w, h); color = Color.WHITE; fillOval(w / 4, h / 4, w / 2, h / 2); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
    }
    private fun png(w: Int, h: Int, fill: Color): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        img.createGraphics().apply { color = fill; fillRect(0, 0, w, h); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
    private fun bytes(build: (PDDocument) -> Unit): ByteArray = ByteArrayOutputStream().also { out -> PDDocument().use { build(it); it.save(out) } }.toByteArray()
    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.003f

    /** One page with two pictures: a wide red one at the top and a tall blue one below. */
    private fun twoPictures(): ByteArray = bytes { d ->
        val page = PDPage(PDRectangle.LETTER); d.addPage(page)
        val a = PDImageXObject.createFromByteArray(d, jpeg(400, 200, Color.RED), "a")
        val b = PDImageXObject.createFromByteArray(d, jpeg(100, 300, Color.BLUE), "b")
        PDPageContentStream(d, page).use { c -> c.drawImage(a, 72f, 600f, 200f, 100f); c.drawImage(b, 72f, 300f, 100f, 300f) }
    }

    /** One picture shared by two pages (the same image object), each page with its own resources. */
    private fun sharedPicture(): ByteArray = bytes { d ->
        val img = PDImageXObject.createFromByteArray(d, jpeg(300, 200, Color.RED), "shared")
        repeat(2) { val p = PDPage(PDRectangle.LETTER); d.addPage(p); PDPageContentStream(d, p).use { c -> c.drawImage(img, 72f, 500f, 300f, 200f) } }
    }

    /** Two pages whose resources are inherited from the page tree (the pages have none of their own), as some writers make them. */
    private fun inheritedResources(): ByteArray = bytes { d ->
        val img = PDImageXObject.createFromByteArray(d, jpeg(300, 200, Color.RED), "inh")
        val pages = List(2) { PDPage(PDRectangle.LETTER).also { p -> d.addPage(p); PDPageContentStream(d, p).use { c -> c.drawImage(img, 72f, 500f, 300f, 200f) } } }
        val res = pages[0].cosObject.getDictionaryObject(COSName.RESOURCES)
        d.pages.cosObject.setItem(COSName.RESOURCES, res)
        pages.forEach { it.cosObject.removeItem(COSName.RESOURCES) }
    }

    /** A picture inside a form the page draws as one piece. */
    private fun pictureInAForm(): ByteArray = bytes { d ->
        val page = PDPage(PDRectangle.LETTER); d.addPage(page)
        val img = PDImageXObject.createFromByteArray(d, jpeg(300, 200, Color.GREEN), "f")
        val form = org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(d); form.bBox = PDRectangle(0f, 0f, 300f, 200f); form.resources = org.apache.pdfbox.pdmodel.PDResources()
        PDPageContentStream(d, form, form.stream.createOutputStream()).use { c -> c.drawImage(img, 0f, 0f, 300f, 200f) }
        PDPageContentStream(d, page).use { c -> c.saveGraphicsState(); c.transform(org.apache.pdfbox.util.Matrix.getTranslateInstance(72f, 400f)); c.drawForm(form); c.restoreGraphicsState() }
    }

    private fun saved(doc: leaf.pdf.PdfDocument): ByteArray { val f = File.createTempFile("leaf-img", ".pdf"); f.deleteOnExit(); doc.saveCopy(f); return f.readBytes() }

    @Test fun listsTheReportsPictureAndSavesTheOriginalJpeg() {
        Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { doc ->
            val all = (0 until doc.view.pageCount).flatMap { doc.pageImages(it) }
            assertTrue(all.isNotEmpty(), "the report has a picture")
            val jpg = all.first { it.format == "JPEG" }
            assertNotNull(jpg.rect); assertTrue(jpg.pixelsWide > 10 && jpg.pixelsHigh > 10)
            val out = doc.extractImage(jpg.page, jpg.id)
            assertEquals("jpg", out.extension)
            assertTrue(out.bytes[0] == 0xFF.toByte() && out.bytes[1] == 0xD8.toByte())
            val read = ImageIO.read(ByteArrayInputStream(out.bytes)); assertEquals(jpg.pixelsWide, read.width); assertEquals(jpg.pixelsHigh, read.height)
        }
    }

    @Test fun twoPicturesAreListedWithTheirBoxes() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            val l = doc.pageImages(0)
            assertEquals(2, l.size)
            val a = l[0]; val b = l[1]
            // page is 612 x 792; the wide one is 200 x 100 at (72, 600): from the top 92..192
            assertTrue(near(a.rect.left, 72f / 612f) && near(a.rect.right, 272f / 612f) && near(a.rect.top, 92f / 792f) && near(a.rect.bottom, 192f / 792f), "${a.rect.left},${a.rect.top},${a.rect.right},${a.rect.bottom}")
            assertTrue(b.rect.top >= a.rect.bottom - 0.001f, "the tall one sits below the wide one")
            assertEquals(400, a.pixelsWide); assertEquals(null, a.cannotEdit)
        }
    }

    @Test fun swappingKeepsTheBoxAndFitsTheNewPictureWithoutSquashingIt() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            val before = doc.pageImages(0)
            doc.replaceImage(0, before[0].id, png(100, 100, Color.GREEN)) // a square into a 2:1 box
            val after = doc.pageImages(0)
            assertEquals(2, after.size)
            val a = after[0]
            assertTrue(near(a.rect.left, before[0].rect.left) && near(a.rect.right, before[0].rect.right) && near(a.rect.top, before[0].rect.top) && near(a.rect.bottom, before[0].rect.bottom), "the box did not move")
            assertTrue(kotlin.math.abs(a.pixelsWide.toFloat() / a.pixelsHigh - 2f) < 0.05f, "the new picture sits on a 2:1 canvas: ${a.pixelsWide}x${a.pixelsHigh}")
            // the other picture is untouched
            assertEquals(100, after[1].pixelsWide)
            // the middle of the box now shows green (the square), the edges stay see-through over white paper
            val bmp = doc.view.render(0, 612)
            fun px(fx: Float, fy: Float): List<Int> { val o = ((fy * bmp.height).toInt() * bmp.width + (fx * bmp.width).toInt()) * 4; return (0..2).map { bmp.bgra[o + it].toInt() and 255 } }
            val mid = px((a.rect.left + a.rect.right) / 2, (a.rect.top + a.rect.bottom) / 2)
            assertTrue(mid[1] > 100 && mid[0] < 100, "the middle is green but was $mid")
            val edge = px(a.rect.left + 0.01f, (a.rect.top + a.rect.bottom) / 2)
            assertTrue(edge.all { it > 230 }, "the side of the box shows paper but was $edge")
            doc.undo(); assertEquals(400, doc.pageImages(0)[0].pixelsWide, "Undo brings the old picture back")
        }
    }

    @Test fun aJpegThatAlreadyHasTheBoxShapeKeepsItsOwnBytes() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            val id = doc.pageImages(0)[0].id
            val photo = jpeg(800, 400, Color.ORANGE)
            doc.replaceImage(0, id, photo)
            val out = doc.extractImage(0, doc.pageImages(0)[0].id)
            assertEquals("jpg", out.extension); assertTrue(out.bytes.contentEquals(photo), "the file's own JPEG bytes are kept, not re-encoded")
        }
    }

    @Test fun aBigPhotoWithTheBoxsShapeIsScaledDownAndStaysAJpeg() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            doc.replaceImage(0, doc.pageImages(0)[0].id, jpeg(3600, 1800, Color.ORANGE))
            val now = doc.pageImages(0)[0]
            assertEquals("JPEG", now.format)
            assertTrue(now.pixelsWide in 2000..2400 && now.pixelsHigh in 1000..1200, "${now.pixelsWide}x${now.pixelsHigh}")
            assertEquals("jpg", doc.extractImage(0, now.id).extension)
        }
    }

    @Test fun takingOffOnePictureLeavesTheOther() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            val l = doc.pageImages(0)
            doc.deleteImage(0, l[0].id)
            val after = doc.pageImages(0)
            assertEquals(1, after.size); assertEquals(100, after[0].pixelsWide)
            doc.undo(); assertEquals(2, doc.pageImages(0).size)
        }
    }

    @Test fun aPictureSharedByTwoPagesChangesOnlyOnTheChosenPage() {
        Pdf.open("p.pdf", sharedPicture()).use { doc ->
            val original = doc.extractImage(1, doc.pageImages(1)[0].id).bytes
            doc.replaceImage(0, doc.pageImages(0)[0].id, png(60, 40, Color.GREEN))
            assertTrue(doc.extractImage(1, doc.pageImages(1)[0].id).bytes.contentEquals(original), "page 2 still has the old picture")
            assertEquals("png", doc.extractImage(0, doc.pageImages(0)[0].id).extension)
            doc.deleteImage(0, doc.pageImages(0)[0].id)
            assertTrue(doc.pageImages(0).isEmpty()); assertEquals(1, doc.pageImages(1).size, "page 2 keeps it when page 1 takes it off")
        }
    }

    @Test fun picturesWhosePageResourcesAreInheritedAreChangedOnlyOnThatPage() {
        val b = inheritedResources()
        Pdf.open("p.pdf", b).use { doc ->
            assertEquals(1, doc.pageImages(0).size); assertEquals(1, doc.pageImages(1).size)
            doc.replaceImage(0, doc.pageImages(0)[0].id, png(300, 200, Color.GREEN))
            assertEquals("jpg", doc.extractImage(1, doc.pageImages(1)[0].id).extension, "page 2 is unchanged")
            assertEquals("png", doc.extractImage(0, doc.pageImages(0)[0].id).extension)
            doc.deleteImage(1, doc.pageImages(1)[0].id)
            assertEquals(1, doc.pageImages(0).size, "page 1 keeps its new picture")
            assertTrue(doc.pageImages(1).isEmpty())
        }
    }

    @Test fun aPictureInsideAFormIsListedAndSavedButNotSwappedOrTakenOff() {
        Pdf.open("p.pdf", pictureInAForm()).use { doc ->
            val l = doc.pageImages(0)
            assertEquals(1, l.size)
            assertNotNull(l[0].cannotEdit); assertTrue(l[0].cannotEdit!!.contains("Leaf can save it"))
            assertTrue(near(l[0].rect.left, 72f / 612f) && near(l[0].rect.right, 372f / 612f), "the box follows the form's own placement: ${l[0].rect.left}..${l[0].rect.right}")
            assertEquals("jpg", doc.extractImage(0, l[0].id).extension)
            assertFailsWith<IllegalArgumentException> { doc.replaceImage(0, l[0].id, png(10, 10, Color.RED)) }
            assertFailsWith<IllegalArgumentException> { doc.deleteImage(0, l[0].id) }
            assertFalse(doc.canUndo, "a refused change is not a step")
        }
    }

    @Test fun aFileThatIsNotAPictureAndAMissingPictureAreRefusedInPlainWords() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            val id = doc.pageImages(0)[0].id
            val e = assertFailsWith<IllegalArgumentException> { doc.replaceImage(0, id, "hello".toByteArray()) }
            assertTrue(e.message!!.contains("cannot read that picture"), e.message)
            val g = assertFailsWith<IllegalArgumentException> { doc.deleteImage(0, "d9999") }
            assertTrue(g.message!!.contains("not on the page any more"))
            assertFalse(doc.canUndo)
        }
    }

    @Test fun theWordsInAScannedPageCanBeReadFromItsPicture() {
        Pdf.open(File("../testdata/leaf-test-3-scan.pdf")).use { doc ->
            val img = doc.pageImages(0).single()
            val pic = doc.extractImage(0, img.id)
            val said = PdfBoxTools.readPictureText(pic.bytes, listOf("eng"))
            assertTrue(said.length > 40, "words were read: $said")
            assertTrue(said.contains("Hosepipes") || said.contains("Greenway") || said.contains("beetroot") || said.split(" ").size > 12, said)
        }
    }

    @Test fun anEditedFileStillSavesAsAWholeDocument() {
        Pdf.open("p.pdf", twoPictures()).use { doc ->
            doc.replaceImage(0, doc.pageImages(0)[0].id, png(100, 50, Color.GREEN))
            val again = Pdf.open("q.pdf", saved(doc))
            again.use { assertEquals(2, it.pageImages(0).size) }
        }
    }
}
