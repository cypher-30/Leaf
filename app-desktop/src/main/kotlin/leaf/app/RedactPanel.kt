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
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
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
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** One area marked to be blacked out: zero-based [page] and the box in page fractions (origin top-left, as shown). Nothing is changed in the file until the copy is made. */
class RedactMark(val id: Int, val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A redacted copy was made. */
class RedactDone(val file: java.io.File, val result: leaf.pdf.RedactResult)

/** The right-hand "Redact" panel: mark areas or find words, then make a copy with them blacked out for good. */
@Composable
fun RedactPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    val marks = tab.redactMarks
    val stale = marks.isNotEmpty() && tab.redactRevision != revision
    val working = tab.redactProgress != null
    val busy = state.busy != null
    Column(modifier.width(340.dp).fillMaxHeight().background(c.surface).border(1.dp, c.border)) {
        Row(Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp, end = LeafSpace.s3.dp, top = LeafSpace.s4.dp, bottom = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Icon(LeafIcons.Redact, null, Modifier.size(22.dp), tint = c.accent)
            Txt("Redact", Leaf.type.heading, modifier = Modifier.weight(1f))
            LeafIconButton(LeafIcons.Close, "Close the redact panel", { state.closeRedact() })
        }
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Blacks out private details for good. Mark what to hide, then make a copy. Your original file is not changed.", Leaf.type.caption, c.textMuted)

            tab.redactDone?.let { d ->
                val r = d.result
                LeafBanner("Done: ${r.boxes} area${if (r.boxes == 1) "" else "s"} blacked out", "Saved as \"${d.file.name}\". " + (if (r.pages == 1) "1 page was redrawn." else "${r.pages} pages were redrawn.") + " The hidden words are really gone from this copy, not just covered.", BannerKind.Info, Modifier.fillMaxWidth())
                LeafButton("Open the redacted copy", { state.openRedacted(d.file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
            }

            Txt("Mark an area", Leaf.type.label)
            Txt("Drag a box over what to hide, on any page. Click a box to take it off again.", Leaf.type.body, c.textMuted)

            Txt("Or find words", Leaf.type.label)
            LeafTextInput(tab.redactFind, { tab.redactFind = it }, Modifier.fillMaxWidth(), placeholder = "A name, number or phrase", enabled = !working && !busy)
            LeafButton("Mark every match", { state.markMatches() }, kind = ButtonKind.Secondary, icon = LeafIcons.Search, enabled = tab.redactFind.isNotBlank() && !working && !busy)
            tab.redactNote?.let { Txt(it, Leaf.type.caption, c.textMuted) }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("Marked areas (${marks.size})", Leaf.type.label, modifier = Modifier.weight(1f))
                if (marks.isNotEmpty()) LeafButton("Clear all", { state.clearRedactions() }, kind = ButtonKind.Quiet, enabled = !working)
            }
            if (marks.isEmpty()) Txt("None yet. Drag a box on the page, or find words above.", Leaf.type.body, c.textMuted)
            if (stale) LeafBanner("The pages changed after you marked", "Turning, moving or deleting pages moves things, so these boxes may be in the wrong place. Clear them and mark again.", BannerKind.Warning, Modifier.fillMaxWidth())
            marks.groupBy { it.page }.toSortedMap().forEach { (page, list) -> MarkRow(state, page, list.size, working) }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("How it is done", Leaf.type.label)
            LeafToggle(tab.redactKeepText, { tab.redactKeepText = it }, "Keep the other words searchable", enabled = !working)
            Txt(if (tab.redactKeepText) "Pages with a box become pictures, then Leaf reads their words again (in ${state.redactLanguageNames()}) so you can still search and copy them. The reading can have small mistakes. The blacked-out words are not read."
                else "Pages with a box become plain pictures: no text can be searched or copied from them at all.", Leaf.type.caption, c.textMuted)
            LeafToggle(tab.redactClear, { tab.redactClear = it }, "Remove the file's title, author and other details", enabled = !working)
            Txt("Pages with a box also lose their links, notes and form fields. Pages without a box are not touched. Bookmarks, attachments and the words in them are not changed.", Leaf.type.caption, c.textMuted)

            tab.redactProgress?.let { (done, total) ->
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    Txt(if (done >= total) "Reading the words on the redrawn pages..." else "Redrawing page ${done + 1} of $total...", Leaf.type.label)
                    LeafProgress(if (total == 0) 0f else done.toFloat() / total, Modifier.fillMaxWidth())
                    LeafButton("Stop", { state.stopRedact() }, kind = ButtonKind.Secondary)
                }
            }
            val why = when {
                working -> null
                marks.isEmpty() -> "Mark at least one area first."
                stale -> "Clear the boxes and mark again first."
                busy -> "Leaf is ${state.busy!!.replaceFirstChar { it.lowercase() }}."
                else -> ""
            }
            if (!working) {
                if (why == "") Txt("A copy will be saved as \"${state.redactTarget(tab)?.name}\" ${if (tab.file != null) "next to the original" else "in your Documents folder"}. This cannot be undone in that copy.", Leaf.type.caption, c.text)
                else if (why != null) Txt(why, Leaf.type.caption, c.textMuted)
                LeafButton("Make a redacted copy", { state.applyRedactions() }, kind = ButtonKind.Danger, icon = LeafIcons.Redact, enabled = why == "")
            }
        }
    }
}

@Composable
private fun MarkRow(state: AppState, page: Int, count: Int, working: Boolean) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(Modifier.fillMaxWidth().clip(shape).border(1.dp, c.border, shape).clickable { state.goToPage(page) }.padding(start = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("Page ${page + 1}", Leaf.type.label, modifier = Modifier.weight(1f))
        Txt("$count area${if (count == 1) "" else "s"}", Leaf.type.caption, c.textMuted)
        LeafIconButton(LeafIcons.Close, "Remove the $count marked area${if (count == 1) "" else "s"} on page ${page + 1}", { state.removePageRedactions(page) }, enabled = !working)
    }
}

/** Over each page while the Redact panel is open: the marked boxes, dragging a new one, and a click on a box to remove it. */
@Composable
fun RedactLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!tab.redactOpen) return
    val c = Leaf.colors
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val mine = tab.redactMarks.filter { it.page == index }
    val fill = c.danger.copy(alpha = 0.40f)
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index, tab.redactProgress != null) {
            if (tab.redactProgress != null) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat(); val h = size.height.toFloat()
                val start = down.position; var end = start
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position; live = start to end; p.consume()
                }
                live = null
                if (kotlin.math.hypot(end.x - start.x, end.y - start.y) >= 6f) {
                    state.addRedaction(index, minOf(start.x, end.x) / w, minOf(start.y, end.y) / h, maxOf(start.x, end.x) / w, maxOf(start.y, end.y) / h)
                } else {
                    val fx = start.x / w; val fy = start.y / h
                    tab.redactMarks.lastOrNull { it.page == index && fx in it.left..it.right && fy in it.top..it.bottom }?.let { state.removeRedaction(it.id) }
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (m in mine) {
                val tl = Offset(m.left * size.width, m.top * size.height); val sz = Size((m.right - m.left) * size.width, (m.bottom - m.top) * size.height)
                drawRect(fill, tl, sz); drawRect(c.danger, tl, sz, style = Stroke(2f))
            }
            live?.let { (a, b) -> drawRect(fill, Offset(minOf(a.x, b.x), minOf(a.y, b.y)), Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))); drawRect(c.danger, Offset(minOf(a.x, b.x), minOf(a.y, b.y)), Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)), style = Stroke(2f)) }
        }
    }
}
