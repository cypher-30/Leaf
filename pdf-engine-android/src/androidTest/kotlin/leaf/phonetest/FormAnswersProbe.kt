package leaf.phonetest

import com.tom_roush.pdfbox.pdmodel.fdf.FDFDocument
import leaf.pdf.FormDataFormat
import leaf.pdf.jvm.Pdf
import org.junit.Test

/** Diagnostics: report through the test result (the phone's log is too busy to keep them). Removed when the causes are fixed. */
class FormAnswersProbe {
    private fun why(t: Throwable): String = generateSequence(t) { it.cause }.joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" } +
        " @ " + t.stackTrace.take(6).joinToString(" | ")

    @Test fun whyXfdfDoesNotLoad() {
        val out = StringBuilder()
        val dir = java.nio.file.Files.createTempDirectory("probe").toFile()
        Pdf.open(phoneTestFile("leaf-test-2-form.pdf")).use { doc ->
            val file = java.io.File(dir, "a.xfdf")
            runCatching { doc.exportFormData(file, FormDataFormat.Xfdf) }.onFailure { out.append("export: ${why(it)}\n") }
            out.append("wrote ${file.length()}: ${file.takeIf { it.exists() }?.readText()?.take(400)}\n")
            runCatching { FDFDocument.loadXFDF(file).close() }.onFailure { out.append("loadXFDF: ${why(it)}\n") }.onSuccess { out.append("loadXFDF fine\n") }
        }
        throw AssertionError(out.toString())
    }

    @Test fun whatTheRedrawnLineReadsBack() {
        val out = StringBuilder()
        val f = java.io.File.createTempFile("centred", ".pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { d ->
            val p = com.tom_roush.pdfbox.pdmodel.PDPage(); d.addPage(p)
            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(d, p).use { cs -> cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f); cs.newLineAtOffset(72f, 700f); cs.showText("Plain words"); cs.endText() }
            d.save(f)
        }
        Pdf.open(f).use { d ->
            val run = d.view.textRuns(0).single()
            val chk = d.view.checkTextEdit(0, run.id, "Zażółć gęślą")
            out.append("check ${chk.kind} ${chk.replacementFont} ${chk.message}\n")
            runCatching { d.editText(0, run.id, "Zażółć gęślą", redraw = true) }.onFailure { out.append("edit: ${why(it)}\n") }
            out.append("runs after: ${d.view.textRuns(0).map { it.text }}\n")
            out.append("pdfium text: ${d.view.text(0)}\n")
        }
        throw AssertionError(out.toString())
    }
}
