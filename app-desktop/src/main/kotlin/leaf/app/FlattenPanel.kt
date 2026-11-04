package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.pdf.FlattenResult
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

/** "3 notes and 2 form fields are now part of the page." in plain words. */
internal fun flattenedSentence(r: FlattenResult): String {
    val parts = listOfNotNull(r.notes.takeIf { it > 0 }?.let { plural(it, "note", "notes") }, r.formFields.takeIf { it > 0 }?.let { plural(it, "form field", "form fields") })
    return if (parts.isEmpty()) "Nothing was changed." else parts.joinToString(" and ") + (if (parts.size == 1 && (r.notes == 1 || r.formFields == 1)) " is" else " are") + " now part of the page."
}

/** The right-hand "Make part of the page" panel (flatten): say what will happen, then draw notes and form answers into the pages. */
@Composable
fun FlattenPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadFlatten(tab) }
    val found = tab.flattenFound
    val busy = state.busy != null
    ToolPanelFrame(LeafIcons.Stamp, "Make part of the page", "Close the make part of the page panel", { state.closeFlatten() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Notes and form answers sit on top of the page, so they can be moved, changed or deleted. This draws them into the page itself.", Leaf.type.caption, c.textMuted)
            Txt("On the page they look the same, but nobody can move, change or delete them any more, and form answers can no longer be typed into.", Leaf.type.body)
            tab.flattenResult?.let { r ->
                LeafBanner("Done", flattenedSentence(r) + " Undo with Ctrl+Z, or use Save to keep this in the file.", BannerKind.Info, Modifier.fillMaxWidth())
                if (r.notesLeft > 0) LeafBanner(
                    "${plural(r.notesLeft, "note", "notes")} left as ${if (r.notesLeft == 1) "it was" else "they were"}",
                    "A note without a picture of its own, or one that has to stay upright when a page is turned, cannot be drawn into the page without looking different.", BannerKind.Warning, Modifier.fillMaxWidth(),
                )
            }
            when {
                tab.flattenError != null -> Txt(tab.flattenError!!, Leaf.type.body, c.danger)
                found == null -> Txt("Looking through the file...", Leaf.type.body, c.textMuted)
                found.notes == 0 && found.formFields == 0 && found.notesLeft == 0 -> Txt("There are no notes or form fields in this file, so there is nothing to make part of the page.", Leaf.type.body)
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        LeafCheckbox(tab.flattenNotes && found.notes > 0, { tab.flattenNotes = it }, if (found.notes > 0) "Notes (${found.notes})" else "Notes: none that can be drawn in", enabled = found.notes > 0 && !busy)
                        Txt("Highlights, drawings, shapes, text boxes and pictures you added. A comment keeps only its small icon: the words inside it are removed.", Leaf.type.caption, c.textMuted, Modifier.padding(start = 28.dp))
                        if (found.notesLeft > 0) Txt("${plural(found.notesLeft, "note", "notes")} cannot be drawn in and will stay as ${if (found.notesLeft == 1) "a note" else "notes"}.", Leaf.type.caption, c.warning, Modifier.padding(start = 28.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        LeafCheckbox(tab.flattenForms && found.formFields > 0, { tab.flattenForms = it }, if (found.formFields > 0) "Form answers (${found.formFields} fields)" else "Form answers: no form here", enabled = found.formFields > 0 && !busy)
                        Txt("What is typed or ticked in the form. The form stops being a form.", Leaf.type.caption, c.textMuted, Modifier.padding(start = 28.dp))
                    }
                    LeafButton("Make part of the page", { state.applyFlatten() }, kind = ButtonKind.Primary, icon = LeafIcons.Stamp, enabled = state.flattenCanRun(tab) && !busy)
                    Txt(
                        when {
                            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                            !state.flattenCanRun(tab) -> "Tick at least one kind that was found."
                            else -> "This changes the open file. Nothing is saved until you press Save or Save a copy, and you can undo it."
                        }, Leaf.type.caption, c.textMuted,
                    )
                }
            }
        }
    }
}
