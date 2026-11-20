package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import kotlin.math.roundToInt

private val ROW_H = 80.dp
private val ROW_GAP = LeafSpace.s3.dp

/** "4 pages", "1 page", "pages 2-3" wording for the second line of a file row. */
internal fun fileLine(item: MergeItem): String {
    val total = "${item.pageCount} page${if (item.pageCount == 1) "" else "s"}"
    val taken = item.pages ?: return total
    return if (item.range.isBlank() || taken == item.pageCount) "$total, all pages will be used" else "$total, $taken will be used"
}

@Composable
private fun FileRow(state: AppState, item: MergeItem, index: Int, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    var dy by remember(item.id) { mutableStateOf(0f) }
    var dragging by remember(item.id) { mutableStateOf(false) }
    val stepPx = with(LocalDensity.current) { (ROW_H + ROW_GAP).toPx() }
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        modifier.fillMaxWidth().height(ROW_H)
            .offset { IntOffset(0, dy.roundToInt()) }.zIndex(if (dragging) 1f else 0f)
            .then(if (dragging) Modifier.shadow(8.dp, shape) else Modifier)
            .clip(shape).background(c.surface).border(if (dragging) 2.dp else 1.dp, if (dragging) c.accent else c.border, shape)
            .padding(horizontal = LeafSpace.s3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Box(
            Modifier.size(32.dp).pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription = "Drag ${item.file.name} to change its place" }
                .pointerInput(item.id) {
                    detectDragGestures(
                        onDragStart = { dragging = true; dy = 0f },
                        onDragEnd = { val to = index + (dy / stepPx).roundToInt(); dragging = false; dy = 0f; state.moveMergeItem(index, to) },
                        onDragCancel = { dragging = false; dy = 0f },
                    ) { change, drag -> change.consume(); dy += drag.y }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(LeafIcons.DragIndicator, null, Modifier.size(20.dp), tint = c.textMuted) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Txt(item.file.name, Leaf.type.heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val problem = item.problem
            if (problem != null) Txt(problem, Leaf.type.caption, c.danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
            else Txt(fileLine(item), Leaf.type.caption, c.textMuted, maxLines = 1)
        }
        LeafTextInput(item.range, { item.range = it }, Modifier.width(150.dp), placeholder = "All pages, or 1-3, 5", error = null)
        LeafIconButton(LeafIcons.ExpandLess, "Move ${item.file.name} up", { state.moveMergeItem(index, index - 1) }, enabled = index > 0)
        LeafIconButton(LeafIcons.ExpandMore, "Move ${item.file.name} down", { state.moveMergeItem(index, index + 1) }, enabled = index < state.mergeItems.size - 1)
        LeafIconButton(LeafIcons.Close, "Remove ${item.file.name} from the list", { state.removeMergeItem(item) })
    }
}

/** The Merge page. It covers the window; Back (or Esc) returns to whatever was open and keeps the list. */
@Composable
fun MergeScreen(state: AppState, onAddFiles: () -> Unit, onMerge: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val items = state.mergeItems
    val total = state.mergePageTotal
    val busy = state.busy != null
    val unsaved = state.mergeUnsavedNames
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeMerge() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack)
            Txt(if (items.isEmpty()) "Merge" else "Merge ${items.size} file${if (items.size == 1) "" else "s"}", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
            if (total != null && items.isNotEmpty()) LeafBadge("$total page${if (total == 1) "" else "s"}")
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("Files to merge", Leaf.type.title)
                        Txt("Drag a file by its dots, or use the arrows, to change the order. The top file comes first. You can also drop PDFs on this window.", Leaf.type.body, c.textMuted)
                    }
                    if (items.isEmpty()) {
                        LeafSurfaceCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(vertical = LeafSpace.s6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                                Icon(LeafIcons.CallMerge, null, Modifier.size(32.dp), tint = c.textMuted)
                                Txt("No files yet.", Leaf.type.heading)
                                Txt("Add two or more PDFs. Leaf joins them into one new file and does not change the originals.", Leaf.type.body, c.textMuted)
                                LeafButton("Add PDFs", onAddFiles, kind = ButtonKind.Primary, icon = LeafIcons.Add, enabled = !busy)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                            items.forEachIndexed { i, item -> androidx.compose.runtime.key(item.id) { FileRow(state, item, i) } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            LeafButton("Add more PDFs", onAddFiles, kind = ButtonKind.Secondary, icon = LeafIcons.Add, enabled = !busy)
                        }
                        Txt("Pages: leave blank for all, or type pages like 1-3, 5 to take only those. They keep the order they have in their file.", Leaf.type.caption, c.textMuted)
                    }
                    if (unsaved.isNotEmpty()) {
                        LeafBanner(
                            "Unsaved changes are not included",
                            "${unsaved.joinToString(", ")} ${if (unsaved.size == 1) "has" else "have"} changes you have not saved. Merge uses the saved file, so save first if you want the changes in the result.",
                            BannerKind.Warning, Modifier.fillMaxWidth(),
                        )
                    }
                    items.map { it.file }.distinctBy { it.path }.forEach { f ->
                        CopyLimitNotice(state.copyLimits, f, "pages", enabled = !busy, title = "Copying is switched off for ${f.name}")
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                        Txt("Options", Leaf.type.title)
                        LeafSurfaceCard(Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                                val mixing = state.mergeMix && items.size == 2
                                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                                    LeafCheckbox(state.mergeBookmarks && !mixing, { state.mergeBookmarks = it }, "Add a bookmark for each file", enabled = !mixing)
                                    Txt(
                                        if (mixing) "Not available while mixing, because the pages of both files are woven together."
                                        else "Each file gets a clickable entry in the bookmarks list that jumps to its first page.",
                                        Leaf.type.caption, c.textMuted, Modifier.padding(start = 30.dp),
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                                    LeafCheckbox(mixing, { state.mergeMix = it }, "Mix the pages of the two files instead of joining them", enabled = items.size == 2)
                                    Txt(
                                        if (items.size == 2) "For a stack scanned one side at a time: put the fronts in the top file and the backs in the bottom file. The result goes page 1 of the top file, then a page of the bottom file, and so on."
                                        else "Add exactly two files to use this.",
                                        Leaf.type.caption, c.textMuted, Modifier.padding(start = 30.dp),
                                    )
                                    if (mixing) {
                                        Column(Modifier.padding(start = 30.dp, top = LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                                            LeafCheckbox(state.mergeMixReverse, { state.mergeMixReverse = it }, "The bottom file runs backwards")
                                            Txt("Turn this on when the backs were scanned last page first, which is what happens when you flip the whole stack over.", Leaf.type.caption, c.textMuted, Modifier.padding(start = 30.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                                Txt("Pages from each file in turn", Leaf.type.body)
                                                LeafTextInput(state.mergeMixEach, { state.mergeMixEach = it.filter(Char::isDigit).take(3) }, Modifier.width(72.dp), placeholder = "1", error = null)
                                            }
                                        }
                                    }
                                }
                                Txt("Form fields that can be filled in are kept. A contents page, one page size for all pages and a footer with the file name are not in Leaf yet.", Leaf.type.caption, c.textMuted)
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        val why = when {
                            items.size < 2 -> "Add at least two files to merge."
                            total == null -> "Fix the page ranges marked in red first."
                            state.copyLimits.blocksAny(items.map { it.file }) -> CopyLimits.WHY
                            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                            else -> null
                        }
                        Txt(
                            why ?: "$total page${if (total == 1) "" else "s"} in the new file. The original files are not changed.",
                            Leaf.type.body, if (why == null) c.text else c.textMuted,
                        )
                        Row { LeafButton("Merge into one PDF", onMerge, kind = ButtonKind.Primary, icon = LeafIcons.CallMerge, enabled = why == null) }
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}
