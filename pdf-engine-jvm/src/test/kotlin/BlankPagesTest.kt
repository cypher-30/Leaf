import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.awt.Color
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class BlankPagesTest {
    /** Page kinds: "text" has a line of writing, "empty" has nothing, "speck" has one tiny dot, "box" has a drawn rectangle, "grey" is a tinted sheet with nothing on it. */
    private fun make(vararg kinds: String): File {
        val f = File.createTempFile("blank-pages-", ".pdf").also { it.deleteOnExit() }
        PDDocument().use { d ->
            for (k in kinds) {
                val p = PDPage(); d.addPage(p)
                PDPageContentStream(d, p).use { s ->
                    when (k) {
                        "text" -> { s.beginText(); s.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 24f); s.newLineAtOffset(72f, 700f); s.showText("Some words on the page"); s.endText() }
                        "speck" -> { s.setNonStrokingColor(Color.BLACK); s.addRect(300f, 400f, 1f, 1f); s.fill() }
                        "box" -> { s.setNonStrokingColor(Color.BLACK); s.addRect(100f, 300f, 200f, 100f); s.fill() }
                        "grey" -> { s.setNonStrokingColor(Color(235, 235, 225)); s.addRect(0f, 0f, 612f, 792f); s.fill() }
                    }
                }
            }
            d.save(f)
        }
        return f
    }

    @Test fun findsOnlyThePagesWithNothingOnThem() {
        Pdf.open(make("text", "empty", "box", "empty", "text")).use { d -> assertEquals(listOf(1, 3), d.blankPages()) }
    }

    @Test fun aLoneSpeckAndATintedSheetCountAsBlank() {
        Pdf.open(make("speck", "grey", "text")).use { d -> assertEquals(listOf(0, 1), d.blankPages()) }
    }

    @Test fun noBlankPagesGivesAnEmptyList() {
        Pdf.open(make("text", "box")).use { d -> assertEquals(emptyList(), d.blankPages()) }
    }

    @Test fun progressIsReportedForEveryPage() {
        val seen = ArrayList<Pair<Int, Int>>()
        Pdf.open(make("text", "empty", "text")).use { d -> d.blankPages { done, total -> seen += done to total } }
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), seen)
    }
}
