package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.FieldKind
import leaf.pdf.FormField
import leaf.pdf.FormSpot
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The words shown for a field: its tooltip if the form has one, else its name made readable ("full_name" becomes "Full name"). */
fun FormField.shownName(): String {
    val raw = label.substringAfterLast('.').trimEnd('*', ' ', ':')
    return if (raw.any { it == '_' || it == '-' } || raw.all { it.isLowerCase() || it.isDigit() })
        raw.replace('_', ' ').replace('-', ' ').trim().replaceFirstChar { it.uppercase() } else raw
}

/** What is filled in, in words: "Empty", "Ticked", the text, or the chosen choices. */
fun FormField.summary(): String = when (kind) {
    FieldKind.Check -> if (values.isEmpty()) "Not ticked" else "Ticked"
    FieldKind.Signature -> if (values.isEmpty()) "Not signed yet: click to sign with a certificate" else "Signed by ${values.first()}"
    else -> if (values.isEmpty()) "Empty" else values.joinToString(", ")
}

/** A text field being typed: field [name], the [spot] (index into its places) the box is over. */
class FormEdit(val name: String, val spot: Int)

/** A change that is being written into the file; drawn over the page until the new picture arrives (so a typed word does not vanish). */
class PendingField(val name: String, val values: List<String>, val forRevision: Int)

/** Fields in reading order: page, then top to bottom, then left to right. Used by Tab and Shift+Tab. */
fun orderedFields(fields: List<FormField>): List<FormField> =
    fields.filter { !it.readOnly }.sortedWith(compareBy({ it.spots.first().page }, { (it.spots.first().bounds.top * 100).toInt() / 2 }, { it.spots.first().bounds.left }))

// ---------------------------------------------------------------------------------------------------------------------------------
// The panel
// ---------------------------------------------------------------------------------------------------------------------------------

@Composable
fun FormPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadForm(tab) }
    val fields = tab.formFields
    val pickers = LocalPickers.current
    ToolPanelFrame(LeafIcons.Edit, "Fill in form", "Close the form panel", { state.closeForm() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxWidth().border(1.dp, c.border).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            LeafCheckbox(tab.showFields, { tab.showFields = it }, "Show where to fill in")
            LeafButton("Add your signature...", { state.openSign() }, kind = ButtonKind.Quiet, icon = LeafIcons.Signature)
            if (fields != null && fields.isNotEmpty()) LeafButton("Make answers part of the page...", { state.openFlatten(notes = false, forms = true) }, kind = ButtonKind.Quiet, icon = LeafIcons.Stamp, enabled = state.busy == null)
            if (fields != null && fields.isNotEmpty()) {
                val idle = state.busy == null
                LeafButton("Save the answers to a file...", { pickers?.file("Save the answers", save = true, suggested = (tab.file?.nameWithoutExtension ?: "Form") + " answers.xfdf")?.let { state.saveFormAnswers(it) } }, kind = ButtonKind.Quiet, icon = LeafIcons.Download, enabled = idle && pickers != null)
                LeafButton("Fill in from a file...", { pickers?.file("Choose an answers file (FDF or XFDF)", save = false)?.let { state.fillFormFrom(it) } }, kind = ButtonKind.Quiet, icon = LeafIcons.Edit, enabled = idle && pickers != null)
                tab.formDataNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            }
            Txt("Tints every field on the page so you can see where to type. The tint is never saved in your file.", Leaf.type.caption, c.textMuted)
            if (fields != null && fields.isNotEmpty()) {
                val empty = fields.count { it.required && it.values.isEmpty() && !it.readOnly }
                Txt(if (empty == 0) "Every required field is filled in." else if (empty == 1) "1 required field is still empty." else "$empty required fields are still empty.", Leaf.type.label, if (empty == 0) c.success else c.warning)
            }
            val boxes = tab.signatureBoxes.orEmpty()
            if (boxes.isNotEmpty()) {
                val open = boxes.filter { it.values.isEmpty() }
                Txt(
                    when {
                        open.isEmpty() -> "Every signature box is signed."
                        open.size == 1 -> "This form has a box for a certificate signature (a digital ID). Click it on the page, or:"
                        else -> "This form has ${open.size} boxes for certificate signatures (digital IDs). Click one on the page, or:"
                    }, Leaf.type.caption, c.textMuted,
                )
                if (open.isNotEmpty()) LeafButton("Sign with a certificate...", { state.signIntoBox(open.first().name) }, kind = ButtonKind.Quiet, icon = LeafIcons.Lock, enabled = state.busy == null)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("Fields in this document", Leaf.type.label, modifier = Modifier.weight(1f))
            if (fields != null) Txt("${fields.size}", Leaf.type.caption, c.textMuted)
        }
        when {
            tab.formError != null -> Txt(tab.formError!!, Leaf.type.body, c.danger, Modifier.padding(horizontal = LeafSpace.s5.dp))
            fields == null -> Txt("Looking for fields...", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp))
            fields.isEmpty() -> Column(Modifier.padding(horizontal = LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt("This PDF has no form fields to fill in.", Leaf.type.body)
                Txt("Leaf cannot add fields to a flat page yet. To write on it, use Add notes and pick Text box.", Leaf.type.caption, c.textMuted)
            }
            else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                items(fields, key = { it.name }) { f -> FieldRow(f, tab.chosenField == f.name) { state.goToField(f) } }
                item { Spacer(Modifier.height(LeafSpace.s5.dp)) }
            }
        }
    }
}

@Composable
private fun FieldRow(f: FormField, selected: Boolean, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) c.accentSoft else Color.Transparent).border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.border, shape)
            .focusVisible().clickable(role = Role.Button, onClick = onClick).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            Txt(f.shownName(), Leaf.type.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (f.readOnly) Txt("Locked", Leaf.type.caption, c.textMuted) else if (f.required && f.values.isEmpty()) Txt("Required", Leaf.type.caption, c.warning)
        }
        Txt(f.summary(), Leaf.type.caption, if (f.values.isEmpty()) c.textMuted else c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Txt("Page ${f.spots.first().page + 1}", Leaf.type.caption, c.textMuted)
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// On the page
// ---------------------------------------------------------------------------------------------------------------------------------

/**
 * What Fill in form puts over one page: a tint on every field, a click area on each, the typing box for a text field, the list for a
 * dropdown, and the value being saved (so it does not blink away). [fresh] says the page picture already shows the latest file.
 */
@Composable
fun FormLayer(state: AppState, index: Int, fresh: Boolean) {
    val tab = state.active ?: return
    if (!tab.formOpen) return
    val c = Leaf.colors
    val revision = state.revision
    val fields = tab.formFields ?: return
    // empty signature boxes are tinted and clickable too: a click opens Sign with a certificate with that box chosen
    val here = (fields + tab.signatureBoxes.orEmpty().filter { it.values.isEmpty() }).flatMap { f -> f.spots.mapIndexedNotNull { i, s -> if (s.page == index) Triple(f, i, s) else null } }
    val mine = tab.formPending.filter { p -> fields.any { f -> f.name == p.name && f.spots.any { it.page == index } } }
    for (p in mine) LaunchedEffect(p, fresh, revision) { if (revision >= p.forRevision && fresh) state.dropPendingField(p) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var box by remember { mutableStateOf(IntSize.Zero) }
    val pageWidthPt = state.doc!!.view.pageSize(index).widthPt
    val edit = tab.formEdit
    val choosing = tab.formChoice

    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        Canvas(Modifier.fillMaxSize()) {
            for ((f, _, s) in here) {
                val b = s.bounds
                val topLeft = Offset(b.left * size.width, b.top * size.height)
                val sz = Size((b.right - b.left) * size.width, (b.bottom - b.top) * size.height)
                val chosen = tab.chosenField == f.name
                if (tab.showFields || chosen) {
                    if (!f.readOnly) drawRect(c.accent.copy(alpha = if (chosen) 0.22f else 0.12f), topLeft, sz)
                    drawRect(if (f.readOnly) c.textMuted else c.accent, topLeft, sz, style = Stroke(if (chosen) 2.dp.toPx() else 1.dp.toPx()))
                }
            }
            // the value being saved, on a patch of page colour so the old picture cannot show through
            val showing = mine.filter { revision < it.forRevision || !fresh }
            for (p in showing) for ((f, i, s) in here) if (f.name == p.name) {
                val b = s.bounds
                val topLeft = Offset(b.left * size.width, b.top * size.height)
                val sz = Size((b.right - b.left) * size.width, (b.bottom - b.top) * size.height)
                when (f.kind) {
                    FieldKind.Text, FieldKind.Dropdown, FieldKind.List -> {
                        drawRect(c.page, topLeft + Offset(1.5f, 1.5f), Size(sz.width - 3f, sz.height - 3f))
                        val px = (sz.height * 0.62f).coerceAtMost(12f * size.width / pageWidthPt)
                        val text = p.values.joinToString(", ")
                        if (text.isNotEmpty()) {
                            val layout = measurer.measure(AnnotatedString(text), style = TextStyle(fontSize = with(density) { px.toSp() }, color = c.pageText), maxLines = if (f.multiline) 20 else 1, constraints = Constraints(maxWidth = (sz.width - 6f).toInt().coerceAtLeast(1)))
                            drawText(layout, topLeft = topLeft + Offset(3f, if (f.multiline) 3f else (sz.height - layout.size.height) / 2f))
                        }
                    }
                    FieldKind.Signature -> {}
                    FieldKind.Check, FieldKind.Radio -> {
                        val on = p.values.isNotEmpty() && (f.kind == FieldKind.Check || s.choice == p.values.first())
                        drawRect(c.page, topLeft + Offset(1.5f, 1.5f), Size(sz.width - 3f, sz.height - 3f))
                        drawRect(c.pageText, topLeft, sz, style = Stroke(1.dp.toPx()))
                        if (on) {
                            if (f.kind == FieldKind.Radio) drawCircle(c.pageText, minOf(sz.width, sz.height) * 0.28f, topLeft + Offset(sz.width / 2, sz.height / 2))
                            else drawLine(c.pageText, topLeft + Offset(sz.width * 0.2f, sz.height * 0.55f), topLeft + Offset(sz.width * 0.42f, sz.height * 0.8f), 2.dp.toPx()).also {
                                drawLine(c.pageText, topLeft + Offset(sz.width * 0.42f, sz.height * 0.8f), topLeft + Offset(sz.width * 0.82f, sz.height * 0.22f), 2.dp.toPx())
                            }
                        }
                    }
                }
            }
        }
        if (box.width > 0) {
            for ((f, i, s) in here) {
                if (f.readOnly) continue
                val b = s.bounds
                val w = with(density) { ((b.right - b.left) * box.width).toDp() }
                val h = with(density) { ((b.bottom - b.top) * box.height).toDp() }
                val cursor = if (f.kind == FieldKind.Text) LeafCursors.text else PointerIcon.Hand
                Box(
                    Modifier.offset { IntOffset((b.left * box.width).toInt(), (b.top * box.height).toInt()) }.size(w, h).pointerHoverIcon(cursor)
                        .semantics { contentDescription = "${f.shownName()}: ${f.summary()}" }
                        .pointerInput(f.name, i, revision) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                                up.consume()
                                state.clickField(f, i)
                            }
                        },
                )
            }
            if (edit != null) {
                val f = fields.firstOrNull { it.name == edit.name }
                val s = f?.spots?.getOrNull(edit.spot)
                if (f != null && s != null && s.page == index) FieldEditor(state, f, s, edit, box, pageWidthPt)
            }
            if (choosing != null) {
                val f = fields.firstOrNull { it.name == choosing.name }
                val s = f?.spots?.getOrNull(choosing.spot)
                if (f != null && s != null && s.page == index) {
                    ChoicePopup(state, f, IntOffset((s.bounds.left * box.width).toInt(), (s.bounds.bottom * box.height).toInt() + with(density) { 2.dp.roundToPx() }), with(density) { ((s.bounds.right - s.bounds.left) * box.width).toDp() })
                }
            }
        }
    }
}

/**
 * Typing in place over a text field. Enter (or Ctrl+Enter in a multi-line field), Tab, or clicking elsewhere saves; Shift+Tab goes back a
 * field; Esc closes without saving.
 */
@Composable
private fun FieldEditor(state: AppState, f: FormField, s: FormSpot, edit: FormEdit, box: IntSize, pageWidthPt: Float) {
    val c = Leaf.colors
    val density = LocalDensity.current
    var text by remember(edit) { mutableStateOf(f.values.firstOrNull() ?: "") }
    var seenFocus by remember(edit) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(edit) { focus.requestFocus() }
    val heightPx = (s.bounds.bottom - s.bounds.top) * box.height
    val px = if (f.multiline) 11f * box.width / pageWidthPt else (heightPx * 0.62f).coerceAtMost(12f * box.width / pageWidthPt)
    val shape = RoundedCornerShape(2.dp)
    BasicTextField(
        text, { text = it },
        singleLine = !f.multiline,
        textStyle = Leaf.type.body.copy(fontSize = with(density) { px.toSp() }, lineHeight = with(density) { (px * 1.25f).toSp() }, color = c.pageText),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier
            .offset { IntOffset((s.bounds.left * box.width).toInt(), (s.bounds.top * box.height).toInt()) }
            .width(with(density) { ((s.bounds.right - s.bounds.left) * box.width).toDp() })
            .heightIn(min = with(density) { heightPx.toDp() })
            .background(c.page, shape).border(2.dp, c.accent, shape).padding(horizontal = 3.dp, vertical = if (f.multiline) 3.dp else 0.dp)
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) seenFocus = true else if (seenFocus) state.saveField(edit, text) }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) false else when {
                    e.key == Key.Escape -> { state.cancelField(); true }
                    e.key == Key.Tab -> { state.saveField(edit, text, moveBy = if (e.isShiftPressed) -1 else 1); true }
                    e.key == Key.Enter && (!f.multiline || e.isCtrlPressed) -> { state.saveField(edit, text); true }
                    else -> false
                }
            },
    )
}

/** The choices of a dropdown or list, under the field. Clicking one fills the field in; a multi-select list stays open so several can be ticked. */
@Composable
private fun ChoicePopup(state: AppState, f: FormField, offset: IntOffset, minWidth: androidx.compose.ui.unit.Dp) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val scroll = androidx.compose.foundation.rememberScrollState()
    Popup(offset = offset, properties = PopupProperties(focusable = true), onDismissRequest = { state.closeChoice() }) {
        Column(
            Modifier.widthIn(min = minWidth, max = 340.dp).heightIn(max = 280.dp).shadow(if (c.isDark) 0.dp else 8.dp, shape).background(c.surface, shape).border(1.dp, c.border, shape)
                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { state.closeChoice(); true } else false }
                .verticalScroll(scroll).padding(vertical = LeafSpace.s2.dp),
        ) {
            f.options.forEach { o ->
                val on = o in f.values
                Row(
                    Modifier.fillMaxWidth().focusVisible().clickable(role = Role.Button) { state.chooseOption(f, o) }.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
                ) {
                    Box(Modifier.size(16.dp)) { if (on) Icon(LeafIcons.Check, "Chosen", Modifier.size(16.dp), tint = c.accent) }
                    Txt(o, Leaf.type.body, if (on) c.accent else c.text)
                }
            }
        }
    }
}
