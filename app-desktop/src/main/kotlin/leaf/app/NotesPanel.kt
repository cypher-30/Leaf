package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.NoteColours
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import leaf.pdf.ShapeKind
import leaf.pdf.thicknessName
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
    Comment("Comment", 'C', LeafIcons.ChatBubble, true, "Click the page where the comment belongs."),
    Draw("Draw", 'D', LeafIcons.Draw, true, "Drag on the page to draw. Strokes are saved when you pause."),
    Shapes("Shapes", 'S', LeafIcons.Shapes, true, "Drag on the page to draw a shape."),
    TextBox("Text box", 'X', LeafIcons.TextBox, true, "Click or drag on the page, then type. Click outside the box when you are done."),
    Stamp("Stamp", 'T', LeafIcons.Stamp, true, "Opens the Stamps panel."),
}

/** Which notes the list shows. */
enum class NoteFilter(val label: String) {
    All("All"), Highlights("Highlights"), Comments("Comments"), Drawings("Drawings"), Text("Text");
    fun matches(k: NoteKind) = when (this) {
        All -> true
        Highlights -> k == NoteKind.Highlight || k == NoteKind.Underline || k == NoteKind.Strike
        Comments -> k == NoteKind.Comment
        Drawings -> k == NoteKind.Drawing || k == NoteKind.Line || k == NoteKind.Arrow || k == NoteKind.Rectangle || k == NoteKind.Ellipse
        Text -> k == NoteKind.Text
    }
}

/** The comment box on a page: a new one at [at] (page fractions), or the existing [note]. */
class CommentEdit(val page: Int, val at: leaf.pdf.PagePoint?, val note: NoteInfo?)

/** The text box being typed: a new one at [rect] (page fractions), or the existing [note]. */
class TextEdit(val page: Int, val rect: PageRect, val note: NoteInfo?)

/** One pen stroke not yet written into the file (see [DocTab.inkBuffer]). */
class InkStroke(val page: Int, val colour: Int, val widthPt: Float, val points: List<leaf.pdf.PagePoint>)

/** A note that has been asked for but is not in the rewritten file yet. [forRevision] is the document version that will contain it. */
class PendingNote(val note: Note, val forRevision: Int)

/** The colour a tool writes with: marker colours for the highlighter, pen colours for everything else. */
fun noteColourFor(tab: DocTab, tool: NoteTool): Int = if (tool == NoteTool.Highlight) tab.markerColour else tab.penColour

fun NoteKind.label(): String = when (this) {
    NoteKind.Highlight -> "Highlight"; NoteKind.Underline -> "Underline"; NoteKind.Strike -> "Strike out"; NoteKind.Comment -> "Comment"
    NoteKind.Drawing -> "Drawing"; NoteKind.Line -> "Line"; NoteKind.Arrow -> "Arrow"; NoteKind.Rectangle -> "Rectangle"
    NoteKind.Ellipse -> "Ellipse"; NoteKind.Text -> "Text box"; NoteKind.Picture -> "Signature or picture"; NoteKind.Other -> "Note"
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
        modifier.height(54.dp).clip(shape)
            .background(if (selected) c.accentSoft else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else if (on) c.borderInput else c.border, shape)
            .focusVisible().clickable(enabled = on, role = Role.RadioButton, onClick = onClick)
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
            .focusVisible().clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected; contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(22.dp).clip(CircleShape).background(noteColor(rgb)).border(1.dp, c.borderInput, CircleShape)) }
}

private val markerNames = listOf("Yellow", "Green", "Blue", "Pink")
private val penNames = listOf("Black", "Grey", "Green", "Blue", "Red", "Purple")

/** The right-hand "Add notes" panel (screen 04): tools, colours, and the list of notes in the document. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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
    ToolPanelFrame(LeafIcons.Highlighter, "Add notes", "Close notes", { state.closeNotes() }, modifier, onHide = { state.hidePanel() }) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
    // The tools and colours scroll when the window is short, so the list of notes always keeps some room.
    val controlsMax = maxHeight * 0.8f
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().heightIn(max = controlsMax).border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            NoteTool.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    row.forEach { t -> ToolTile(t, tab.noteTool == t, { state.chooseTool(t) }, Modifier.weight(1f)) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            val tool = tab.noteTool
            if (tool == NoteTool.Shapes) {
                Txt("Shape", Leaf.type.label)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    ShapeChoices.forEach { (kind, icon, name) -> ShapeTile(name, icon, tab.shapeKind == kind, { tab.shapeKind = kind }, Modifier.weight(1f)) }
                }
                if (tab.shapeKind == ShapeKind.Rectangle || tab.shapeKind == ShapeKind.Ellipse) {
                    LeafCheckbox(tab.fillShape, { tab.fillShape = it }, "Fill the shape")
                    Txt("Light colour inside the outline.", Leaf.type.caption, c.textMuted)
                }
            }
            if (tool == NoteTool.TextBox) {
                Txt("Text size", Leaf.type.label)
                LeafSegmented(listOf("Small", "Medium", "Large"), TextSizes.indexOf(tab.textSize).coerceAtLeast(1), { tab.textSize = TextSizes[it] })
            }
            val pickedText = tab.noteList?.firstOrNull { it.id == tab.selectedNote && it.kind == NoteKind.Text }
            if (pickedText != null && tool == null) {
                Txt("Picked text box", Leaf.type.label)
                val nearest = TextSizes.indices.minByOrNull { kotlin.math.abs(TextSizes[it] - pickedText.sizePt) } ?: 1
                LeafSegmented(listOf("Small", "Medium", "Large"), nearest, { state.styleTextBox(pickedText, TextSizes[it], null) })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    Txt("Colour", Leaf.type.label, modifier = Modifier.padding(end = LeafSpace.s2.dp))
                    NoteColours.pens.forEachIndexed { i, rgb -> Swatch(rgb, pickedText.colour == rgb, penNames[i]) { state.styleTextBox(pickedText, null, rgb) } }
                }
                val idle = state.busy == null
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Turn left", { state.turnTextBox(pickedText, false) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateLeft, enabled = idle)
                    LeafButton("Turn right", { state.turnTextBox(pickedText, true) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateRight, enabled = idle)
                }
                Txt(
                    if (pickedText.turn == 0) "Drag the box to move it, drag a corner to make it wider or narrower, or click it to change the words. The box grows downwards when the words need more room."
                    else "This box is turned ${turnWords(pickedText.turn)}. Drag it to move it, drag a corner to resize it, or click it to change the words (you type them the right way up). Turn it back with the buttons above.",
                    Leaf.type.caption, c.textMuted,
                )
            }
            if (tool == NoteTool.Draw || tool == NoteTool.Shapes) ThicknessControl(tab)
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
            if (tool == NoteTool.Shapes) Txt("Hold Shift for a straight line or a perfect square or circle.", Leaf.type.caption, c.textMuted)
        }
        val list = tab.noteList
        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("Notes in this document", Leaf.type.label, modifier = Modifier.weight(1f))
            if (list != null) Txt("${list.size}", Leaf.type.caption, c.textMuted)
        }
        if (list != null && list.isNotEmpty()) {
            // Only kinds that are there get a chip, so the row never offers an empty list.
            val kinds = NoteFilter.entries.filter { f -> f == NoteFilter.All || list.any { f.matches(it.kind) } }
            if (kinds.size > 2) FlowRow(Modifier.padding(horizontal = LeafSpace.s5.dp).padding(bottom = LeafSpace.s3.dp), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                kinds.forEach { f -> FilterChip(f.label, tab.noteFilter == f) { tab.noteFilter = f } }
            }
            LeafButton("Make part of the page...", { state.openFlatten(notes = true, forms = false) }, Modifier.padding(horizontal = LeafSpace.s4.dp).padding(bottom = LeafSpace.s3.dp), kind = ButtonKind.Quiet, icon = LeafIcons.Stamp, enabled = state.busy == null)
        }
        when {
            tab.noteListError != null -> Txt(tab.noteListError!!, Leaf.type.body, c.danger, Modifier.padding(horizontal = LeafSpace.s5.dp))
            list == null -> Txt("Reading the notes...", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp))
            list.isEmpty() -> Txt("No notes yet. Pick a tool above, then mark the page.", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp))
            else -> {
                val shown = list.filter { tab.noteFilter.matches(it.kind) }
                if (shown.isEmpty()) Txt("There are no ${tab.noteFilter.label.lowercase()} in this document.", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s1.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    items(shown, key = { it.id }) { n ->
                        NoteRow(n, selected = tab.selectedNote == n.id, busy = state.busy != null,
                            onClick = { tab.selectedNote = n.id; state.goToNote(n) }, onCopy = { state.copyNoteText(n) }, onDelete = { state.deleteNote(n) })
                    }
                }
            }
        }
    }
    }
    }
}

/** Small, medium and large text in points. */
val TextSizes = listOf(10f, 14f, 20f)

private val ShapeChoices = listOf(
    Triple(ShapeKind.Line, LeafIcons.LineShape, "Line"), Triple(ShapeKind.Arrow, LeafIcons.ArrowShape, "Arrow"),
    Triple(ShapeKind.Rectangle, LeafIcons.RectangleShape, "Rectangle"), Triple(ShapeKind.Ellipse, LeafIcons.EllipseShape, "Ellipse"),
)

@Composable
private fun ShapeTile(name: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        modifier.height(56.dp).clip(shape).background(if (selected) c.accentSoft else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.borderInput, shape)
            .focusVisible().clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = c.text)
        Txt(name, Leaf.type.caption)
    }
}

/** The thickness slider with a live line beside it (design screen 39). */
@Composable
private fun ThicknessControl(tab: DocTab) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Txt("Line thickness", Leaf.type.label, modifier = Modifier.weight(1f))
            Txt("${thicknessName(tab.penWidth)} \u00B7 ${tab.penWidth.toInt()} pt", Leaf.type.caption, c.textMuted)
        }
        LeafSlider(tab.penWidth, { tab.penWidth = it }, 1f..10f, "Line thickness")
        Box(Modifier.fillMaxWidth().height(14.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(tab.penWidth.dp).clip(RoundedCornerShape(50)).background(noteColor(tab.penColour)))
        }
        Row(Modifier.fillMaxWidth()) {
            Txt("Thin", Leaf.type.caption, c.textMuted, Modifier.weight(1f))
            Txt("Thick", Leaf.type.caption, c.textMuted)
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Box(
        Modifier.clip(shape).background(if (selected) c.accentSoft else Color.Transparent).border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.borderInput, shape)
            .focusVisible().clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected }.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp),
    ) { Txt(label, Leaf.type.caption) }
}

/** One note in the list. The chosen one also shows Copy and Delete; Delete is a single click because Undo takes it back. */
@Composable
private fun NoteRow(n: NoteInfo, selected: Boolean, busy: Boolean, onClick: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) c.accentSoft else Color.Transparent).border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.border, shape)
            .focusVisible().clickable(role = Role.Button, onClick = onClick).padding(LeafSpace.s4.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(noteColor(n.colour)).border(1.dp, c.borderInput, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt("${n.kind.label()} · p. ${n.page + 1}", Leaf.type.caption, c.textMuted)
                if (n.text.isNotBlank()) Txt(n.text, Leaf.type.label, maxLines = if (selected) 12 else 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            if (n.text.isNotBlank()) LeafButton(if (copied) "Copied" else "Copy text", { onCopy(); copied = true }, kind = ButtonKind.Quiet, icon = LeafIcons.ContentCopy)
            LeafButton("Delete", onDelete, kind = ButtonKind.Quiet, icon = LeafIcons.Delete, enabled = !busy)
        }
    }
}

/** How a turned text box is described: a quarter turn right, upside down, or a quarter turn left. */
internal fun turnWords(turn: Int): String = when (turn) { 90 -> "a quarter turn to the right"; 180 -> "upside down"; 270 -> "a quarter turn to the left"; else -> "the right way up" }
