package leaf.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.ui.components.ButtonKind
import leaf.ui.components.LeafButton
import leaf.ui.components.LeafIconButton
import leaf.ui.components.LeafToggle
import leaf.ui.components.Txt
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/**
 * F004: a second open file shown beside the one being worked on, to read only. Its pages fit the pane's width and scroll on their
 * own, or follow the main side page by page when "Scroll together" is on. It draws through its own tab's cache and render queue;
 * every PDFium call still runs on the one shared PDFium thread.
 */
@Composable
fun SidePane(state: AppState, tab: DocTab, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val view = tab.doc.view
    val revision = tab.revision
    val list = rememberLazyListState()
    val n = view.pageCount
    var shownPage by remember { mutableStateOf(0) }
    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect { shownPage = it } }
    // Scroll together: the side follows the main side's page (page for page; past its last page it stays on its last page)
    val mainPage = state.active?.currentPage ?: 0
    LaunchedEffect(mainPage, state.scrollTogether, n) { if (state.scrollTogether && n > 0) list.scrollToItem(mainPage.coerceIn(0, n - 1)) }
    Column(modifier.background(c.canvas).border(1.dp, c.border).semantics { contentDescription = "${tab.name}, shown beside to read only" }) {
        Column(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(tab.name, Leaf.type.label, c.text, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                LeafIconButton(LeafIcons.Close, "Stop showing ${tab.name} beside (the file stays open in its tab)", { state.closeBeside() })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt(if (n > 0) "Page ${shownPage + 1} of $n" else "No pages", Leaf.type.caption, c.textMuted)
                Spacer(Modifier.weight(1f))
                LeafToggle(state.scrollTogether, { state.scrollTogether = it }, "Scroll together")
            }
            LeafButton("Make this the main side", { state.swapSides() }, kind = ButtonKind.Quiet, icon = LeafIcons.SwapHoriz, enabled = state.busy == null)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val pad = LeafSpace.s4.dp
            val w = (maxWidth - pad * 2).coerceAtLeast(80.dp)
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(pad), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                items(n) { i ->
                    val s = view.pageSize(i)
                    // whole pixels, the same size as the picture, so it is drawn 1:1 (see pagePx in Reader.kt)
                    val wPx = pagePx(w, density.density)
                    val hPx = maxOf(1, (wPx * s.heightPt / s.widthPt).toInt())
                    SidePage(tab, revision, i, wPx, Modifier.width((wPx / density.density).dp).height((hPx / density.density).dp).border(1.dp, c.border))
                }
            }
        }
    }
}

@Composable
private fun SidePage(tab: DocTab, revision: Int, index: Int, widthPx: Int, modifier: Modifier) {
    val key = "$revision:$index:$widthPx"
    var img by remember(key) { mutableStateOf<ImageBitmap?>(tab.cache.get(key)) }
    LaunchedEffect(key) { if (img == null) img = tab.renderQueue.request(key, index, widthPx, RenderPriority.Visible) }
    Box(modifier.background(Leaf.colors.page).semantics { contentDescription = "Page ${index + 1} of ${tab.name}" }) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}
