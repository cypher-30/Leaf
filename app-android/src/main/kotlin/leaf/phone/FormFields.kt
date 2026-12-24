package leaf.phone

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
import leaf.pdf.FieldKind
import leaf.pdf.FieldSpec
import leaf.pdf.FormField
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf

private fun FieldKind.word() = when (this) {
    FieldKind.Text -> "Text"; FieldKind.Check -> "Tick box"; FieldKind.Radio -> "Choose one"; FieldKind.Dropdown -> "Choice list"
    FieldKind.List -> "List"; FieldKind.Signature -> "Signature"
}

/**
 * Building a form on the phone (F030, F031): the fields the file has, page by page, each with a delete button; Find fields, which looks
 * for lines and boxes meant to be filled in and offers them with ticks; and Add by hand, which goes back to the page with the Form field
 * tool (tap where it goes, or tap a field that is there to move it). Every change is one undo step.
 */
@Composable
fun FormFieldsPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit, addByHand: () -> Unit) {
    val c = Leaf.colors
    var fields by remember { mutableStateOf<List<FormField>?>(null) }
    var found by remember { mutableStateOf<List<FieldSpec>?>(null) }
    var looking by remember { mutableStateOf(false) }
    var ticked by remember { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(file.revision) { fields = withContext(Dispatchers.IO) { runCatching { file.doc.view.formFields() }.getOrDefault(emptyList()) } }
    fun find() {
        looking = true; found = null
        app.scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { file.doc.detectFormFields() }.getOrDefault(emptyList()) }
            found = r; ticked = r.indices.toSet(); looking = false
        }
    }
    ToolPage("Form fields", onBack = onClose) {
        Hint("Fields are the boxes people fill in. Each change here is one undo step; Save keeps them. To move a field or change its size, tap Add a field by hand, then tap the field.")
        LeafButton("Add a field by hand", addByHand, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.Add, enabled = app.busy == null)
        LeafButton(if (looking) "Looking at every page…" else "Find fields to add", { find() }, Modifier.fillMaxWidth(), icon = LeafIcons.Search, enabled = !looking && app.busy == null)
        found?.let { f ->
            SectionTitle("Found")
            if (f.isEmpty()) Txt("Leaf found nothing new that looks meant to be filled in (lines, underscores or empty squares).", Leaf.type.body, c.textMuted)
            else {
                Hint("Leaf looked for lines, underscores and empty squares. Untick any it got wrong.")
                ListGroup(f.indices.toList()) { i ->
                    val s = f[i]
                    TickRow("${s.kind.word()} on page ${s.page + 1}", s.name, i in ticked, { on -> ticked = if (on) ticked + i else ticked - i })
                }
                LeafButton(if (ticked.size == 1) "Add 1 field" else "Add ${ticked.size} fields", {
                    val add = ticked.sorted().map { f[it] }
                    app.edit("Adding the fields", { it.addFormFields(add) }, after = { found = null; app.toast = "${add.size} ${if (add.size == 1) "field" else "fields"} added. Undo takes them off." })
                }, Modifier.fillMaxWidth(), primary = true, enabled = ticked.isNotEmpty() && app.busy == null)
            }
        }
        SectionTitle("In this file")
        val l = fields
        when {
            l == null -> Txt("Reading the fields…", Leaf.type.body, c.textMuted)
            l.isEmpty() -> Txt("No fields yet.", Leaf.type.body, c.textMuted)
            else -> ListGroup(l.sortedBy { it.spots.firstOrNull()?.page ?: Int.MAX_VALUE }) { f ->
                val page = f.spots.firstOrNull()?.page?.let { "page ${it + 1}" } ?: "not shown on a page"
                ListRow(f.name, "${f.kind.word()}, $page${if (f.required) ", must be filled in" else ""}", end = {
                    IconBtn(LeafIcons.Delete, "Delete the field ${f.name}", {
                        app.edit("Deleting the field", { it.deleteFormField(f.name) }, after = { app.toast = "Field ${f.name} deleted. Undo brings it back." })
                    }, enabled = app.busy == null && !f.readOnly)
                })
            }
        }
    }
}
