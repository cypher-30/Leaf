import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.MixOptions
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.mixOrder
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MergeMixTest {
    private fun make(prefix: String, n: Int): File {
        val f = File.createTempFile("mix-$prefix-", ".pdf").also { it.deleteOnExit() }
        PDDocument().use { d ->
            for (i in 1..n) {
                val p = PDPage(); d.addPage(p)
                PDPageContentStream(d, p).use { s ->
                    s.beginText(); s.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 24f); s.newLineAtOffset(72f, 700f); s.showText("$prefix$i"); s.endText()
                }
            }
            d.save(f)
        }
        return f
    }
    private fun order(target: File): List<String> = Pdf.open(target).use { d -> (0 until d.view.pageCount).map { d.view.text(it).trim() } }
    private fun run(a: File, b: File, mix: MixOptions, na: Int, nb: Int): List<String> {
        val target = File.createTempFile("mixed", ".pdf").also { it.deleteOnExit() }
        PdfBoxTools.merge(listOf(MergeInput(a, (0 until na).toList()), MergeInput(b, (0 until nb).toList())), MergeOptions(mix = mix), target)
        return order(target)
    }

    @Test fun orderMathIsPlain() {
        assertEquals(listOf(0, 3, 1, 4, 2, 5), mixOrder(3, 3, MixOptions()))
        assertEquals(listOf(0, 5, 1, 4, 2, 3), mixOrder(3, 3, MixOptions(reverseSecond = true)))
        assertEquals(listOf(0, 1, 3, 4, 2, 5), mixOrder(3, 3, MixOptions(takeEach = 2)))
        assertEquals(listOf(0, 3, 1, 4, 2), mixOrder(3, 2, MixOptions()), "the longer file's leftovers go last")
    }

    @Test fun fronts_and_backs_interleave() {
        val a = make("F", 3); val b = make("B", 3)
        assertEquals(listOf("F1", "B1", "F2", "B2", "F3", "B3"), run(a, b, MixOptions(), 3, 3))
    }

    @Test fun backs_scanned_last_page_first_are_put_right() {
        val a = make("F", 3); val b = make("B", 3)
        assertEquals(listOf("F1", "B3", "F2", "B2", "F3", "B1"), run(a, b, MixOptions(reverseSecond = true), 3, 3))
    }

    @Test fun uneven_files_keep_every_page() {
        val a = make("F", 3); val b = make("B", 2)
        assertEquals(listOf("F1", "B1", "F2", "B2", "F3"), run(a, b, MixOptions(), 3, 2))
    }

    @Test fun needs_exactly_two_files() {
        val a = make("F", 1)
        val target = File.createTempFile("mix-one-", ".pdf").also { it.deleteOnExit() }
        val err = assertFailsWith<IllegalArgumentException> { PdfBoxTools.merge(listOf(MergeInput(a, listOf(0))), MergeOptions(mix = MixOptions()), target) }
        assertEquals(true, err.message!!.contains("two files"))
    }
}
