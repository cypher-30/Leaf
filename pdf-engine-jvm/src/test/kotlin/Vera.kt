import org.verapdf.gf.foundry.VeraGreenfieldFoundryProvider
import org.verapdf.pdfa.Foundries
import org.verapdf.pdfa.flavours.PDFAFlavour
import org.verapdf.pdfa.results.TestAssertion
import java.io.File

/** veraPDF (test only, never shipped): checks a file against PDF/UA-1 or a PDF/A level and lists the rules it breaks. */
object Vera {
    init { VeraGreenfieldFoundryProvider.initialise() }

    class Report(val compliant: Boolean, val failures: List<String>) {
        /** "clause-test: message (n times)", one line per broken rule. */
        override fun toString() = if (compliant) "compliant" else failures.joinToString("\n")
    }

    fun check(file: File, flavour: PDFAFlavour): Report =
        Foundries.defaultInstance().createParser(file.inputStream(), flavour).use { parser ->
            val v = Foundries.defaultInstance().createValidator(flavour, false)
            val r = v.validate(parser)
            val failed = r.testAssertions.filter { it.status == TestAssertion.Status.FAILED }
            val lines = failed.groupBy { "${it.ruleId.clause}-${it.ruleId.testNumber}: ${it.message}" }.map { (k, l) -> "$k (${l.size} times)" }.sorted()
            Report(r.isCompliant, lines)
        }

    fun ua(file: File) = check(file, PDFAFlavour.PDFUA_1)
}
