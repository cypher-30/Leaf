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
import leaf.pdf.LinkSpot
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** What a link does, in words a person would use ("Opens www.example.org", "Jumps to page 4"). */
fun linkSays(l: LinkSpot): String = when {
    l.uri != null -> if (l.uri!!.startsWith("mailto:", true)) "Writes an email to ${l.uri!!.substring(7)}" else "Opens ${l.uri}"
    l.destPage != null -> "Jumps to page ${l.destPage!! + 1}"
    else -> "Goes somewhere Leaf cannot show. You can only take it off."
}

/** The right-hand "Add or edit links" panel: say where a link goes, drag a box on the page to make one, click a box to change or remove it. */
@Composable
fun LinksPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadLinks(tab) }
    val busy = state.busy != null
    val spots = tab.linkSpots
    val picked = spots?.firstOrNull { it.id == tab.linkPicked }
    ToolPanelFrame(LeafIcons.Link, "Add or edit links", "Close the links panel", { state.closeLinks() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("A link is a spot on a page that you click to open a web address, write an email or jump to another page. Each change is one step you can undo.", Leaf.type.caption, c.textMuted)
            tab.linkNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            tab.linkError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }

            Txt(if (picked != null) "Where this link goes" else "Where the new link goes", Leaf.type.label)
            LeafSegmented(listOf("Web or email", "Another page"), tab.linkKind, { tab.linkKind = it; tab.linkError = null }, Modifier.fillMaxWidth())
            if (tab.linkKind == 0) {
                LeafTextInput(tab.linkAddress, { tab.linkAddress = it; tab.linkError = null }, Modifier.fillMaxWidth(), placeholder = "www.example.org or name@example.org", enabled = !busy)
                Txt("Only web (http, https) and email addresses are allowed. \"www.example.org\" is made into a full address for you.", Leaf.type.caption, c.textMuted)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
                    LeafTextInput(tab.linkPage, { tab.linkPage = it.filter { ch -> ch.isDigit() }.take(6); tab.linkError = null }, Modifier.width(96.dp), placeholder = "Page", enabled = !busy)
                    Txt("of ${state.pageCountNow()}", Leaf.type.body, c.textMuted)
                    LeafButton("The page I am reading", { state.linkPageHere() }, kind = ButtonKind.Quiet, enabled = !busy)
                }
            }

            if (picked == null) {
                Txt("Make a link", Leaf.type.label)
                Txt("Drag a box over the words or picture on a page. The link is made when you let go. Click a box that is already there to change it.", Leaf.type.body, c.textMuted)
            } else {
                Txt("Chosen link, page ${picked.page + 1}", Leaf.type.label)
                Txt(linkSays(picked), Leaf.type.body, c.text)
                LeafButton("Send it to the place above", { state.changePickedLink() }, kind = ButtonKind.Primary, icon = LeafIcons.Edit, enabled = !busy && !picked.other)
                LeafButton("Take this link off", { state.deletePickedLink() }, kind = ButtonKind.Danger, icon = LeafIcons.Delete, enabled = !busy)
                LeafButton("Choose none", { state.pickLink(null) }, kind = ButtonKind.Quiet)
                Txt("Taking a link off leaves the words or picture under it as they are.", Leaf.type.caption, c.textMuted)
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt(if (spots == null) "Links in this file" else "Links in this file (${spots.size})", Leaf.type.label)
            when {
                spots == null -> Txt("Looking for links...", Leaf.type.body, c.textMuted)
                spots.isEmpty() -> Txt("There are no links yet. Drag a box on a page to make the first one.", Leaf.type.body, c.textMuted)
                else -> spots.forEach { LinkRow(state, it, it.id == tab.linkPicked) }
            }
            Txt("Web addresses that are only typed in the text, with no link on them, are not listed. Drag a box over one to make it a real link.", Leaf.type.caption, c.textMuted)
        }
    }
}

@Composable
private fun LinkRow(state: AppState, l: LinkSpot, chosen: Boolean) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(1.dp, if (chosen) c.accent else c.border, shape)
            .clickable { state.pickLink(l.id, goTo = true) }.padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
    ) {
        Txt("Page ${l.page + 1}", Leaf.type.caption, c.textMuted)
        Txt(linkSays(l), Leaf.type.body)
    }
}

/** Over each page while the Links panel is shown: every link box outlined, the chosen one filled, a drag to make a new one, a click to choose one. */
@Composable
fun LinkEditLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!state.linksEditing) return
    val c = Leaf.colors
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val mine = tab.linkSpots?.filter { it.page == index }.orEmpty()
    val chosenId = tab.linkPicked
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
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
                    state.addLinkBox(index, minOf(start.x, end.x) / w, minOf(start.y, end.y) / h, maxOf(start.x, end.x) / w, maxOf(start.y, end.y) / h)
                } else {
                    val fx = start.x / w; val fy = start.y / h
                    // the smallest box under the click wins, so a small link inside a big one can still be chosen
                    val hit = (state.active?.linkSpots ?: emptyList()).filter { it.page == index && fx in it.rect.left..it.rect.right && fy in it.rect.top..it.rect.bottom }
                        .minByOrNull { (it.rect.right - it.rect.left) * (it.rect.bottom - it.rect.top) }
                    state.pickLink(hit?.id)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (s in mine) {
                val tl = Offset(s.rect.left * size.width, s.rect.top * size.height); val sz = Size((s.rect.right - s.rect.left) * size.width, (s.rect.bottom - s.rect.top) * size.height)
                if (s.id == chosenId) drawRect(c.accent.copy(alpha = 0.25f), tl, sz)
                drawRect(c.accent, tl, sz, style = Stroke(if (s.id == chosenId) 3f else 1.5f))
            }
            live?.let { (a, b) ->
                val tl = Offset(minOf(a.x, b.x), minOf(a.y, b.y)); val sz = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
                drawRect(c.accent.copy(alpha = 0.25f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
            }
        }
    }
}
