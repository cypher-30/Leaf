package leaf.phone

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.OutlineItem
import leaf.pdf.summaryLabel
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** A panel that rises over the pages: the contents list, the pages as small pictures, or the list of search matches. */
@Composable
fun SidePanel(r: ReaderState, panel: Panel, onPick: (Panel) -> Unit, onClose: () -> Unit, reduce: Boolean, title: String = "", onHold: (Int) -> Unit = {}) {
    val c = Leaf.colors
    Box(Modifier.fillMaxSize().background(c.scrim).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close the panel", onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(PANEL_HEIGHT).statusBarsPadding()
                .background(c.bg, RoundedCornerShape(topStart = LeafRadius.xl.dp, topEnd = LeafRadius.xl.dp))
                .clickable(remember { MutableInteractionSource() }, null) {} // taps inside stay inside
                .navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = LeafSpace.s4.dp, end = LeafSpace.s1.dp, top = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (panel == Panel.Results) Txt("Matches for “${r.query}”", Leaf.type.title, modifier = Modifier.weight(1f), maxLines = 1)
                else Segmented(listOf(Panel.Contents to "Contents", Panel.Pages to "Pages", Panel.Notes to "Notes"), panel, onPick, Modifier.weight(1f))
                IconBtn(LeafIcons.Close, "Close the panel", onClose)
            }
            val go = { page: Int -> r.goToPage(page, reduceMotion = reduce); onClose() }
            when (panel) {
                Panel.Contents -> ContentsList(r, go)
                Panel.Pages -> PagesGrid(r, go, onHold)
                Panel.Notes -> NotesList(r, title, go)
                Panel.Results -> ResultsList(r, onClose, reduce)
            }
        }
    }
}

private class Row1(val item: OutlineItem, val depth: Int, val key: String)

@Composable
private fun ContentsList(r: ReaderState, go: (Int) -> Unit) {
    val c = Leaf.colors
    val outline by produceState<List<OutlineItem>?>(null, r, r.version) { value = withContext(Dispatchers.IO) { runCatching { r.view.outline() }.getOrDefault(emptyList()) } }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val list = outline
    when {
        list == null -> Txt("Reading the contents list…", Leaf.type.body, c.textMuted, Modifier.padding(LeafSpace.s5.dp))
        list.isEmpty() -> Column(Modifier.padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            Txt("This file has no contents list.", Leaf.type.heading)
            Txt("A contents list (also called bookmarks) is made by the program that created the file. Use Pages to see every page instead.", Leaf.type.body, c.textMuted)
        }
        else -> {
            val rows = ArrayList<Row1>()
            fun walk(items: List<OutlineItem>, depth: Int, prefix: String) {
                items.forEachIndexed { i, it ->
                    val key = "$prefix/$i"; rows += Row1(it, depth, key)
                    if (it.children.isNotEmpty() && open[key] == true) walk(it.children, depth + 1, key)
                }
            }
            walk(list, 0, "")
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = LeafSpace.s2.dp)) {
                items(rows, key = { it.key }) { row ->
                    val here = row.item.pageIndex != null && row.item.pageIndex == r.currentPage
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp)
                            .background(if (here) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable(enabled = row.item.pageIndex != null, role = Role.Button) { row.item.pageIndex?.let(go) }
                            .padding(start = (LeafSpace.s4 + row.depth * LeafSpace.s6).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(row.item.title.ifBlank { "(no title)" }, if (row.depth == 0) Leaf.type.label else Leaf.type.body, modifier = Modifier.weight(1f).padding(vertical = LeafSpace.s2.dp), maxLines = 2)
                        row.item.pageIndex?.let { Txt("${it + 1}", Leaf.type.caption, c.textMuted, Modifier.padding(horizontal = LeafSpace.s3.dp)) }
                        if (row.item.children.isNotEmpty()) {
                            val isOpen = open[row.key] == true
                            IconBtn(if (isOpen) LeafIcons.ExpandLess else LeafIcons.ExpandMore, (if (isOpen) "Hide" else "Show") + " the parts of ${row.item.title}", { open[row.key] = !isOpen })
                        } else Box(Modifier.padding(end = LeafSpace.s10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PagesGrid(r: ReaderState, go: (Int) -> Unit, onHold: (Int) -> Unit) {
    val c = Leaf.colors
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = r.currentPage)
    // Small pictures for the last pages shown only: an 840-page scan would otherwise hold hundreds of MB
    val cache = remember(r) { object : LinkedHashMap<Int, ImageBitmap>(64, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, ImageBitmap>?) = size > THUMBS_KEPT } }
    LazyVerticalGrid(GridCells.Adaptive((LeafSpace.s10 * 2).dp), Modifier.fillMaxSize(), grid,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(LeafSpace.s4.dp),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        items(r.pageCount) { i ->
            val s = r.view.pageSize(i)
            val here = i == r.currentPage
            val img by produceState(cache[i], i) {
                if (value == null) value = withContext(Dispatchers.IO) { r.view.renderBitmap(i, THUMB_PX).asImageBitmap() }.also { cache[i] = it }
            }
            Column(
                Modifier.combinedClickable(role = Role.Button, onLongClickLabel = "Open the menu of page ${i + 1}", onLongClick = { onHold(i) }) { go(i) }.semantics { contentDescription = "Page ${i + 1}"; selected = here },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(s.widthPt / s.heightPt).background(c.page).border(if (here) 3.dp else 1.dp, if (here) c.accent else c.border)) {
                    img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                }
                Txt("${i + 1}", Leaf.type.caption, if (here) c.text else c.textMuted)
            }
        }
    }
}

@Composable
private fun ResultsList(r: ReaderState, onClose: () -> Unit, reduce: Boolean) {
    val c = Leaf.colors
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { if (r.current > 0) list.scrollToItem(r.current) }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = LeafSpace.s2.dp)) {
        itemsIndexed(r.hits) { k, h ->
            val m = h.match
            val text = buildAnnotatedString {
                append(m.snippet.substring(0, m.matchStart))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = c.searchHighlight, color = c.pageText)) { append(m.snippet.substring(m.matchStart, m.matchEnd)) }
                append(m.snippet.substring(m.matchEnd))
            }
            Column(
                Modifier.fillMaxWidth().background(if (k == r.current) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = Role.Button) { r.goToHit(k, reduce); onClose() }
                    .padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
                verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp),
            ) {
                Txt("Page ${h.page + 1}", Leaf.type.caption, c.textMuted)
                androidx.compose.foundation.text.BasicText(text, style = Leaf.type.body.copy(color = c.text), maxLines = 3)
            }
        }
        if (r.searching) item { Txt("Still looking… page ${r.searched + 1} of ${r.pageCount}", Leaf.type.caption, c.textMuted, Modifier.padding(LeafSpace.s5.dp)) }
    }
}

private const val PANEL_HEIGHT = 0.85f
private const val THUMB_PX = 240
private const val THUMBS_KEPT = 60

/** Kinds of note people look for together in the Notes list. */
private enum class NoteFilter(val label: String, val kinds: Set<leaf.pdf.NoteKind>?) {
    All("All", null),
    Comments("Comments", setOf(leaf.pdf.NoteKind.Comment, leaf.pdf.NoteKind.Text)),
    Marks("Marks", setOf(leaf.pdf.NoteKind.Highlight, leaf.pdf.NoteKind.Underline, leaf.pdf.NoteKind.Strike)),
    Drawings("Drawings", setOf(leaf.pdf.NoteKind.Drawing, leaf.pdf.NoteKind.Line, leaf.pdf.NoteKind.Arrow, leaf.pdf.NoteKind.Rectangle, leaf.pdf.NoteKind.Ellipse, leaf.pdf.NoteKind.Picture, leaf.pdf.NoteKind.Other)),
}

/**
 * Every note in the file, page by page: comments with their words, marked words with the words they cover, drawings and pictures by name.
 * A filter for the kind, a tap goes to the note's page, and the whole list can be shared or copied as plain text (the same summary as Windows).
 */
@Composable
private fun NotesList(r: ReaderState, title: String, go: (Int) -> Unit) {
    val c = Leaf.colors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val notes by produceState<List<leaf.pdf.NoteInfo>?>(null, r, r.version) { value = withContext(Dispatchers.IO) { runCatching { r.view.allNotes() }.getOrDefault(emptyList()) } }
    var filter by remember { mutableStateOf(NoteFilter.All) }
    val all = notes
    Column(Modifier.fillMaxSize()) {
        when {
            all == null -> Txt("Reading the notes…", Leaf.type.body, c.textMuted, Modifier.padding(LeafSpace.s5.dp))
            all.isEmpty() -> Column(Modifier.padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                Txt("This file has no notes yet.", Leaf.type.heading)
                Txt("Highlights, comments, drawings and stamps you add appear here, page by page.", Leaf.type.body, c.textMuted)
            }
            else -> {
                val shown = all.filter { n -> filter.kinds?.contains(n.kind) ?: true }
                Column(Modifier.padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    Segmented(NoteFilter.entries.map { it to it.label }, filter, { filter = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        val summary = { leaf.pdf.summariseNotes(title, all) }
                        LeafButton("Share…", {
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(android.content.Intent.EXTRA_SUBJECT, "Notes in $title"); putExtra(android.content.Intent.EXTRA_TEXT, summary()) }
                            ctx.startActivity(android.content.Intent.createChooser(send, "Share the notes"))
                        }, Modifier.weight(1f), icon = LeafIcons.Share)
                        LeafButton("Copy", {
                            ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Notes in $title", summary()))
                        }, Modifier.weight(1f), icon = LeafIcons.ContentCopy)
                    }
                }
                if (shown.isEmpty()) Txt("No ${if (filter == NoteFilter.Marks) "marked words" else filter.label.lowercase()} in this file.", Leaf.type.body, c.textMuted, Modifier.padding(LeafSpace.s5.dp))
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp)) {
                    for ((page, list) in shown.groupBy { it.page }.toSortedMap()) {
                        item(key = "p$page") { SectionTitle("Page ${page + 1}") }
                        items(list.sortedBy { it.bounds.top }, key = { it.id }) { n ->
                            val words = n.text.trim().replace(Regex("\\s+"), " ")
                            ListRow(n.kind.summaryLabel(), words.ifEmpty { null }, onClickLabel = "Go to page ${page + 1}", onClick = { go(page) })
                        }
                    }
                }
            }
        }
    }
}

