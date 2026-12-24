package leaf.phone

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.FieldKind
import leaf.pdf.FormField
import leaf.pdf.NoteColours
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.TextEditKind
import leaf.pdf.TextRun
import leaf.pdf.summaryLabel
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** What a tap on the page opened: a form field to fill, a note to read or change, or a line of text to edit. */
class TapState(private val app: PhoneApp, private val file: OpenFile) {
    var field by mutableStateOf<FormField?>(null)
    var note by mutableStateOf<NoteInfo?>(null)
    var run by mutableStateOf<TextRun?>(null)

    private var fieldsVersion = -1
    private var fields: List<FormField> = emptyList()

    private var notesVersion = -1
    private val notes = HashMap<Int, List<NoteInfo>>()

    private suspend fun <T> read(f: () -> T): T? = withContext(Dispatchers.IO) { runCatching(f).getOrNull() }

    /** The form field under page point ([x], [y]) of [page], with a little room for fingers. */
    suspend fun fieldAt(page: Int, x: Float, y: Float): FormField? {
        if (fieldsVersion != file.revision) { fields = read { file.doc.view.formFields() } ?: emptyList(); fieldsVersion = file.revision }
        val s = FINGER
        return fields.firstOrNull { f -> !f.readOnly && f.kind != FieldKind.Signature && f.spots.any { it.page == page && x in (it.bounds.left - s)..(it.bounds.right + s) && y in (it.bounds.top - s)..(it.bounds.bottom + s) } }
    }

    /** Which field, and which of its boxes, is under the point, also one that is only for signing or reading: for moving it. */
    suspend fun fieldSpotAt(page: Int, x: Float, y: Float): Pair<FormField, Int>? {
        val all = read { file.doc.view.formFields() } ?: return null
        for (f in all) f.spots.forEachIndexed { i, s -> if (s.page == page && x in s.bounds.left..s.bounds.right && y in s.bounds.top..s.bounds.bottom) return f to i }
        return null
    }

    /** The note under the point: the smallest one, so a comment on top of a highlight is the one found. */
    suspend fun noteAt(page: Int, x: Float, y: Float): NoteInfo? {
        val s = FINGER
        if (notesVersion != file.revision) { notes.clear(); notesVersion = file.revision }
        val list = notes[page] ?: (read { file.doc.view.notes(page) } ?: return null).also { notes[page] = it }
        return list.filter { n -> x in (n.bounds.left - s)..(n.bounds.right + s) && y in (n.bounds.top - s)..(n.bounds.bottom + s) }
            .minByOrNull { (it.bounds.right - it.bounds.left) * (it.bounds.bottom - it.bounds.top) }
    }

    /** The line of text under the point, for Edit text. */
    suspend fun runAt(page: Int, x: Float, y: Float): TextRun? {
        val list = read { file.doc.view.textRuns(page) } ?: return null
        val s = FINGER / 2
        return list.firstOrNull { r -> x in (r.rect.left - s)..(r.rect.right + s) && y in (r.rect.top - s)..(r.rect.bottom + s) }
    }

    companion object { const val FINGER = 0.015f }
}

/** Filling one form field: typing, ticking, or choosing. Saved as one step that Undo takes back. */
@Composable
fun FieldDialog(app: PhoneApp, taps: TapState) {
    val f = taps.field ?: return
    val c = Leaf.colors
    val title = f.label.ifBlank { f.name }
    var text by remember(f) { mutableStateOf(f.values.firstOrNull() ?: "") }
    var chosen by remember(f) { mutableStateOf(f.values.toSet()) }
    var problem by remember(f) { mutableStateOf<String?>(null) }
    val close = { taps.field = null }
    fun apply(values: List<String>) {
        val p = app.file?.doc?.formValueProblem(f.name, values)
        if (p != null) { problem = p; return }
        taps.field = null
        app.edit("Filling in $title", { it.setFormValue(f.name, values) })
    }
    LeafDialog(title, close, content = {
        if (f.required) Txt("This field must be filled in.", Leaf.type.caption, c.textMuted)
        when (f.kind) {
            FieldKind.Text -> Field(text, { text = it; problem = null }, "Type here", lines = if (f.multiline) 4 else 1, error = problem != null, onDone = { apply(listOf(text)) })
            FieldKind.Check -> {
                val on = f.spots.firstNotNullOfOrNull { it.choice } ?: "Yes"
                Segmented(listOf(true to "Ticked", false to "Not ticked"), on in chosen, { chosen = if (it) setOf(on) else emptySet() })
            }
            FieldKind.Radio, FieldKind.Dropdown, FieldKind.List -> {
                val options = if (f.kind == FieldKind.Radio) f.spots.mapNotNull { it.choice }.distinct() else f.options
                Column(Modifier.heightIn(max = (LeafSpace.s10 * 8).dp).verticalScroll(rememberScrollState())) {
                    for (o in options) {
                        val on = o in chosen
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp)
                                .clickable(role = if (f.multiSelect) Role.Checkbox else Role.RadioButton) {
                                    chosen = if (f.multiSelect) (if (on) chosen - o else chosen + o) else setOf(o); problem = null
                                }
                                .semantics { selected = on }.padding(horizontal = LeafSpace.s2.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
                        ) {
                            if (on) LeafIcon(LeafIcons.Check, c.accent) else androidx.compose.foundation.layout.Spacer(Modifier.padding(LeafSpace.s3.dp))
                            Txt(o, Leaf.type.body, maxLines = 2)
                        }
                    }
                }
                if (f.multiSelect) Txt("You can choose more than one.", Leaf.type.caption, c.textMuted)
            }
            FieldKind.Signature -> Txt("Signature boxes are signed with Sign with a certificate.", Leaf.type.body)
        }
        problem?.let { Txt(it, Leaf.type.caption, c.danger) }
    }) {
        LeafButton("Cancel", close)
        if (f.kind != FieldKind.Text && chosen.isNotEmpty() && f.kind != FieldKind.Check) LeafButton("Clear", { apply(emptyList()) })
        LeafButton("Done", { apply(if (f.kind == FieldKind.Text) listOf(text).filter { it.isNotEmpty() } else chosen.toList()) }, primary = true)
    }
}

/** A note that was tapped: what it is and says, with Change words (comments and text boxes) and Delete. */
@Composable
fun NoteDialog(app: PhoneApp, taps: TapState, editing: Boolean, move: MoveState) {
    val n = taps.note ?: return
    val c = Leaf.colors
    val wordy = n.kind == NoteKind.Comment || n.kind == NoteKind.Text
    var text by remember(n) { mutableStateOf(n.text) }
    var changing by remember(n) { mutableStateOf(false) }
    val close = { taps.note = null }
    LeafDialog(n.kind.summaryLabel() + " on page ${n.page + 1}", close, content = {
        if (changing) Field(text, { text = it }, "Words", lines = 4)
        else if (n.text.isNotBlank()) Column(Modifier.heightIn(max = (LeafSpace.s10 * 6).dp).verticalScroll(rememberScrollState())) { Txt(n.text, Leaf.type.body) }
        else Txt("This ${n.kind.summaryLabel().lowercase()} has no words.", Leaf.type.body, c.textMuted)
        if (editing && !changing && n.kind == NoteKind.Text) {
            val sizes = listOf(10f to "Small", 14f to "Medium", 20f to "Large")
            Segmented(sizes, sizes.minByOrNull { kotlin.math.abs(it.first - n.sizePt) }!!.first, { s -> taps.note = null; app.edit("Changing the size", { it.styleTextBox(n.id, s, null) }) })
            ColourRow(NoteColours.pens, n.colour) { rgb -> taps.note = null; app.edit("Changing the colour", { it.styleTextBox(n.id, null, rgb) }) }
        }
        if (!editing && !changing) Txt("To change or remove notes, tap the pencil first.", Leaf.type.caption, c.textMuted)
    }) {
        if (changing) {
            LeafButton("Cancel", { changing = false; text = n.text })
            LeafButton("Save words", { taps.note = null; app.edit("Changing the words", { it.updateNoteText(n.id, text.trim()) }) }, primary = true, enabled = text.isNotBlank() && text.trim() != n.text)
        } else {
            if (editing) LeafButton("Delete", { taps.note = null; app.edit("Removing the ${n.kind.summaryLabel().lowercase()}", { it.deleteNote(n.id) }) }, danger = true)
            if (editing && n.kind == NoteKind.Text) LeafButton("Move or resize", { taps.note = null; move.start(n) })
            if (editing && wordy) LeafButton("Change words", { changing = true })
            LeafButton("Close", close, primary = true)
        }
    }
}

/** Changing one line of the page's own text. Leaf checks first whether the file's font has the letters; if not, it offers to draw the line again. */
@Composable
fun TextRunDialog(app: PhoneApp, taps: TapState) {
    val r = taps.run ?: return
    val c = Leaf.colors
    var text by remember(r) { mutableStateOf(r.text) }
    var check by remember(r) { mutableStateOf<leaf.pdf.TextEditCheck?>(null) }
    val close = { taps.run = null }
    LaunchedEffect(text) {
        check = if (text == r.text || text.isBlank()) null
        else withContext(Dispatchers.IO) { runCatching { app.file?.doc?.view?.checkTextEdit(r.page, r.id, text) }.getOrNull() }
    }
    LeafDialog("Edit text", close, content = {
        if (!r.editable) Txt(r.why ?: "Leaf cannot change this text.", Leaf.type.body)
        else {
            Field(text, { text = it }, "The words on the page")
            Txt("In ${r.fontName}, ${r.fontSize.toInt()} point.", Leaf.type.caption, c.textMuted)
            check?.let { k ->
                val colour = when (k.kind) { TextEditKind.SameFont -> c.textMuted; TextEditKind.Redraw -> c.warning; TextEditKind.Impossible -> c.danger }
                Txt(k.message, Leaf.type.caption, colour)
            }
        }
    }) {
        LeafButton("Cancel", close)
        if (r.editable) {
            val k = check
            val redraw = k?.kind == TextEditKind.Redraw
            LeafButton(if (redraw) "Draw the line again" else "Change", {
                taps.run = null
                app.edit("Changing the text", { it.editText(r.page, r.id, text, redraw) })
            }, primary = true, enabled = text.isNotBlank() && text != r.text && k != null && k.kind != TextEditKind.Impossible)
        }
    }
}
