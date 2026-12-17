package leaf.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import leaf.pdf.OutlineChange
import leaf.pdf.OutlineEdit
import leaf.pdf.OutlineItem
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** Widest page (in pixels) that is rendered ahead of time; beyond this only the visible page is rendered. */
private const val MAX_PREFETCH_WIDTH_PX = 2400

private class Shown(val revision: Int, val image: ImageBitmap)

/**
 * One rendered page, cached by revision, page and width. Renders go through the state's render queue: a page that scrolls
 * out of sight before its turn is never rendered. While a new size is rendering (after zooming) the previous picture of the
 * same document version stays on screen, stretched, instead of flashing empty.
 */
@Composable
fun PageImage(
    state: AppState, index: Int, widthPx: Int, modifier: Modifier = Modifier, links: Boolean = false,
    priority: RenderPriority = RenderPriority.Visible,
) {
    state.doc ?: return
    val revision = state.revision
    val key = "$revision:$index:$widthPx"
    var shown by remember { mutableStateOf<Shown?>(null) }
    LaunchedEffect(key) {
        val hit = state.cache.get(key)
        val img = hit ?: state.renderQueue.request(key, index, widthPx, priority)
        if (img != null) shown = Shown(revision, img)
    }
    // After an edit that only changes notes the last picture stays up (state.softFrom) until the new one is ready, instead of a blank page.
    val img = state.cache.get(key) ?: shown?.takeIf { it.revision == revision || it.revision == state.softFrom }?.image
    val fresh = state.cache.get(key) != null || shown?.revision == revision
    if (links && index == 0 && img != null) LaunchedEffect(Unit) { state.noteFirstPage() }
    Box(modifier.background(Leaf.colors.page)) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        if (links) SearchHighlightLayer(state, index)
        if (links && state.noteTool == null && !state.formOpen && !state.signOpen && !state.addPictureOpen && !state.stampsOpen && !state.redactOpen && !state.editTextOpen && !state.linksEditing && !state.eraseEditing && !state.imagesEditing && !state.formBuilding && !state.certPlacing && !state.readBoxEditing && !state.measureEditing && !state.tableMarking) PageLinkLayer(state, index)
        if (links) NoteLayer(state, index, fresh)
        if (links) FormLayer(state, index, fresh)
        if (links) SignLayer(state, index)
        if (links) RedactLayer(state, index)
        if (links) LinkEditLayer(state, index)
        if (links) EraseLayer(state, index)
        if (links) ImagesLayer(state, index)
        if (links) FormBuildLayer(state, index)
        if (links) CertifyLayer(state, index)
        if (links) ReadBoxLayer(state, index)
        if (links) TagLayer(state, index)
        if (links) MeasureLayer(state, index)
        if (links) CropPreviewLayer(state, index)
        if (links) TextEditLayer(state, index)
        if (links) PictureEditLayer(state, index, fresh)
    }
}

/** A page box width in whole screen pixels: the size its picture is rendered at. Rounded, never cut, so the box and the picture agree. */
internal fun pagePx(w: Dp, density: Float): Int = Math.round(w.value * density).coerceAtLeast(1)

/** What every layout needs to place a page: the rows, and the size of each page in a row. */
private class LayoutEnv(
    val rows: List<List<Int>>, val sizes: (Int) -> List<Pair<Dp, Dp>>, val density: Float,
    val pad: Dp, val gap: Dp, val maxWidth: Dp, val maxHeight: Dp, val contentW: Dp,
) {
    fun sizeOf(page: Int): Pair<Dp, Dp> { val r = rows[rowOfPage(rows, page)]; return sizes(rowOfPage(rows, page))[r.indexOf(page).coerceAtLeast(0)] }
    fun widthPx(page: Int) = pagePx(sizeOf(page).first, density)
}

/** One page of the reader with its right-click menu. */
@Composable
private fun ReaderPage(state: AppState, i: Int, w: Dp, h: Dp, widthPx: Int) {
    var menuAt by remember(i) { mutableStateOf<IntOffset?>(null) }
    LaunchedEffect(state.menuRequest) { if (state.menuRequest == i && !state.organiseOpen) { menuAt = IntOffset(24, 24); state.menuRequest = null } }
    Box(Modifier.onSecondaryClick(i) { menuAt = it.round() }) {
        PageImage(
            state, i, widthPx,
            (if (PageProbe.enabled) Modifier.onGloballyPositioned { c -> val o = c.positionInRoot(); PageProbe.pages[i] = PageProbe.Placed(o.x, o.y, c.size.width, c.size.height, widthPx) } else Modifier)
                .width(w).height(h).shadow(if (Leaf.colors.isDark) 0.dp else 3.dp, RoundedCornerShape(2.dp)).border(1.dp, Leaf.colors.border),
            links = true,
        )
        menuAt?.let { ContextMenu(it, readerPageMenu(state, i), "Page ${i + 1} menu") { menuAt = null } }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PageScroller(state: AppState, listState: LazyListState, modifier: Modifier = Modifier) {
    val view = state.doc!!.view.also { state.revision }  // the read makes a changed page size or count (Combine pages, Crop and resize) show at once
    val density = LocalDensity.current
    val layout = state.pageLayout
    val cover = state.coverAlone
    val rows = remember(layout, cover, view.pageCount) { pageRows(layout, view.pageCount, cover) }
    BoxWithConstraints(
        modifier.background(Leaf.colors.canvas).onPointerEvent(PointerEventType.Scroll) { ev ->
            if (ev.keyboardModifiers.isCtrlPressed) {
                val dy = ev.changes.first().scrollDelta.y
                state.zoom = (state.zoom * (if (dy < 0) 1.1f else 1f / 1.1f)).coerceIn(0.25f, 5f)
                ev.changes.forEach { it.consume() }
            }
        },
    ) {
        val pad = if (state.fullscreen) LeafSpace.s4.dp else LeafSpace.s7.dp
        val gap = LeafSpace.s5.dp
        val availW = (maxWidth - pad * 2).coerceAtLeast(120.dp)
        val availH = (maxHeight - pad * 2).coerceAtLeast(120.dp)
        val zoom = state.zoom
        // Each page box is a whole number of screen pixels, and exactly the size of the picture PDFium makes for it (same rounding
        // as the engine), so the picture is drawn 1:1 and text stays as sharp as in a browser. A box one pixel off stretched every page.
        val px = density.density
        val sizes = { r: Int ->
            rowSizes(rows[r].map { val s = view.pageSize(it); s.widthPt / s.heightPt }, layout.columns, availW.value, if (layout.paged) availH.value else null, zoom, gap.value)
                .mapIndexed { k, (w, _) ->
                    val s = view.pageSize(rows[r][k])
                    val wPx = Math.round(w * px).coerceAtLeast(1)
                    val hPx = maxOf(1, (wPx * s.heightPt / s.widthPt).toInt())
                    (wPx / px).dp to (hPx / px).dp
                }
        }
        val env = LayoutEnv(rows, sizes, density.density, pad, gap, maxWidth, maxHeight, maxOf(maxWidth, availW * zoom + pad * 2))
        // Pages ahead of time: once the pages on screen are done, the next ones. Skipped when zoomed in far: those bitmaps are huge.
        val revision = state.revision
        if (layout.paged) {
            val r = rowOfPage(rows, state.currentPage)
            LaunchedEffect(r, zoom, revision, rows) {
                if (rows[r].any { env.widthPx(it) > MAX_PREFETCH_WIDTH_PX }) return@LaunchedEffect
                coroutineScope { listOf(r + 1, r - 1).filter { it in rows.indices }.flatMap { rows[it] }.forEach { p -> launch { state.renderQueue.request("$revision:$p:${env.widthPx(p)}", p, env.widthPx(p), RenderPriority.Ahead) } } }
            }
            PagedRows(state, env, r)
        } else {
            LaunchedEffect(listState, zoom, revision, rows) {
                if (rows.isEmpty() || env.widthPx(rows[0][0]) > MAX_PREFETCH_WIDTH_PX) return@LaunchedEffect
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.let { it.firstOrNull()?.index to it.lastOrNull()?.index } }
                    .collectLatest { (first, last) ->
                        if (first == null || last == null) return@collectLatest
                        val targets = listOf(last + 1, last + 2, first - 1).filter { it in rows.indices }.flatMap { rows[it] }
                        coroutineScope { targets.forEach { p -> launch { state.renderQueue.request("$revision:$p:${env.widthPx(p)}", p, env.widthPx(p), RenderPriority.Ahead) } } }
                    }
            }
            ScrollingRows(state, listState, env)
        }
    }
}

@Composable
private fun ScrollingRows(state: AppState, listState: LazyListState, env: LayoutEnv) {
    val rows = env.rows
    val hs = rememberScrollState()
    // Wheel glides and middle-button autoscroll, like a browser (ReaderScroll.kt)
    val scroller = rememberReaderScroller(listState, hs, state.reduceMotion) { state.stopAutoScroll = it }
    Box(Modifier.fillMaxSize().readerScrolling(scroller).autoScrollPointer(scroller)) {
    Box(Modifier.fillMaxSize().horizontalScroll(hs)) {
        LazyColumn(
            Modifier.width(env.contentW).fillMaxHeight(), state = listState,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(vertical = env.pad),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp),
        ) {
            itemsIndexed(rows) { r, row ->
                val sz = env.sizes(r)
                Row(horizontalArrangement = Arrangement.spacedBy(env.gap), verticalAlignment = Alignment.CenterVertically) {
                    row.forEachIndexed { k, p -> ReaderPage(state, p, sz[k].first, sz[k].second, pagePx(sz[k].first, env.density)) }
                }
            }
        }
    }
    AutoScrollMark(scroller)
    }
    LaunchedEffect(state.scrollNudge) { state.scrollNudge?.let { listState.scrollBy(it); state.scrollNudge = null } }
    LaunchedEffect(listState, rows) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { state.currentPage = rows.getOrNull(it)?.firstOrNull() ?: 0 }
    }
    LaunchedEffect(state.scrollRequest) {
        state.scrollRequest?.let { request ->
            if (rows.isEmpty()) { state.scrollRequest = null; return@let }
            val page = request.coerceIn(0, state.doc!!.view.pageCount - 1)
            val row = rowOfPage(rows, page)
            val fraction = state.scrollFraction
            listState.scrollToItem(row)
            if (fraction > 0f) {
                // Bring the part of the page the request points at (a search hit) into the upper third of the window.
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.index == row }
                if (item != null) listState.scrollToItem(row, (fraction * item.size - info.viewportSize.height / 3f).toInt().coerceAtLeast(0))
            }
            state.scrollRequest = null
        }
    }
}

/** One page or spread at a time, fitted to the window. Scrolling past its edge (wheel) or Page Down / Page Up turns to the next or previous one. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PagedRows(state: AppState, env: LayoutEnv, r: Int) {
    val vs = rememberScrollState()
    val hs = rememberScrollState()
    var lastTurn by remember { mutableStateOf(0L) }
    val sz = env.sizes(r)
    LaunchedEffect(r) { vs.scrollTo(0); hs.scrollTo(0) }
    LaunchedEffect(state.scrollNudge) { state.scrollNudge?.let { vs.scrollBy(it); state.scrollNudge = null } }
    LaunchedEffect(state.scrollRequest) {
        state.scrollRequest?.let { request ->
            val page = request.coerceIn(0, state.doc!!.view.pageCount - 1)
            val fraction = state.scrollFraction
            state.currentPage = page
            state.scrollRequest = null
            if (fraction > 0f) {
                withFrameNanos { }; withFrameNanos { }
                vs.scrollTo((fraction * (vs.maxValue + vs.viewportSize) - vs.viewportSize / 3f).toInt().coerceIn(0, vs.maxValue))
            }
        }
    }
    Box(
        Modifier.fillMaxSize().onPointerEvent(PointerEventType.Scroll) { ev ->
            val ch = ev.changes.first()
            if (!ev.keyboardModifiers.isCtrlPressed && !ch.isConsumed && ch.scrollDelta.y != 0f) {
                val now = System.currentTimeMillis()
                if (now - lastTurn > 350) { lastTurn = now; state.pageStep(if (ch.scrollDelta.y > 0) 1 else -1) }
                ev.changes.forEach { it.consume() }
            }
        }.verticalScroll(vs).horizontalScroll(hs),
    ) {
        Box(Modifier.defaultMinSize(minWidth = env.maxWidth, minHeight = env.maxHeight).padding(env.pad), contentAlignment = Alignment.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(env.gap), verticalAlignment = Alignment.CenterVertically) {
                env.rows[r].forEachIndexed { k, p -> ReaderPage(state, p, sz[k].first, sz[k].second, pagePx(sz[k].first, env.density)) }
            }
        }
    }
}

@Composable
fun ThumbnailPanel(state: AppState, modifier: Modifier = Modifier) {
    val view = state.doc!!.view.also { state.revision }  // the read makes a changed page size or count (Combine pages, Crop and resize) show at once
    val density = LocalDensity.current
    val ls = rememberLazyListState()
    LazyColumn(
        modifier, state = ls, horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp),
    ) {
        itemsIndexed(List(view.pageCount) { it }) { i, _ ->
            val sel = i == state.currentPage
            val s = view.pageSize(i)
            val w = 140.dp
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                val wPx = pagePx(w, density.density)
                PageImage(
                    state, i, wPx,
                    Modifier.width(w).height((maxOf(1, (wPx * s.heightPt / s.widthPt).toInt()) / density.density).dp)
                        .border(if (sel) 2.dp else 1.dp, if (sel) Leaf.colors.accent else Leaf.colors.border, RoundedCornerShape(LeafRadius.xs.dp))
                        .clickable { state.goToPage(i) },
                    priority = RenderPriority.Thumbnail,
                )
                Txt("${i + 1}", Leaf.type.caption, if (sel) Leaf.colors.text else Leaf.colors.textMuted)
            }
        }
    }
    LaunchedEffect(state.currentPage) { if (state.currentPage in 0 until view.pageCount) ls.animateScrollToItem(state.currentPage) }
}

@Composable
fun ContentsPanel(state: AppState, modifier: Modifier = Modifier, startEditing: Boolean = false, startChosen: List<Int>? = null) {
    val outline = remember(state.revision) { state.doc!!.view.outline() }
    val expanded = remember(state.revision) { mutableStateMapOf<String, Boolean>() }
    var editing by remember { mutableStateOf(startEditing) }
    var chosen by remember { mutableStateOf(startChosen) }
    var typed by remember { mutableStateOf("") }
    val idle = state.busy == null
    val pageCount = state.doc!!.view.pageCount
    val chosenItem = chosen?.let { OutlineEdit.find(outline, it) }
    // A choice that no longer exists (after Undo, or another file's list) is dropped
    LaunchedEffect(outline, chosen) { if (chosen != null && chosenItem == null) chosen = null }
    LaunchedEffect(chosenItem?.title, chosen) { typed = chosenItem?.title ?: "" }
    fun apply(change: OutlineChange?) { if (change != null) { chosen = change.path; state.setContents(change.items) } }
    val rows = ArrayList<Triple<String, Int, OutlineItem>>()
    fun walk(items: List<OutlineItem>, depth: Int, path: String) {
        items.forEachIndexed { n, it ->
            val p = "$path/$n"
            rows += Triple(p, depth, it)
            if (expanded[p] != false) walk(it.children, depth + 1, p)
        }
    }
    walk(outline, 0, "")
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(if (editing) "Editing the contents list" else "Contents", Leaf.type.label, Leaf.colors.textMuted, Modifier.weight(1f))
            LeafButton(if (editing) "Done" else "Edit", { editing = !editing; if (!editing) chosen = null }, kind = ButtonKind.Quiet, icon = if (editing) LeafIcons.Check else LeafIcons.Edit, enabled = idle || editing)
        }
        if (editing) {
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s3.dp),
                horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
            ) {
                LeafButton("Add this page", { apply(OutlineEdit.add(outline, chosen, "Page ${state.currentPage + 1}", state.currentPage)) }, kind = ButtonKind.Secondary, icon = LeafIcons.Add, enabled = idle)
                LeafIconButton(LeafIcons.ExpandLess, "Move the chosen entry up", { apply(OutlineEdit.move(outline, chosen ?: return@LeafIconButton, -1)) }, enabled = idle && chosen?.let { OutlineEdit.move(outline, it, -1) } != null)
                LeafIconButton(LeafIcons.ExpandMore, "Move the chosen entry down", { apply(OutlineEdit.move(outline, chosen ?: return@LeafIconButton, 1)) }, enabled = idle && chosen?.let { OutlineEdit.move(outline, it, 1) } != null)
                LeafButton("Make a sub-entry", { apply(OutlineEdit.indent(outline, chosen ?: return@LeafButton)) }, kind = ButtonKind.Quiet, enabled = idle && chosen?.let { OutlineEdit.indent(outline, it) } != null)
                LeafButton("Move out", { apply(OutlineEdit.outdent(outline, chosen ?: return@LeafButton)) }, kind = ButtonKind.Quiet, enabled = idle && chosen?.let { OutlineEdit.outdent(outline, it) } != null)
                LeafButton("Delete", { apply(OutlineEdit.delete(outline, chosen ?: return@LeafButton)) }, kind = ButtonKind.Danger, icon = LeafIcons.Delete, enabled = idle && chosen != null)
            }
            if (chosenItem != null) {
                Column(Modifier.fillMaxWidth().padding(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafTextInput(typed, { typed = it }, Modifier.fillMaxWidth(), placeholder = "Name of this entry")
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                        LeafButton("Rename", { apply(OutlineEdit.rename(outline, chosen ?: return@LeafButton, typed.trim())) }, kind = ButtonKind.Secondary, enabled = idle && typed.trim().isNotEmpty() && typed.trim() != chosenItem.title)
                        LeafButton("Point to this page", { apply(OutlineEdit.retarget(outline, chosen ?: return@LeafButton, state.currentPage)) }, kind = ButtonKind.Secondary, enabled = idle && chosenItem.pageIndex != state.currentPage)
                    }
                    Txt("Now: ${chosenItem.pageIndex?.let { "page ${it + 1}" } ?: "no page"}. \"Point to this page\" uses the page you are reading (page ${state.currentPage + 1} of $pageCount).", Leaf.type.caption, Leaf.colors.textMuted)
                }
            } else {
                Txt(
                    if (outline.isEmpty()) "There are no entries yet. Go to a page, then press Add this page."
                    else "Click an entry to rename it, move it or delete it. Add this page puts a new entry after the chosen one. Undo reverses any change.",
                    Leaf.type.caption, Leaf.colors.textMuted, Modifier.padding(LeafSpace.s3.dp),
                )
            }
        }
        if (outline.isEmpty()) {
            if (!editing) Box(Modifier.padding(LeafSpace.s6.dp)) { Txt("This PDF has no contents list. Press Edit to make one.", Leaf.type.body, Leaf.colors.textMuted) }
            return@Column
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(LeafSpace.s3.dp)) {
            itemsIndexed(rows) { _, (path, depth, item) ->
                val here = path.split('/').filter { it.isNotEmpty() }.map { it.toInt() }
                val isChosen = editing && chosen == here
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(LeafRadius.sm.dp))
                        .then(if (isChosen) Modifier.border(2.dp, Leaf.colors.accent, RoundedCornerShape(LeafRadius.sm.dp)) else Modifier)
                        .focusVisible().clickable(enabled = editing || item.pageIndex != null) { if (editing) chosen = here; item.pageIndex?.let { state.goToPage(it) } }
                        .padding(start = (LeafSpace.s3 + depth * LeafSpace.s6).dp, top = LeafSpace.s3.dp, bottom = LeafSpace.s3.dp, end = LeafSpace.s3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
                ) {
                    if (item.children.isNotEmpty()) {
                        val open = expanded[path] != false
                        Icon(
                            if (open) LeafIcons.ExpandMore else LeafIcons.ChevronRight, if (open) "Collapse" else "Expand",
                            Modifier.size(18.dp).clickable { expanded[path] = !open }, tint = Leaf.colors.textMuted,
                        )
                    } else Spacer(Modifier.size(18.dp))
                    Txt(item.title.ifBlank { "(untitled)" }, Leaf.type.body, modifier = Modifier.weight(1f))
                    item.pageIndex?.let { Txt("${it + 1}", Leaf.type.caption, Leaf.colors.textMuted) }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Reader(state: AppState, onHome: () -> Unit, onOpen: () -> Unit, onSaveCopy: () -> Unit) {
    val c = Leaf.colors
    val doc = state.doc ?: return
    val docTab = state.active ?: return
    // Each tab remembers where its page list was scrolled to, so coming back puts you in the same place.
    val listState = rememberLazyListState(docTab.scrollIndex, docTab.scrollOffset)
    LaunchedEffect(listState) { snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collect { (i, o) -> docTab.scrollIndex = i; docTab.scrollOffset = o } }
    var tab by remember { mutableStateOf(0) }
    val widthDp = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density
    // While Leaf works in the background the buttons that change the document are off; the notice only appears if it takes a while.
    val idle = state.busy == null
    var showBusy by remember { mutableStateOf(false) }
    LaunchedEffect(state.busy) { showBusy = false; if (state.busy != null) { delay(300); showBusy = true } }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        // One calm toolbar, like a browser's PDF viewer: the file on the left, page and zoom in the middle, the tools people use
        // most on the right, and everything else in More (and in Ctrl+K). It stays on one line from the smallest window up.
        if (state.readingView && !state.fullscreen) ReadingBar(state, onHome)
        else if (!state.fullscreen) ReaderToolbar(state, doc, widthDp, idle, onOpen, onSaveCopy)
        if (!state.fullscreen) state.message?.let { m ->
            LeafBanner(m.title, m.body, if (m.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth().padding(LeafSpace.s4.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize()) {
                val panelShown = state.active?.let { it.panel != null && !it.panelHidden } == true && !state.readingView
                val showPages = !state.fullscreen && !state.readingView && widthDp >= NARROW_DP && !state.pagesPanelHidden && !(panelShown && widthDp < PANEL_ROOMY_DP) && state.sideTab == null
                if (!state.fullscreen && !state.readingView && widthDp >= NARROW_DP && state.pagesPanelHidden) SideStrip(
                    LeafIcons.ChevronRight, "Show the page list and contents", { state.pagesPanelHidden = false }, Modifier.fillMaxHeight(), left = true,
                )
                if (showPages) Column(Modifier.width(220.dp).fillMaxHeight().background(c.surface).border(1.dp, c.border)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
                        LeafTab("Pages", tab == 0) { tab = 0 }
                        LeafTab("Contents", tab == 1) { tab = 1 }
                        Spacer(Modifier.weight(1f))
                        LeafIconButton(LeafIcons.ChevronLeft, "Hide the page list to see more of the page", { state.pagesPanelHidden = true })
                    }
                    if (tab == 0) ThumbnailPanel(state, Modifier.weight(1f).fillMaxWidth())
                    else ContentsPanel(state, Modifier.weight(1f).fillMaxWidth())
                }
                PageScroller(state, listState, Modifier.weight(1f).fillMaxHeight())
                // F004: a second open file beside this one, to read only (not in full screen or the reading view, nor when the window is narrow)
                val side = state.sideTab
                if (side != null && !state.fullscreen && !state.readingView && widthDp >= NARROW_DP) SidePane(state, side, Modifier.weight(1f).fillMaxHeight())
                if (!state.fullscreen && !state.readingView && state.active?.let { it.panel != null && it.panelHidden } == true) SideStrip(
                    LeafIcons.ChevronLeft, "Show the ${state.active?.panel?.label ?: "tool"} panel again", { state.showPanelAgain() }, Modifier.fillMaxHeight(), left = false,
                )
                if (!state.fullscreen && !state.readingView && state.active?.panelHidden != true) when (state.active?.panel) {
                    ToolPanel.Find -> FindPanel(state)
                    ToolPanel.Notes -> NotesPanel(state)
                    ToolPanel.Form -> FormPanel(state)
                    ToolPanel.Sign -> SignPanel(state)
                    ToolPanel.Redact -> RedactPanel(state)
                    ToolPanel.EditText -> EditTextPanel(state)
                    ToolPanel.Picture -> AddPicturePanel(state)
                    ToolPanel.Details -> DetailsPanel(state)
                    ToolPanel.Sanitise -> SanitisePanel(state)
                    ToolPanel.Flatten -> FlattenPanel(state)
                    ToolPanel.Marks -> MarksPanel(state)
                    ToolPanel.Size -> SizePanel(state)
                    ToolPanel.Links -> LinksPanel(state)
                    ToolPanel.Stamps -> StampsPanel(state)
                    ToolPanel.Erase -> ErasePanel(state)
                    ToolPanel.Images -> ImagesPanel(state)
                    ToolPanel.FormBuild -> FormBuildPanel(state)
                    ToolPanel.Certify -> CertifyPanel(state)
                    ToolPanel.Combine -> CombinePanel(state)
                    ToolPanel.ReadBox -> ReadBoxPanel(state)
                    ToolPanel.Compare -> ComparePanel(state)
                    ToolPanel.Attach -> AttachPanel(state)
                    ToolPanel.Summary -> SummaryPanel(state)
                    ToolPanel.Measure -> MeasurePanel(state)
                    ToolPanel.Access -> AccessPanel(state)
                    ToolPanel.Speech -> SpeechPanel(state)
                    null -> {}
                }
            }
            if (state.fullscreen) FullscreenBar(state, Modifier.align(Alignment.BottomCenter).padding(LeafSpace.s5.dp))
            if (showBusy) state.busy?.let {
                LeafBanner("$it...", "Leaf is working on this. You can keep reading while it finishes.", BannerKind.Info,
                    Modifier.align(Alignment.TopCenter).padding(LeafSpace.s5.dp).widthIn(max = 520.dp))
            }
        }
    }
}

/** Window widths (dp) at which the toolbar hands things to More so it never wraps: under ROOMY the less used tools, under NARROW also Fit and Turn. */
private const val TOOLBAR_ROOMY_DP = 1000
private const val TOOLBAR_NARROW_DP = 760

@Composable
private fun ReaderToolbar(state: AppState, doc: leaf.pdf.PdfDocument, widthDp: Float, idle: Boolean, onOpen: () -> Unit, onSaveCopy: () -> Unit) {
    val c = Leaf.colors
    val roomy = widthDp >= TOOLBAR_ROOMY_DP
    val narrow = widthDp < TOOLBAR_NARROW_DP
    var moreOpen by remember { mutableStateOf(System.getenv("LEAF_SHOT_MORE") != null) } // the env opens it for a screenshot only
    Row(
        Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp),
    ) {
        // Left: the page list and the file
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            if (widthDp >= NARROW_DP) LeafIconButton(
                LeafIcons.Menu, if (state.pagesPanelHidden) "Show the page list and contents" else "Hide the page list to see more of the page",
                { state.pagesPanelHidden = !state.pagesPanelHidden }, selected = !state.pagesPanelHidden,
            )
            if (roomy) Txt(doc.sourceName, Leaf.type.label, modifier = Modifier.weight(1f, fill = false).widthIn(max = 260.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (doc.dirty) LeafBadge("Not saved", BadgeKind.Warning)
        }
        // Middle: where you are and how big
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            val pageBox = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(state.pageBoxAsk) { if (state.pageBoxAsk > 0) runCatching { pageBox.requestFocus() } }
            if (!narrow) Txt("Page", Leaf.type.caption, c.textMuted, Modifier.padding(end = LeafSpace.s2.dp))
            LeafPageBox(state.currentPage + 1, doc.view.pageCount, { state.goToTypedPage(it) }, Modifier.padding(end = LeafSpace.s3.dp), short = narrow,
                focusRequester = pageBox, onFocus = { state.pageBoxFocused = it })
            LeafIconButton(LeafIcons.ZoomOut, "Zoom out (Ctrl+scroll)", { state.zoom = (state.zoom / 1.2f).coerceAtLeast(0.25f) })
            Txt("${(state.zoom * 100).toInt()}%", Leaf.type.label, c.textMuted, Modifier.width(44.dp))
            LeafIconButton(LeafIcons.ZoomIn, "Zoom in (Ctrl+scroll)", { state.zoom = (state.zoom * 1.2f).coerceAtMost(5f) })
            if (!narrow) LeafButton("Fit width", { state.zoom = 1f }, kind = ButtonKind.Quiet)
            if (!narrow) LeafIconButton(LeafIcons.RotateRight, "Turn this page right", { state.rotate() }, enabled = idle)
        }
        // Right: the tools used most, then More
        Spacer(Modifier.width(LeafSpace.s5.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            LeafIconButton(LeafIcons.Undo, "Undo (Ctrl+Z)", { state.undo() }, enabled = doc.canUndo && idle)
            LeafIconButton(LeafIcons.Redo, "Redo (Ctrl+Y)", { state.redo() }, enabled = doc.canRedo && idle)
            Spacer(Modifier.width(LeafSpace.s3.dp))
            LeafIconButton(LeafIcons.Search, "Find in this document (Ctrl+F)", { if (state.searchOpen) state.closeSearch() else state.openSearch() }, selected = state.searchOpen)
            LeafIconButton(LeafIcons.Highlighter, "Add notes: highlight, underline, comment and draw", { if (state.notesOpen) state.closeNotes() else state.openNotes() }, selected = state.notesOpen)
            if (roomy) LeafIconButton(LeafIcons.Signature, "Sign: add a picture of your signature", { if (state.signOpen) state.closeSign() else state.openSign() }, selected = state.signOpen)
            if (roomy) LeafIconButton(LeafIcons.Title, editTextHint(state), { state.cycleEditText() }, selected = state.editTextOpen)
            if (roomy) LeafIconButton(LeafIcons.Print, "Print (Ctrl+P)", { state.openPrint() })
            LeafIconButton(LeafIcons.Save, "Save (Ctrl+S)", { state.save() }, enabled = doc.dirty && idle)
            Box {
                LeafIconButton(LeafIcons.MoreHoriz, "More: open, save a copy, other tools, page layout, settings", { moreOpen = true }, selected = moreOpen)
                if (moreOpen) ContextMenu(IntOffset(0, 44), moreMenuItems(state, doc, idle, roomy, narrow, onOpen, onSaveCopy), "More menu") { moreOpen = false }
            }
            if (!narrow) PaletteButton(state, compact = true)
        }
    }
}

private fun editTextHint(state: AppState) = when (state.editTextStage) {
    EditTextStage.Off -> "Edit text: click a line on the page and change its words there"
    EditTextStage.OnPage, EditTextStage.Panel -> "Stop editing text and go back to reading (or press Esc)"
}

/** Everything the toolbar does not show. Tools that left the toolbar in a small window come first, so they are easy to find. */
internal fun moreMenuItems(
    state: AppState, doc: leaf.pdf.PdfDocument, idle: Boolean, roomy: Boolean, narrow: Boolean, onOpen: () -> Unit, onSaveCopy: () -> Unit,
): List<MenuItem> = buildList {
    if (!roomy) {
        add(MenuEntry("Sign", LeafIcons.Signature) { if (state.signOpen) state.closeSign() else state.openSign() })
        add(MenuEntry("Edit text", LeafIcons.Title) { state.cycleEditText() })
        add(MenuEntry("Print", LeafIcons.Print, "Ctrl+P") { state.openPrint() })
    }
    if (narrow) {
        add(MenuEntry("Fit width") { state.zoom = 1f })
        add(MenuEntry("Turn this page right", LeafIcons.RotateRight, enabled = idle) { state.rotate() })
    }
    if (!roomy || narrow) add(MenuDivider)
    add(MenuEntry("Open a PDF...", LeafIcons.FolderOpen, "Ctrl+O", enabled = idle) { onOpen() })
    add(MenuEntry("Save a copy...", LeafIcons.ContentCopy, "Ctrl+Shift+S", enabled = idle) { onSaveCopy() })
    add(MenuDivider)
    add(MenuEntry("Fill in a form", LeafIcons.Edit) { if (state.formOpen) state.closeForm() else state.openForm() })
    add(MenuEntry("Add picture", LeafIcons.Image) { if (state.addPictureOpen) state.closeAddPicture() else state.openAddPicture() })
    add(MenuEntry("Redact: black out private details", LeafIcons.Redact) { if (state.redactOpen) state.closeRedact() else state.openRedact() })
    add(MenuEntry("Organise pages", LeafIcons.GridView) { state.openOrganise() })
    add(MenuEntry("Delete this page", LeafIcons.Delete, enabled = doc.view.pageCount > 1 && idle, danger = true) { state.deletePage() })
    add(MenuDivider)
    add(MenuEntry("Reading view", LeafIcons.MenuBook, "Ctrl+Shift+R") { state.toggleReadingView() })
    addAll(layoutMenuItems(state))
    add(MenuDivider)
    add(MenuEntry("All tools and commands", LeafIcons.Search, "Ctrl+K") { state.openPalette() })
    add(MenuEntry("Settings", LeafIcons.Settings, "Ctrl+,") { state.settingsOpen = true })
}
