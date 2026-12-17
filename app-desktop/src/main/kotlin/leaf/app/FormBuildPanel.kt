package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import leaf.pdf.FieldKind
import leaf.pdf.FormField
import leaf.pdf.PageRect
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The kind of field in words a person would use. */
fun fieldKindSays(k: FieldKind): String = when (k) {
    FieldKind.Text -> "Text line"; FieldKind.Check -> "Tick box"; FieldKind.Radio -> "Radio buttons"; FieldKind.Dropdown -> "Drop-down list"; FieldKind.List -> "List"
    FieldKind.Signature -> "Signature box"
}

private fun kindHelp(k: FieldKind): String = when (k) {
    FieldKind.Text -> "A box to type words in: a name, an address, a date. Tick \"Several lines\" for a longer answer."
    FieldKind.Check -> "A small box that is ticked or left empty."
    FieldKind.Radio -> "A set of round buttons where only one can be chosen. Make one button at a time: use the same group name for every button of the set, and a different choice for each."
    FieldKind.Dropdown -> "A box that opens a list of choices. One choice can be picked."
    FieldKind.List -> "A list of choices shown all at once. Tick \"Allow several\" to let people pick more than one."
    FieldKind.Signature -> "An empty box where someone signs later with a certificate (a digital ID). It shows \"Sign here\" until it is signed. Once signed, it cannot be moved or changed."
}

/** The right-hand "Build a form" panel: choose a kind of field, drag a box on the page to place it, click a field to change, move, resize or take it out; set the Tab order. */
@Composable
fun FormBuildPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    val page = tab.currentPage
    LaunchedEffect(tab, revision, page) { state.loadBuild(tab, page) }
    val busy = state.busy != null
    val fields = tab.formFields
    val picked = tab.buildPicked?.let { (n, _) -> fields?.firstOrNull { it.name == n } }
    ToolPanelFrame(LeafIcons.TextBox, "Build a form", "Close the form builder", { state.closeFormBuild() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Make a page fill-in-able. Choose a kind of box, then drag where it goes on the page. Each change is one step you can undo.", Leaf.type.caption, c.textMuted)
            tab.buildNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            tab.buildError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }

            Txt("Find blanks for me", Leaf.type.label)
            val sug = tab.buildFound
            if (sug == null) {
                Txt("On a flat page with lines or squares to write on, Leaf can look for them and suggest boxes. You see each suggestion on the page before anything is added.", Leaf.type.caption, c.textMuted)
                LeafButton(if (tab.buildFinding) "Looking..." else "Look for blanks", { state.findFormSpots() }, kind = ButtonKind.Secondary, icon = LeafIcons.Search, enabled = !busy && !tab.buildFinding)
            } else if (sug.isNotEmpty()) {
                val texts = sug.count { it.kind == FieldKind.Text }; val ticks = sug.count { it.kind == FieldKind.Check }
                Txt("Found $texts text box${if (texts == 1) "" else "es"} and $ticks tick box${if (ticks == 1) "" else "es"}, shown with dashed outlines on the pages. Leaf can be wrong, so look at them first.", Leaf.type.body)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Add all ${sug.size}", { state.addFoundFields() }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = !busy)
                    LeafButton("Not now", { state.clearFoundFields() }, kind = ButtonKind.Quiet)
                }
            }
            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("Add a box", Leaf.type.label)
            val kinds = FieldKind.entries
            for (row in kinds.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                for (k in row) LeafButton(fieldKindSays(k), { state.chooseBuildKind(k) }, kind = if (tab.buildKind == k) ButtonKind.Primary else ButtonKind.Secondary, enabled = !busy)
            }
            tab.buildKind?.let { k ->
                Txt(kindHelp(k), Leaf.type.caption, c.textMuted)
                FieldSettings(state, tab, k, creating = true)
                Txt("Now drag a box on the page where it should go. Esc puts the tool down.", Leaf.type.label, c.accent)
            }

            if (picked != null) {
                Txt("Chosen: ${fieldKindSays(picked.kind)}", Leaf.type.label)
                Txt("Drag the box on the page to move it, or drag its bottom right corner to resize it.", Leaf.type.caption, c.textMuted)
                FieldSettings(state, tab, picked.kind, creating = false)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Save changes", { state.applyBuildChange() }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = !busy)
                    LeafButton("Take it out", { state.deleteBuildField() }, kind = ButtonKind.Danger, icon = LeafIcons.Delete, enabled = !busy)
                }
                LeafButton("Choose none", { state.pickBuildField(null) }, kind = ButtonKind.Quiet)
                if (picked.kind == FieldKind.Radio) Txt("Taking out a radio button takes out the whole set. To add another button to it, choose Radio buttons above and use the same group name.", Leaf.type.caption, c.textMuted)
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            val here = tab.buildOrder
            Txt("Boxes on page ${page + 1}${if (fields == null) "" else " (${here.size})"}", Leaf.type.label)
            when {
                fields == null -> Txt("Looking for boxes...", Leaf.type.body, c.textMuted)
                here.isEmpty() -> Txt("There are no boxes on this page yet.", Leaf.type.body, c.textMuted)
                else -> {
                    Txt("This is the order the Tab key goes through them. Use the arrows to change it.", Leaf.type.caption, c.textMuted)
                    here.forEachIndexed { i, n -> OrderRow(state, fields.firstOrNull { it.name == n }, n, i, here.size, tab.buildPicked?.first == n, busy) }
                }
            }
            val elsewhere = (fields?.size ?: 0) - here.size
            if (elsewhere > 0) Txt("$elsewhere more box${if (elsewhere == 1) "" else "es"} on other pages.", Leaf.type.caption, c.textMuted)
            LeafButton("Try the form", { state.openForm() }, kind = ButtonKind.Secondary, icon = LeafIcons.Edit, enabled = !busy && fields?.isNotEmpty() == true)
            Txt("Boxes you make use the Helvetica font, so they hold Latin letters (English and many other languages), not other alphabets.", Leaf.type.caption, c.textMuted)
        }
    }
}

/** The settings of a field being made or changed: name, choices, and the on/off options that kind has. */
@Composable
private fun FieldSettings(state: AppState, tab: DocTab, kind: FieldKind, creating: Boolean) {
    val c = Leaf.colors
    val busy = state.busy != null
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt(if (kind == FieldKind.Radio && creating) "Group name (the same for every button of the set)" else "Name", Leaf.type.caption, c.textMuted)
        LeafTextInput(tab.buildName, { tab.buildName = it; tab.buildError = null }, Modifier.fillMaxWidth(), placeholder = "A name for this box", enabled = !busy)
        if (kind == FieldKind.Radio && creating) {
            Txt("This button's choice, such as Yes or Monday", Leaf.type.caption, c.textMuted)
            LeafTextInput(tab.buildChoice, { tab.buildChoice = it; tab.buildError = null }, Modifier.fillMaxWidth(), placeholder = "Choice", enabled = !busy)
        }
        if (kind == FieldKind.Dropdown || kind == FieldKind.List) {
            Txt("Choices, one on each line", Leaf.type.caption, c.textMuted)
            LeafTextArea(tab.buildOptions, { tab.buildOptions = it; tab.buildError = null }, Modifier.fillMaxWidth(), enabled = !busy)
        }
        if (kind == FieldKind.Text) LeafToggle(tab.buildMultiline, { tab.buildMultiline = it }, "Several lines", enabled = !busy)
        if (kind == FieldKind.List) LeafToggle(tab.buildMultiSelect, { tab.buildMultiSelect = it }, "Allow several", enabled = !busy)
        if (kind != FieldKind.Radio || !creating) LeafToggle(tab.buildRequired, { tab.buildRequired = it }, "Must be filled in", enabled = !busy)
        if (kind == FieldKind.Text || kind == FieldKind.Dropdown) {
            Txt(if (kind == FieldKind.Text) "Words that are in it to begin with (optional)" else "Choice picked to begin with (optional)", Leaf.type.caption, c.textMuted)
            LeafTextInput(tab.buildDefault, { tab.buildDefault = it; tab.buildError = null }, Modifier.fillMaxWidth(), placeholder = "Leave empty for none", enabled = !busy)
        }
        if (kind == FieldKind.Check) LeafToggle(tab.buildDefault.isNotEmpty(), { tab.buildDefault = if (it) "Yes" else "" }, "Ticked to begin with", enabled = !busy)
    }
}

@Composable
private fun OrderRow(state: AppState, f: FormField?, name: String, index: Int, count: Int, chosen: Boolean, busy: Boolean) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(1.dp, if (chosen) c.accent else c.border, shape)
            .clickable { state.pickBuildField(name) }.padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
    ) {
        Txt("${index + 1}", Leaf.type.label, c.textMuted, Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Txt(name, Leaf.type.body, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (f != null) Txt(fieldKindSays(f.kind), Leaf.type.caption, c.textMuted)
        }
        LeafIconButton(LeafIcons.ExpandLess, "Move $name earlier in the tab order", { state.moveBuildOrder(name, -1) }, enabled = index > 0 && !busy)
        LeafIconButton(LeafIcons.ExpandMore, "Move $name later in the tab order", { state.moveBuildOrder(name, 1) }, enabled = index < count - 1 && !busy)
    }
}

/** Over each page while Build a form is shown: every box outlined, the chosen one filled; drag to make one (with a kind chosen), to move the chosen one, or from its corner to resize it; click to choose one. */
@Composable
fun FormBuildLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!state.formBuilding) return
    val c = Leaf.colors
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val fields = tab.formFields.orEmpty()
    val mine = fields.flatMap { f -> f.spots.mapIndexedNotNull { i, s -> if (s.page == index) Triple(f, i, s) else null } }
    val chosen = tab.buildPicked
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat(); val h = size.height.toFloat()
                val start = down.position; var end = start
                val st = state.active ?: return@awaitEachGesture
                val all = st.formFields.orEmpty().flatMap { f -> f.spots.mapIndexedNotNull { i, s -> if (s.page == index) Triple(f, i, s) else null } }
                val pickedHere = st.buildPicked?.let { (n, i) -> all.firstOrNull { it.first.name == n && it.second == i } }
                val handle = 14f
                // what this drag does: make a new box, move the chosen one, or resize it from its bottom right corner
                val mode = when {
                    st.buildKind != null -> 0
                    pickedHere != null && kotlin.math.abs(start.x - pickedHere.third.bounds.right * w) <= handle && kotlin.math.abs(start.y - pickedHere.third.bounds.bottom * h) <= handle -> 2
                    pickedHere != null && start.x / w in pickedHere.third.bounds.left..pickedHere.third.bounds.right && start.y / h in pickedHere.third.bounds.top..pickedHere.third.bounds.bottom -> 1
                    else -> -1
                }
                val b = pickedHere?.third?.bounds
                fun box(): Pair<Offset, Offset>? = when (mode) {
                    0 -> start to end
                    1 -> b?.let { Offset(it.left * w + (end.x - start.x), it.top * h + (end.y - start.y)) to Offset(it.right * w + (end.x - start.x), it.bottom * h + (end.y - start.y)) }
                    2 -> b?.let { Offset(it.left * w, it.top * h) to Offset(maxOf(end.x, it.left * w + 8f), maxOf(end.y, it.top * h + 8f)) }
                    else -> null
                }
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position
                    if (mode >= 0) { live = box(); p.consume() }
                }
                live = null
                val moved = kotlin.math.hypot(end.x - start.x, end.y - start.y)
                if (moved >= 6f && mode >= 0) {
                    val (a, z) = box() ?: return@awaitEachGesture
                    val l = (minOf(a.x, z.x) / w).coerceIn(0f, 1f); val t = (minOf(a.y, z.y) / h).coerceIn(0f, 1f)
                    val r = (maxOf(a.x, z.x) / w).coerceIn(0f, 1f); val bt = (maxOf(a.y, z.y) / h).coerceIn(0f, 1f)
                    if (mode == 0) state.placeField(index, l, t, r, bt) else state.moveBuildField(PageRect(l, t, r, bt))
                } else if (moved < 6f) {
                    val fx = start.x / w; val fy = start.y / h
                    // the smallest box under the click wins, so a small tick box inside a big text box can still be chosen
                    val hit = all.filter { fx in it.third.bounds.left..it.third.bounds.right && fy in it.third.bounds.top..it.third.bounds.bottom }
                        .minByOrNull { (it.third.bounds.right - it.third.bounds.left) * (it.third.bounds.bottom - it.third.bounds.top) }
                    state.pickBuildField(hit?.first?.name, hit?.second ?: 0)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (sp in tab.buildFound.orEmpty().filter { it.page == index }) {
                val tl = Offset(sp.rect.left * size.width, sp.rect.top * size.height); val sz = Size((sp.rect.right - sp.rect.left) * size.width, (sp.rect.bottom - sp.rect.top) * size.height)
                drawRect(c.warning.copy(alpha = 0.18f), tl, sz)
                drawRect(c.warning, tl, sz, style = Stroke(2f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
            }
            for ((f, i, s) in mine) {
                val isChosen = chosen == (f.name to i)
                val tl = Offset(s.bounds.left * size.width, s.bounds.top * size.height); val sz = Size((s.bounds.right - s.bounds.left) * size.width, (s.bounds.bottom - s.bounds.top) * size.height)
                if (isChosen) drawRect(c.accent.copy(alpha = 0.22f), tl, sz)
                drawRect(c.accent, tl, sz, style = Stroke(if (isChosen) 3f else 1.5f))
                if (isChosen) drawRect(c.accent, Offset(tl.x + sz.width - 6f, tl.y + sz.height - 6f), Size(12f, 12f))
            }
            live?.let { (a, z) ->
                val tl = Offset(minOf(a.x, z.x), minOf(a.y, z.y)); val sz = Size(kotlin.math.abs(z.x - a.x), kotlin.math.abs(z.y - a.y))
                drawRect(c.accent.copy(alpha = 0.25f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
            }
        }
    }
}
