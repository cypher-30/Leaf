package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.NoteColours
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The tools of the "Add notes" panel, in the order of the design (screen 04). [built] tools work today; the rest are dimmed. */
enum class NoteTool(val label: String, val key: Char, val icon: ImageVector, val built: Boolean, val hint: String, val markup: MarkupKind? = null) {
    Highlight("Highlight", 'H', LeafIcons.Highlighter, true, "Drag across words to highlight them.", MarkupKind.Highlight),
    Underline("Underline", 'U', LeafIcons.FormatUnderlined, true, "Drag across words to underline them.", MarkupKind.Underline),
    Strike("Strike out", 'K', LeafIcons.Strikethrough, true, "Drag across words to cross them out.", MarkupKind.Strike),
    Comment("Comment", 'C', LeafIcons.ChatBubble, false, "Click the page to leave a comment."),
    Draw("Draw", 'D', LeafIcons.Draw, false, "Drag on the page to draw."),
    Shapes("Shapes", 'S', LeafIcons.Shapes, false, "Drag on the page to draw a shape."),
    TextBox("Text box", 'X', LeafIcons.TextBox, false, "Click the page and type."),
    Stamp("Stamp", 'T', LeafIcons.Stamp, false, "Click the page to place a stamp."),
}

/** A note that has been asked for but is not in the rewritten file yet. [forRevision] is the document version that will contain it. */
class PendingNote(val note: Note, val forRevision: Int)

/** The colour a tool writes with: marker colours for the highlighter, pen colours for everything else. */
fun noteColourFor(tab: DocTab, tool: NoteTool): Int = if (tool == NoteTool.Highlight) tab.markerColour else tab.penColour

fun NoteKind.label(): String = when (this) {
    NoteKind.Highlight -> "Highlight"; NoteKind.Underline -> "Underline"; NoteKind.Strike -> "Strike out"; NoteKind.Comment -> "Comment"
    NoteKind.Drawing -> "Drawing"; NoteKind.Line -> "Line"; NoteKind.Arrow -> "Arrow"; NoteKind.Rectangle -> "Rectangle"
    NoteKind.Ellipse -> "Ellipse"; NoteKind.Text -> "Text box"; NoteKind.Other -> "Note"
}

/** A document colour (0xRRGGBB) as a Compose colour. Note colours are document content, not theme (see [NoteColours]). */
fun noteColor(rgb: Int) = Color(0xFF000000L or (rgb.toLong() and 0xFFFFFF))

@Composable
private fun ToolTile(tool: NoteTool, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Leaf.colors
    val on = tool.built
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val fg = if (on) c.text else c.textDisabled
    Box(
        modifier.height(62.dp).clip(shape)
            .background(if (selected) c.accentSoft else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else if (on) c.borderInput else c.border, shape)
            .clickable(enabled = on, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected; if (!on) contentDescription = "${tool.label}, not in Leaf yet" },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Icon(tool.icon, null, Modifier.size(20.dp), tint = fg)
            Txt(tool.label, Leaf.type.caption, fg)
        }
        Txt(tool.key.toString(), Leaf.type.caption, if (on) c.textMuted else c.textDisabled, Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 6.dp))
    }
}

@Composable
private fun Swatch(rgb: Int, selected: Boolean, label: String, onClick: () -> Unit) {
    val c = Leaf.colors
    Box(
        Modifier.size(30.dp).clip(CircleShape).border(2.dp, if (selected) c.text else Color.Transparent, CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected; contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(22.dp).clip(CircleShape).background(noteColor(rgb)).border(1.dp, c.borderInput, CircleShape)) }
}

private val markerNames = listOf("Yellow", "Green", "Blue", "Pink")
private val penNames = listOf("Black", "Grey", "Green", "Blue", "Red", "Purple")

/** The right-hand "Add notes" panel (screen 04): tools, colours, and the list of notes in the document. */
@Composable
fun NotesPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    LaunchedEffect(tab, state.revision) {
        val d = tab.doc
        try {
            val all = withContext(Dispatchers.IO) { d.view.allNotes() }
            tab.noteList = all; tab.noteListError = null
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            tab.noteListError = "Leaf could not read the notes in this PDF."
        }
    }
    Column(modifier.width(340.dp).fillMaxHeight().background(c.surface).border(1.dp, c.border)) {
        Row(Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp, end = LeafSpace.s3.dp, top = LeafSpace.s4.dp, bottom = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Icon(LeafIcons.Highlighter, null, Modifier.size(22.dp), tint = c.accent)
            Txt("Add notes", Leaf.type.heading, modifier = Modifier.weight(1f))
            LeafIconButton(LeafIcons.Close, "Close notes", { state.closeNotes() })
        }
        Column(Modifier.fillMaxWidth().border(1.dp, c.border).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            NoteTool.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    row.forEach { t -> ToolTile(t, tab.noteTool == t, { state.chooseTool(t) }, Modifier.weight(1f)) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            val tool = tab.noteTool
            if (tool != null && tool.built) {
                val markers = tool == NoteTool.Highlight
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    Txt("Colour", Leaf.type.label, modifier = Modifier.padding(end = LeafSpace.s2.dp))
                    if (markers) NoteColours.markers.forEachIndexed { i, rgb -> Swatch(rgb, tab.markerColour == rgb, markerNames[i]) { tab.markerColour = rgb } }
                    else NoteColours.pens.forEachIndexed { i, rgb -> Swatch(rgb, tab.penColour == rgb, penNames[i]) { tab.penColour = rgb } }
                }
            }
            Txt(
                tool?.takeIf { it.built }?.let { it.hint + " Press Esc to stop." } ?: "Pick a tool, then mark the page. Dimmed tools are not in Leaf yet.",
                Leaf.type.caption, c.textMuted,
            )
        }
        val list = tab.noteList
        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("Notes in this document", Leaf.type.label, modifier = Modifier.weight(1f))
            if (list != null) Txt("${list.size}", Leaf.type.caption, c.textMuted)
        }
        when {
            tab.noteListError != null -> Txt(tab.noteListError!!, Leaf.type.body, c.danger, Modifier.padding(horizontal = LeafSpace.s5.dp))
            list == null -> Txt("Reading the notes...", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp))
            list.isEmpty() -> Txt("No notes yet. Pick a tool above, then mark the page.", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp))
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s1.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                items(list, key = { it.id }) { n -> NoteRow(n) { state.goToNote(n) } }
            }
        }
    }
}

@Composable
private fun NoteRow(n: NoteInfo, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, c.border, shape).clickable(role = Role.Button, onClick = onClick).padding(LeafSpace.s4.dp),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
    ) {
        Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(noteColor(n.colour)).border(1.dp, c.borderInput, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt("${n.kind.label()} · p. ${n.page + 1}", Leaf.type.caption, c.textMuted)
            if (n.text.isNotBlank()) Txt(n.text, Leaf.type.label, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
