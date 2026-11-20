import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.util.Matrix
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** F042: finds sideways and upside-down pages, by the direction of the text and, for scans, by Tesseract's orientation model. */
class PageOrientationTest {
    private val lines = listOf(
        "The annual report describes the work of the year in plain words.", "Every section starts with a short summary of what changed.",
        "The numbers in the tables were checked twice by two people.", "Questions about this report can be sent to the office.",
        "Thank you to everyone who helped to make this year a good one.", "The next report will be written at the end of next year.",
    )

    /** Writes the lines turned by [angle] degrees (counter-clockwise, PDF style) about the middle of an A4 page. */
    private fun textPage(d: PDDocument, angle: Int, rotate: Int = 0) {
        val p = PDPage(PDRectangle.A4); p.rotation = rotate; d.addPage(p)
        PDPageContentStream(d, p).use { cs ->
            cs.transform(Matrix.getRotateInstance(Math.toRadians(angle.toDouble()), 297f, 421f))
            cs.beginText(); cs.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 12f)
            cs.newLineAtOffset(-200f, 60f)
            for (l in lines) { cs.showText(l); cs.newLineAtOffset(0f, -18f) }
            cs.endText()
        }
    }

    /** A page that is only a picture of [img]. */
    private fun scanPage(d: PDDocument, img: java.awt.image.BufferedImage) {
        val p = PDPage(PDRectangle(img.width * 72f / 150f, img.height * 72f / 150f)); d.addPage(p)
        PDPageContentStream(d, p).use { it.drawImage(LosslessFactory.createFromImage(d, img), 0f, 0f, p.mediaBox.width, p.mediaBox.height) }
    }

    private fun turned(img: java.awt.image.BufferedImage, clockwise: Int): java.awt.image.BufferedImage {
        val swap = clockwise % 180 != 0
        val out = java.awt.image.BufferedImage(if (swap) img.height else img.width, if (swap) img.width else img.height, java.awt.image.BufferedImage.TYPE_BYTE_GRAY)
        out.createGraphics().apply {
            translate(out.width / 2.0, out.height / 2.0); rotate(Math.toRadians(clockwise.toDouble())); translate(-img.width / 2.0, -img.height / 2.0)
            drawImage(img, 0, 0, null); dispose()
        }
        return out
    }

    @Test fun findsTurnedTextPagesAndScans() {
        PdfBoxTools.dataDir = File(System.getProperty("java.io.tmpdir"), "leaf-test-orient").also { it.mkdirs() }
        val f = File.createTempFile("orient", ".pdf").also { it.deleteOnExit() }
        val scan = Loader.loadPDF(File("../testdata/leaf-test-1-report.pdf")).use { PDFRenderer(it).renderImageWithDPI(1, 150f, ImageType.GRAY) }
        PDDocument().use { d ->
            textPage(d, 0)          // 0: upright
            textPage(d, 90)         // 1: letters run upward, so a quarter turn clockwise reads them
            textPage(d, 180)        // 2: upside down
            textPage(d, 0, 90)      // 3: upright content on a page shown turned clockwise: turn it back (270)
            textPage(d, 90, 90)     // 4: upward-running letters that the page's own clockwise turn already puts right
            scanPage(d, scan)                // 5: upright scan
            scanPage(d, turned(scan, 90))    // 6: scan turned clockwise: needs 270
            scanPage(d, turned(scan, 180))   // 7: upside-down scan
            d.save(f)
        }
        Pdf.open(f).use { doc ->
            val found = doc.sidewaysPages().associate { it.page to it.degrees }
            assertEquals(mapOf(1 to 90, 2 to 180, 3 to 270, 6 to 270, 7 to 180), found)
        }
    }
}
