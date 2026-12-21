package leaf.phone

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.FormDataFormat
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import java.io.File

/**
 * Form answers on their own (F032): save every answer of the open form to a small FDF or XFDF file, or fill the form in from one (for
 * example the same answers into a new copy of the form). Filling in is one step Undo takes back. Same engine as Windows.
 */
@Composable
fun FormAnswersPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    var fields by remember { mutableStateOf<Int?>(null) }
    var format by remember { mutableStateOf(FormDataFormat.Xfdf) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(file.revision) { fields = withContext(Dispatchers.IO) { runCatching { file.doc.view.formFields().size }.getOrDefault(0) } }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching { val f = File(app.files.runFolder(), "answers.${format.extension}"); file.doc.exportFormData(f, format); app.files.copyOut(f, uri) }.exceptionOrNull()
            }
            app.toast = if (err == null) "Answers saved." else err.message ?: "Leaf could not save the answers there. Choose another place."
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            val src = withContext(Dispatchers.IO) { runCatching { app.files.copyIn(uri) }.getOrNull() }
            if (src == null) { app.toast = "Leaf could not read that file."; return@launch }
            var r: leaf.pdf.FormImportResult? = null
            app.edit("Filling in the form", { r = it.importFormData(src) }, after = {
                val x = r ?: return@edit
                report = buildString {
                    append(if (x.filled == 1) "1 answer filled in." else "${x.filled} answers filled in.")
                    if (x.missing.isNotEmpty()) append(" Not in this form: ${x.missing.take(8).joinToString()}${if (x.missing.size > 8) "…" else ""}.")
                    if (x.refused.isNotEmpty()) append(" Could not be used: ${x.refused.take(8).joinToString()}${if (x.refused.size > 8) "…" else ""}.")
                    append(" Undo takes it back; Save keeps it.")
                }
            })
        }
    }
    ToolPage("Form answers", onBack = onClose) {
        val n = fields
        when {
            n == null -> Txt("Looking for form fields…", Leaf.type.body, c.textMuted)
            n == 0 -> {
                Txt("This file has no form to fill in.", Leaf.type.heading)
                Hint("Form answers files work with PDFs that have boxes to type in, tick or choose from.")
            }
            else -> {
                Hint("A form's answers can live in a small file of their own: to keep them, send them, or put them into another copy of the same form.")
                SectionTitle("Save the answers")
                ChoiceList(listOf(
                    Triple(FormDataFormat.Xfdf, "XFDF", "Plain text most PDF apps read. The usual choice."),
                    Triple(FormDataFormat.Fdf, "FDF", "The older kind, for programs that ask for it."),
                ), format, { format = it })
                LeafButton("Save the answers…", { saveAs.launch(PhoneFiles.suggested(file.name, "answers", format.extension)) }, Modifier.fillMaxWidth(), icon = LeafIcons.Download)
                SectionTitle("Fill in from a file")
                LeafButton("Choose an answers file…", { pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), icon = LeafIcons.FolderOpen, enabled = app.busy == null)
                report?.let { Txt(it, Leaf.type.body) }
            }
        }
    }
}
