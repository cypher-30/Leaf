package leaf.pdf.jvm

import leaf.pdf.FieldKind
import leaf.pdf.FormField
import leaf.pdf.FormSpot
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.interactive.form.PDButton
import org.apache.pdfbox.pdmodel.interactive.form.PDCheckBox
import org.apache.pdfbox.pdmodel.interactive.form.PDChoice
import org.apache.pdfbox.pdmodel.interactive.form.PDComboBox
import org.apache.pdfbox.pdmodel.interactive.form.PDField
import org.apache.pdfbox.pdmodel.interactive.form.PDListBox
import org.apache.pdfbox.pdmodel.interactive.form.PDPushButton
import org.apache.pdfbox.pdmodel.interactive.form.PDRadioButton
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField
import org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField

/** The value a check box or radio widget switches on to: the one appearance state that is not Off. */
private fun PDAnnotationWidget.onState(): String? =
    appearance?.normalAppearance?.subDictionary?.keys?.map { it.name }?.firstOrNull { it != "Off" }

/** Reads the fill-in fields of a document (push buttons and signature boxes left out), or with [signatures] only the certificate signature boxes. */
internal object FormReader {
    fun read(d: PDDocument, signatures: Boolean = false): List<FormField> {
        val form = d.documentCatalog.acroForm ?: return emptyList()
        val out = ArrayList<FormField>()
        for (f in form.fieldTree) {
            if (f !is PDTerminalField || f is PDPushButton || (f is PDSignatureField) != signatures) continue
            val spots = f.widgets.mapNotNull { w ->
                val page = w.page?.let { p -> d.pages.indexOf(p) }?.takeIf { it >= 0 } ?: return@mapNotNull null
                val r = w.rectangle ?: return@mapNotNull null
                val frame = PageFrame(d.getPage(page))
                FormSpot(page, frame.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), if (f is PDButton) w.onState() else null)
            }
            if (spots.isEmpty()) continue
            val kind = when (f) {
                is PDCheckBox -> FieldKind.Check
                is PDRadioButton -> FieldKind.Radio
                is PDComboBox -> FieldKind.Dropdown
                is PDListBox -> FieldKind.List
                is PDTextField -> FieldKind.Text
                is PDSignatureField -> FieldKind.Signature
                else -> continue
            }
            val values: List<String> = when (f) {
                is PDCheckBox -> if (f.isChecked) listOf(f.onValue) else emptyList()
                is PDRadioButton -> f.value.takeIf { it.isNotEmpty() && it != "Off" }?.let { listOf(it) } ?: emptyList()
                is PDChoice -> f.value.filter { it.isNotEmpty() }
                is PDSignatureField -> f.signature?.let { s -> listOf(s.name?.takeIf { it.isNotBlank() } ?: "Signed") } ?: emptyList()
                else -> f.valueAsString.takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
            }
            val options = (f as? PDChoice)?.let { c -> c.optionsDisplayValues.ifEmpty { c.options } }
                ?: if (f is PDRadioButton) f.onValues.toList() else emptyList()
            out += FormField(
                name = f.fullyQualifiedName, label = f.alternateFieldName?.takeIf { it.isNotBlank() } ?: f.partialName ?: f.fullyQualifiedName,
                kind = kind, values = values, options = options,
                multiline = (f as? PDTextField)?.isMultiline == true, multiSelect = (f as? PDChoice)?.isMultiSelect == true,
                readOnly = f.isReadOnly, required = f.isRequired, spots = spots,
            )
        }
        return out
    }
}

/** Fills in one field inside an edit, so it is one undo step. Refusals are plain words and leave the document untouched. */
internal object FormFiller {
    private class Refusal(message: String) : IllegalArgumentException(message)

    private fun fieldOf(form: PDAcroForm?, name: String): PDField =
        form?.getField(name) ?: throw Refusal("That form field is not in the document any more.")

    /** Checks [values] against a scratch copy of nothing: only the cheap rules that need no document (used before an edit is queued). */
    fun check(name: String, values: List<String>) {
        if (values.any { c -> c.codePoints().anyMatch { it == 0 } }) throw Refusal("That text contains a character a form cannot hold.")
    }

    fun set(d: PDDocument, name: String, values: List<String>) {
        val f = fieldOf(d.documentCatalog.acroForm, name)
        if (f.isReadOnly) throw Refusal("This field is locked by the form's author, so it cannot be changed.")
        try {
            when (f) {
                is PDCheckBox -> if (values.isEmpty()) f.unCheck() else f.check()
                is PDRadioButton -> if (values.isEmpty()) f.setValue("Off") else {
                    if (values[0] !in f.onValues) throw Refusal("\"${values[0]}\" is not one of this group's choices.")
                    f.value = values[0]
                }
                is PDComboBox -> if (values.isEmpty()) f.setValue(emptyList<String>()) else f.setValue(values[0])
                is PDListBox -> f.value = if (f.isMultiSelect) values else values.take(1)
                is PDTextField -> {
                    val text = values.firstOrNull() ?: ""
                    if (f.maxLen > 0 && text.length > f.maxLen) throw Refusal("This field takes at most ${f.maxLen} characters.")
                    f.value = if (f.isMultiline) text else text.replace(Regex("\\s*\\n\\s*"), " ")
                }
                else -> throw Refusal("Leaf cannot fill in this kind of field yet.")
            }
        } catch (e: Refusal) {
            throw e
        } catch (e: IllegalArgumentException) {
            throw Refusal("This field's font cannot draw one of those characters. Letters used in English and other Latin-alphabet languages work.")
        }
    }
}
