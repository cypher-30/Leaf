package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.TAG_TYPES
import leaf.pdf.TagEdit
import leaf.pdf.tagLabel
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/**
 * F072: the "Tags" tab of the Accessibility panel. With no tags: a button that adds them. With tags: the reading structure as a list
 * (choose one to see it outlined on the page), and what can be done with the chosen one: change its kind, move it, join or split it,
 * describe a picture, set its language, or make it decoration. Tables are marked by dragging a box over them on the page.
 */
@Composable
fun TagsTab(state: AppState, tab: DocTab) {
    val c = Leaf.colors
    val idle = state.busy == null
    val list = tab.tagList
    if (list == null) { Txt("Reading the tags...", Leaf.type.body, c.textMuted); return }
    if (list.isEmpty()) {
        Txt("This file has no tags yet", Leaf.type.label)
        Txt("Tags tell a screen reader what each part is (a heading, a paragraph, a list, a picture) and the order to read it in. Leaf can add them by looking at the size and place of the words; you can then fix what it guessed wrong.", Leaf.type.body, c.textMuted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafTextInput(tab.accessLanguage, { tab.accessLanguage = it.take(20) }, Modifier.width(110.dp), placeholder = "en", enabled = idle)
            Txt("Language of the text (en, en-GB, sw, fr...)", Leaf.type.caption, c.textMuted, Modifier.weight(1f))
        }
        LeafButton("Tag this file", { state.autoTag() }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = idle && tab.accessLanguage.isNotBlank())
        Txt("Scanned pages need Make scans searchable (OCR) first. A file that already has tags is never tagged again over the top.", Leaf.type.caption, c.textMuted)
        return
    }

    // marking a table
    if (tab.tableMarking) {
        LeafSurfaceCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt("Mark a table", Leaf.type.label)
                val g = tab.tableGrid
                if (tab.tableArea == null) Txt("Drag a box over the whole table on the page, from its first header to its last cell.", Leaf.type.body, c.textMuted)
                else if (g == null) Txt("Finding the rows and columns...", Leaf.type.body, c.textMuted)
                else {
                    Txt("Leaf found ${g.rows.size + 1} rows and ${g.columns.size + 1} columns (the lines on the page). If that is wrong, drag the box again a little bigger or smaller.", Leaf.type.body, c.textMuted)
                    Txt("Header rows at the top", Leaf.type.caption, c.textMuted)
                    LeafSegmented(listOf("None", "1", "2"), tab.tableHeaderRows, { tab.tableHeaderRows = it })
                    Txt("Header columns at the left", Leaf.type.caption, c.textMuted)
                    LeafSegmented(listOf("None", "1"), tab.tableHeaderColumns, { tab.tableHeaderColumns = it })
                    if (tab.tableHeaderRows == 0 && tab.tableHeaderColumns == 0) Txt("A table needs header cells so a screen reader can say what each cell means.", Leaf.type.caption, c.danger)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Make it a table", { state.confirmTable() }, kind = ButtonKind.Primary, enabled = idle && g != null && (tab.tableHeaderRows > 0 || tab.tableHeaderColumns > 0))
                    LeafButton("Cancel", { state.cancelTable() }, kind = ButtonKind.Quiet)
                }
            }
        }
        return
    }

    val chosen = list.firstOrNull { it.id == tab.tagChosen }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        LeafButton("Mark a table...", { state.startTable() }, kind = ButtonKind.Secondary, icon = LeafIcons.GridView, enabled = idle)
        Txt("Leaf does not find tables by itself: drag a box over each one.", Leaf.type.caption, c.textMuted, Modifier.weight(1f))
    }
    if (chosen != null && chosen.depth > 0) LeafSurfaceCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("${tagLabel(chosen.type)}${chosen.page?.let { " on page ${it + 1}" } ?: ""}", Leaf.type.label)
            if (chosen.text.isNotBlank()) Txt(chosen.text, Leaf.type.body, c.textMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (chosen.type == "Figure") {
                Txt("Description of the picture (what a screen reader says instead of it)", Leaf.type.caption, c.textMuted)
                LeafTextArea(tab.tagAlt, { tab.tagAlt = it.take(2000) }, Modifier.fillMaxWidth().height(80.dp), placeholder = "For example: A bar chart showing honey made each month; most in July.", enabled = idle)
                LeafButton("Save the description", { state.editTag(TagEdit.Describe(chosen.id, tab.tagAlt)) }, kind = ButtonKind.Primary, enabled = idle && tab.tagAlt != (chosen.alt ?: ""))
            }
            if (!chosen.hasParts && chosen.type !in setOf("Link", "Form", "Annot")) {
                Txt("What it is", Leaf.type.caption, c.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                    for (ty in TAG_TYPES) LeafButton(tagLabel(ty), { state.editTag(TagEdit.Retype(chosen.id, ty)) }, kind = if (ty == chosen.type) ButtonKind.Secondary else ButtonKind.Quiet, enabled = idle && ty != chosen.type)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                LeafButton("Earlier", { state.editTag(TagEdit.Move(chosen.id, up = true)) }, kind = ButtonKind.Quiet, icon = LeafIcons.ExpandLess, enabled = idle)
                LeafButton("Later", { state.editTag(TagEdit.Move(chosen.id, up = false)) }, kind = ButtonKind.Quiet, icon = LeafIcons.ExpandMore, enabled = idle)
                if (!chosen.hasParts && chosen.type !in setOf("Link", "Form", "Annot")) {
                    LeafButton("Join with the next", { state.editTag(TagEdit.JoinNext(chosen.id)) }, kind = ButtonKind.Quiet, enabled = idle)
                    LeafButton("Split into pieces", { state.editTag(TagEdit.Split(chosen.id)) }, kind = ButtonKind.Quiet, enabled = idle)
                    LeafButton("Not read aloud", { state.editTag(TagEdit.Decoration(chosen.id)) }, kind = ButtonKind.Quiet, enabled = idle)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafTextInput(tab.tagLang, { tab.tagLang = it.take(20) }, Modifier.width(90.dp), placeholder = "fr", enabled = idle)
                LeafButton("Set its language", { state.editTag(TagEdit.Language(chosen.id, tab.tagLang)) }, kind = ButtonKind.Quiet, enabled = idle && tab.tagLang != (chosen.language ?: ""))
            }
            Txt("Use a language only for a part in a different language from the rest. \"Not read aloud\" is for decoration such as page numbers and lines.", Leaf.type.caption, c.textMuted)
        }
    }
    Txt("${list.size - 1} tags, in the order a screen reader reads them. Choose one to see it on the page.", Leaf.type.caption, c.textMuted)
    Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).background(c.surface).semantics { contentDescription = "List of tags" }) {
        val scroll = androidx.compose.foundation.rememberScrollState()
        Column(Modifier.verticalScroll(scroll)) {
            for (n in list.take(2000)) {
                val on = n.id == tab.tagChosen
                Row(
                    Modifier.fillMaxWidth().background(if (on) c.accentSoft else c.surface).clickable(role = Role.Button) { state.chooseTag(n.id) }
                        .semantics { selected = on; contentDescription = "${tagLabel(n.type)}: ${n.text.ifBlank { "no text" }}" }
                        .padding(start = (LeafSpace.s2 + n.depth.coerceAtMost(6) * LeafSpace.s3).dp, end = LeafSpace.s2.dp, top = LeafSpace.s1.dp, bottom = LeafSpace.s1.dp),
                    horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt(tagLabel(n.type), Leaf.type.caption, if (n.type == "Figure" && n.alt.isNullOrBlank()) c.danger else c.accent, Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Txt(if (n.type == "Figure") (n.alt?.takeIf { it.isNotBlank() } ?: "No description yet") else n.text.ifBlank { "" }, Leaf.type.caption, c.text, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (list.size > 2000) Txt("Only the first 2,000 tags are listed.", Leaf.type.caption, c.textMuted)

}

/** Over each page while the Tags tab is shown: the chosen tag outlined; while marking a table, drag a box and see the suggested grid. */
@Composable
fun TagLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!tab.accessOpen || tab.panelHidden || tab.accessTab != 1) return
    val c = Leaf.colors
    val chosen = tab.tagList?.firstOrNull { it.id == tab.tagChosen }?.takeIf { it.page == index }?.bounds
    val area = tab.tableArea?.takeIf { tab.tablePage == index }
    val grid = tab.tableGrid?.takeIf { tab.tablePage == index }
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val marking = state.tableMarking
    Box(
        Modifier.fillMaxSize().then(if (!marking) Modifier else Modifier.pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position; var end = start
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position; live = start to end; p.consume()
                }
                live = null
                if (kotlin.math.hypot(end.x - start.x, end.y - start.y) >= 6f) {
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    state.tableBox(index, leaf.pdf.PageRect(minOf(start.x, end.x) / w, minOf(start.y, end.y) / h, maxOf(start.x, end.x) / w, maxOf(start.y, end.y) / h))
                }
            }
        }),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            fun rect(r: leaf.pdf.PageRect) = Offset(r.left * size.width, r.top * size.height) to Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height)
            chosen?.let { r -> val (o, s) = rect(r); drawRect(c.accent.copy(alpha = 0.12f), o, s); drawRect(c.accent, o, s, style = Stroke(2.dp.toPx())) }
            area?.let { r ->
                val (o, s) = rect(r)
                drawRect(c.accent.copy(alpha = 0.08f), o, s); drawRect(c.accent, o, s, style = Stroke(2.dp.toPx()))
                grid?.rows?.forEach { y -> drawLine(c.accent, Offset(o.x, y * size.height), Offset(o.x + s.width, y * size.height), 1.dp.toPx()) }
                grid?.columns?.forEach { x -> drawLine(c.accent, Offset(x * size.width, o.y), Offset(x * size.width, o.y + s.height), 1.dp.toPx()) }
            }
            live?.let { (a, z) ->
                val o = Offset(minOf(a.x, z.x), minOf(a.y, z.y)); val s = Size(kotlin.math.abs(z.x - a.x), kotlin.math.abs(z.y - a.y))
                drawRect(c.accent.copy(alpha = 0.2f), o, s); drawRect(c.accent, o, s, style = Stroke(2.dp.toPx()))
            }
        }
    }
}
