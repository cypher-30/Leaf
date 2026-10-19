import leaf.pdf.PageBitmap
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Renders the committed test PDFs (made-up content, see testdata/README.md). Tests run from the module folder. */
class FormAndColourTest {
    private fun testFile(name: String) = File("../testdata/$name").also { require(it.exists()) { "missing ${it.absolutePath}" } }

    private fun PageBitmap.rgb(x: Int, y: Int): Triple<Int, Int, Int> {
        val i = (y * width + x) * 4
        return Triple(bgra[i].toInt() and 0xFF, bgra[i + 1].toInt() and 0xFF, bgra[i + 2].toInt() and 0xFF)
    }

    /** The header bar is #2F7A4A. Red and blue swapped would read (74,122,47), which this rejects. */
    @Test fun pageBytesAreRedGreenBlue() {
        Pdf.open(testFile("leaf-test-1-report.pdf")).use { doc ->
            val bmp = doc.view.render(0, 600)
            val (r, g, b) = bmp.rgb(bmp.width / 2, 4)
            assertTrue(kotlin.math.abs(r - 0x2F) < 12 && kotlin.math.abs(g - 0x7A) < 12 && kotlin.math.abs(b - 0x4A) < 12, "header colour was ($r,$g,$b)")
        }
    }

    /** "full_name" is pre-filled with a value; its dark text must be drawn inside the widget rectangle. */
    @Test fun formFieldValueIsDrawn() {
        val file = testFile("leaf-test-2-form.pdf")
        val (rect, pageW, pageH) = Loader.loadPDF(file).use { d ->
            val f = d.documentCatalog.acroForm.getField("full_name") as PDTextField
            assertEquals("Amina Wanjiru", f.value)
            val r = f.widgets[0].rectangle
            Triple(listOf(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), d.getPage(0).mediaBox.width, d.getPage(0).mediaBox.height)
        }
        Pdf.open(file).use { doc ->
            val bmp = doc.view.render(0, 900)
            val s = bmp.width / pageW
            val x0 = (rect[0] * s).toInt() + 3; val x1 = (rect[2] * s).toInt() - 3
            val y0 = ((pageH - rect[3]) * s).toInt() + 3; val y1 = ((pageH - rect[1]) * s).toInt() - 3
            var ink = 0
            for (y in y0..y1) for (x in x0..x1) {
                val (r, g, b) = bmp.rgb(x, y)
                if (r + g + b < 3 * 90) ink++
            }
            assertTrue(ink > 30, "expected dark text inside the full_name field, found $ink dark pixels")
        }
    }
}
