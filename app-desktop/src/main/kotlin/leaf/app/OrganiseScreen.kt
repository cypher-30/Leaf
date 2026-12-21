package leaf.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

private val CELL_W = 150.dp

/** Wording for how many pages are chosen: "No pages selected", "1 page selected", "5 pages selected". */
internal fun selectedText(n: Int) = when (n) { 0 -> "No pages selected"; 1 -> "1 page selected"; else -> "$n pages selected" }

/**
 * The Organise page: every page as a picture. Choose pages (click, Ctrl-click, Shift-click), then turn, move, copy, delete or save them
 * as a new file; drag a page to a new place. Everything can be undone, and nothing reaches the file on disk until you save.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun OrganiseScreen(state: AppState, onInsertFile: () -> Unit, onExtract: () -> Unit, onReplaceFile: () -> Unit = {}, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val doc = state.doc ?: return
    val n = doc.view.pageCount
    state.revision // refresh after every edit
    val sel = state.selection
    val idle = state.busy == null
    val has = sel.isNotEmpty()
    val density = LocalDensity.current
    val rects = remember { mutableStateMapOf<Int, Rect>() }
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val cursor = state.active?.cursor ?: 0
    LaunchedEffect(cursor) { if (cursor in 0 until n) { val shown = gridState.layoutInfo.visibleItemsInfo; if (shown.none { it.index == cursor }) gridState.animateScrollToItem(cursor) } }
    LaunchedEffect(rects.size, sel.size) { state.organiseColumns = rects.values.map { it.top.toInt() }.groupingBy { it }.eachCount().values.maxOrNull() ?: 1 }
    var dropBefore by remember { mutableStateOf<Int?>(null) }

    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back to reading", { state.closeOrganise() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack)
            Txt("Organise pages", Leaf.type.heading)
            Txt(doc.sourceName + if (doc.dirty) "  (not saved)" else "", Leaf.type.label, c.textMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            LeafIconButton(LeafIcons.Undo, "Undo (Ctrl+Z)", { state.undo() }, enabled = doc.canUndo && idle)
            LeafIconButton(LeafIcons.Redo, "Redo (Ctrl+Y)", { state.redo() }, enabled = doc.canRedo && idle)
            LeafIconButton(LeafIcons.Save, "Save (Ctrl+S)", { state.save() }, enabled = doc.dirty && idle)
            LeafBadge("$n page${if (n == 1) "" else "s"}")
        }
        Column(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Txt(selectedText(sel.size), Leaf.type.label, if (has) c.text else c.textMuted, Modifier.padding(end = LeafSpace.s3.dp))
                LeafButton("Turn left", { state.turnSelection(-90) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateLeft, enabled = has && idle)
                LeafButton("Turn right", { state.turnSelection(90) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateRight, enabled = has && idle)
                LeafButton("Earlier", { state.nudgeSelection(-1) }, kind = ButtonKind.Secondary, icon = LeafIcons.ArrowBack, enabled = has && idle)
                LeafButton("Later", { state.nudgeSelection(1) }, kind = ButtonKind.Secondary, icon = LeafIcons.ChevronRight, enabled = has && idle)
                LeafButton("Copy", { state.duplicateSelection() }, kind = ButtonKind.Secondary, icon = LeafIcons.ContentCopy, enabled = has && idle)
                LeafButton("Crop or resize...", { state.openSizeFor(sel) }, kind = ButtonKind.Secondary, icon = LeafIcons.Crop, enabled = has && idle)
                LeafButton("Save as new PDF", onExtract, kind = ButtonKind.Secondary, icon = LeafIcons.Save, enabled = has && idle)
                LeafButton("Replace with pages from a PDF...", onReplaceFile, kind = ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = has && idle)
                LeafButton("Delete", { state.deleteSelection() }, kind = ButtonKind.Danger, icon = LeafIcons.Delete, enabled = has && idle)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                LeafButton("Add a blank page", { state.insertBlank() }, kind = ButtonKind.Quiet, icon = LeafIcons.Add, enabled = idle)
                LeafButton("Add pages from another PDF", onInsertFile, kind = ButtonKind.Quiet, icon = LeafIcons.PictureAsPdf, enabled = idle)
                LeafButton("Reverse the order", { state.reversePages() }, kind = ButtonKind.Quiet, icon = LeafIcons.SwapHoriz, enabled = n > 1 && idle)
                LeafButton("Find blank pages", { state.findBlankPages() }, kind = ButtonKind.Quiet, icon = LeafIcons.Search, enabled = idle)
                LeafButton("Find sideways or upside-down pages", { state.findSidewaysPages() }, kind = ButtonKind.Quiet, icon = LeafIcons.RotateRight, enabled = idle)
                val tab = state.active
                if (tab != null && tab.uprightTurns.isNotEmpty() && tab.uprightFor == tab.doc.revision)
                    LeafButton("Turn them upright (${tab.uprightTurns.size})", { state.turnFoundUpright() }, kind = ButtonKind.Primary, icon = LeafIcons.RotateRight, enabled = idle)
                LeafButton("Select all", { state.selectAllPages() }, kind = ButtonKind.Quiet, enabled = sel.size < n)
                LeafButton("Clear", { state.clearSelection() }, kind = ButtonKind.Quiet, enabled = has)
            }
            val busy = state.busy
            Txt(
                when {
                    busy != null -> "Leaf is ${busy.replaceFirstChar { it.lowercase() }}."
                    !has -> "Click a page to choose it. Ctrl-click chooses more, Shift-click chooses a run. Drag a page to move it, or right-click it for more. New pages and blank pages go after the last chosen page."
                    else -> "Drag a chosen page to move all chosen pages. Nothing changes the file on disk until you save; Undo reverses any step."
                },
                Leaf.type.caption, c.textMuted,
            )
            state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(CELL_W + LeafSpace.s5.dp), Modifier.weight(1f).fillMaxWidth(), state = gridState,
            contentPadding = PaddingValues(LeafSpace.s6.dp), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp),
        ) {
            items((0 until n).toList(), key = { it }) { i ->
                val chosen = i in sel
                val s = doc.view.pageSize(i)
                val wPx = pagePx(CELL_W, density.density)
                DisposableEffect(i) { onDispose { rects.remove(i) } }
                var accum by remember(i) { mutableStateOf(Offset.Zero) }
                var menuAt by remember(i) { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
                LaunchedEffect(state.menuRequest) { if (state.menuRequest == i && state.organiseOpen) { menuAt = androidx.compose.ui.unit.IntOffset(24, 24); state.menuRequest = null } }
                Column(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { rects[i] = Rect(it.positionInRoot(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }
                        .alpha(if (dragFrom == i) 0.5f else 1f)
                        .semantics { contentDescription = "Page ${i + 1}${if (chosen) ", chosen" else ""}"; selected = chosen },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
                ) {
                    Box(Modifier.width(CELL_W).onSecondaryClick(i) { if (i !in state.selection) state.selectPage(i); menuAt = androidx.compose.ui.unit.IntOffset(it.x.toInt(), it.y.toInt()) }) {
                        menuAt?.let { ContextMenu(it, organisePageMenu(state, onExtract, onReplaceFile), "Page ${i + 1} menu") { menuAt = null } }
                        PageImage(
                            state, i, wPx,
                            Modifier.width(CELL_W).height((maxOf(1, (wPx * s.heightPt / s.widthPt).toInt()) / density.density).dp)
                                .clip(RoundedCornerShape(LeafRadius.xs.dp))
                                .border(if (chosen) 3.dp else 1.dp, if (chosen) c.accent else c.border, RoundedCornerShape(LeafRadius.xs.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .pointerInput(i) {
                                    // a plain click chooses; the modifier keys are read from the press so Ctrl and Shift work
                                    awaitPointerEventScope {
                                        while (true) {
                                            val e = awaitPointerEvent()
                                            if (e.type == PointerEventType.Release && e.changes.all { !it.isConsumed } && dragFrom == null) {
                                                state.selectPage(i, e.keyboardModifiers.isCtrlPressed, e.keyboardModifiers.isShiftPressed)
                                            }
                                        }
                                    }
                                }
                                .pointerInput(i, n) {
                                    detectDragGestures(
                                        onDragStart = { off ->
                                            if (i !in state.selection) state.selectPage(i)
                                            dragFrom = i; accum = off
                                        },
                                        onDragEnd = { dropBefore?.let { state.moveSelectionBefore(it) }; dragFrom = null; dropBefore = null },
                                        onDragCancel = { dragFrom = null; dropBefore = null },
                                    ) { change, drag ->
                                        change.consume(); accum += drag
                                        val origin = rects[i]?.topLeft ?: Offset.Zero
                                        val p = origin + accum
                                        val hit = rects.entries.firstOrNull { it.value.contains(p) }
                                        dropBefore = hit?.let { (k, r) -> if (p.x < r.center.x) k else k + 1 }
                                    }
                                },
                            priority = RenderPriority.Thumbnail,
                        )
                        if (dropBefore == i && dragFrom != null) Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(CELL_W * (s.heightPt / s.widthPt)).background(c.accent))
                        if (dropBefore == i + 1 && dragFrom != null) Box(Modifier.align(Alignment.CenterEnd).width(4.dp).height(CELL_W * (s.heightPt / s.widthPt)).background(c.accent))
                    }
                    Txt("${i + 1}", Leaf.type.caption, if (chosen) c.text else c.textMuted)
                }
            }
        }
    }
}
