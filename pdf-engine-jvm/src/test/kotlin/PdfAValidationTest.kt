import leaf.pdf.jvm.PdfBoxTools
import org.verapdf.pdfa.flavours.PDFAFlavour
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** F058: Leaf's archive copies (Ghostscript's PDF/A mode) checked by veraPDF for PDF/A-1b, 2b and 3b. */
class PdfAValidationTest {
    private val samples = listOf("leaf-test-1-report.pdf", "leaf-test-3-scan.pdf", "leaf-test-2-form.pdf")
    private val flavours = mapOf(1 to PDFAFlavour.PDFA_1_B, 2 to PDFAFlavour.PDFA_2_B, 3 to PDFAFlavour.PDFA_3_B)

    @Test fun archiveCopiesPassVeraPdf() {
        val dir = createTempDirectoryCompat()
        val problems = ArrayList<String>()
        for (s in samples) for ((part, flavour) in flavours) {
            val out = File(dir, "${s.removeSuffix(".pdf")}-a$part.pdf")
            PdfBoxTools.makePdfA(File("../testdata/$s"), out, part)
            val r = Vera.check(out, flavour)
            println("$s PDF/A-${part}b: ${if (r.compliant) "compliant" else "\n$r"}")
            if (!r.compliant) problems += "$s PDF/A-${part}b:\n$r"
        }
        dir.deleteRecursively()
        assertTrue(problems.isEmpty(), problems.joinToString("\n\n"))
    }

    private fun createTempDirectoryCompat(): File = java.nio.file.Files.createTempDirectory("leaf-pdfa-vera").toFile()
}
