package leaf.pdf.jvm

import leaf.pdf.FormDataFormat
import leaf.pdf.FormImportResult
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSString
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.fdf.FDFDocument
import org.apache.pdfbox.pdmodel.fdf.FDFField
import java.io.File

/** Saving the answers in a form to a small file (FDF or XFDF) and filling a form in from one, so answers can move between copies of a form (F032). */
internal object PdfFormData {
    const val NO_FORM = "This file has no form fields, so there are no answers to save or fill in."

    fun export(d: PDDocument, target: File, format: FormDataFormat) {
        val form = d.documentCatalog.acroForm
        require(form != null && form.fields.isNotEmpty()) { NO_FORM }
        form.exportFDF().use { fdf ->
            when (format) {
                FormDataFormat.Fdf -> fdf.save(target)
                FormDataFormat.Xfdf -> target.bufferedWriter(Charsets.UTF_8).use { fdf.writeXML(it) }
            }
        }
    }

    private fun valuesOf(f: FDFField): List<String> {
        return when (val v = f.cosObject.getDictionaryObject(COSName.V)) {
            null -> emptyList()
            is COSString -> listOf(v.string)
            is COSName -> listOf(v.name)
            is COSArray -> (0 until v.size()).mapNotNull { (v.getObject(it) as? COSString)?.string ?: (v.getObject(it) as? COSName)?.name }
            else -> listOf(v.toString())
        }
    }

    private fun collect(fields: List<FDFField>, prefix: String, out: MutableList<Pair<String, List<String>>>) {
        for (f in fields) {
            val name = if (prefix.isEmpty()) f.partialFieldName.orEmpty() else prefix + "." + f.partialFieldName.orEmpty()
            val kids = f.kids
            if (kids != null && kids.isNotEmpty()) collect(kids, name, out)
            if (f.cosObject.containsKey(COSName.V)) out += name to valuesOf(f)
        }
    }

    /** What an answer file holds: field names with their answers. Throws a plain refusal when the file is not an FDF or XFDF file. */
    fun read(source: File): List<Pair<String, List<String>>> {
        val fdf: FDFDocument = try {
            if (source.extension.equals("xfdf", true)) Loader.loadXFDF(source) else Loader.loadFDF(source)
        } catch (e: Exception) {
            try { if (source.extension.equals("xfdf", true)) Loader.loadFDF(source) else Loader.loadXFDF(source) }
            catch (e2: Exception) { throw IllegalArgumentException("Leaf could not read that file. Choose an answers file saved as FDF or XFDF.") }
        }
        fdf.use {
            val out = ArrayList<Pair<String, List<String>>>()
            collect(it.catalog.fdf?.fields.orEmpty(), "", out)
            return out
        }
    }

    /** Fills every field of the file that the form has, one at a time through the same rules as typing; reports what could not be used. */
    fun import(d: PDDocument, source: File): FormImportResult {
        val form = d.documentCatalog.acroForm
        require(form != null && form.fields.isNotEmpty()) { NO_FORM }
        val answers = read(source)
        require(answers.isNotEmpty()) { "That file has no answers in it." }
        var filled = 0; val missing = ArrayList<String>(); val refused = ArrayList<String>()
        for ((name, values) in answers) {
            if (form.getField(name) == null) { missing += name; continue }
            val cleaned = values.filter { it.isNotEmpty() && !it.equals("Off", true) }
            try { FormFiller.set(d, name, if (form.getField(name) is org.apache.pdfbox.pdmodel.interactive.form.PDCheckBox && values.any { it.equals("Off", true) } ) emptyList() else cleaned); filled++ }
            catch (e: IllegalArgumentException) { refused += "$name: ${e.message}" }
        }
        return FormImportResult(filled, missing, refused)
    }
}
