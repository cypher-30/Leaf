package leaf.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.LinkSpot
import leaf.pdf.OutlineChange
import leaf.pdf.OutlineEdit
import leaf.pdf.OutlineItem
import leaf.pdf.PageRect
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

// ---- Where a link goes: one dialog for a new link and for changing one ----

/** A link being made (a dragged [rect] on [page]) or changed ([spot]). */
class LinkDraft(val page: Int, val rect: PageRect, val spot: LinkSpot? = null)

private enum class LinkWay { Web, Page }

/** Web addresses without a scheme get https://; mail addresses get mailto:. Anything else Leaf will not write. */
internal fun cleanAddress(typed: String): String? {
    val t = typed.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    val lower = t.lowercase()
    return when {
        lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:") -> t
        '@' in t && '/' !in t -> "mailto:$t"
        '.' in t -> "https://$t"
        else -> null
    }
}

@Composable
fun LinkDialog(app: PhoneApp, file: OpenFile, draft: LinkDraft, onClose: () -> Unit) {
    val pages = file.reader.pageCount
    var way by remember { mutableStateOf(if (draft.spot?.destPage != null) LinkWay.Page else LinkWay.Web) }
    var address by remember { mutableStateOf(draft.spot?.uri ?: "") }
    var page by remember { mutableStateOf(draft.spot?.destPage?.let { "${it + 1}" } ?: "") }
    val uri = cleanAddress(address)
    val dest = page.toIntOrNull()?.takeIf { it in 1..pages }?.minus(1)
    val ok = if (way == LinkWay.Web) uri != null else dest != null
    LeafDialog(if (draft.spot == null) "Make a link" else "Change the link", onClose, content = {
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("When someone taps this part of page ${draft.page + 1}, it opens:", Leaf.type.body)
            Segmented(listOf(LinkWay.Web to "A web or mail address", LinkWay.Page to "A page in this file"), way, { way = it })
            if (way == LinkWay.Web) {
                Field(address, { address = it }, "For example example.com", error = address.isNotBlank() && uri == null)
                if (address.isNotBlank() && uri == null) Hint("That does not look like a web or mail address.")
                else if (uri != null && uri != address.trim()) Hint("Leaf will write it as $uri")
            } else {
                Field(page, { page = it.filter(Char::isDigit).take(6) }, "Page, 1 to $pages", number = true, error = page.isNotBlank() && dest == null)
            }
        }
    }) {
        LeafButton("Cancel", onClose)
        LeafButton(if (draft.spot == null) "Make the link" else "Change it", {
            val u = if (way == LinkWay.Web) uri else null
            val d = if (way == LinkWay.Page) dest else null
            onClose()
            val s = draft.spot
            if (s == null) app.edit("Making the link", { it.addLink(draft.page, draft.rect, u, d) }, after = { app.toast = "Link made. Save to keep it." })
            else app.edit("Changing the link", { it.changeLink(s.id, u, d) }, after = { app.toast = "Link changed. Save to keep it." })
        }, primary = true, enabled = ok)
    }
}

// ---- Links in this file ----

@Composable
fun LinksPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    var spots by remember { mutableStateOf<List<LinkSpot>?>(null) }
    var changing by remember { mutableStateOf<LinkSpot?>(null) }
    var deleting by remember { mutableStateOf<LinkSpot?>(null) }
    LaunchedEffect(file.revision) { spots = withContext(Dispatchers.IO) { runCatching { file.doc.linkSpots() }.getOrDefault(emptyList()) } }
    ToolPage("Links in this file", onBack = onClose) {
        val list = spots
        when {
            list == null -> Txt("Looking for links…", Leaf.type.body, c.textMuted)
            list.isEmpty() -> {
                Txt("This file has no links.", Leaf.type.heading)
                Hint("To make one, choose the pencil (Mark up), then Link, and drag over the words that should open something.")
            }
            else -> {
                Hint("Tap a link to change where it goes. To make a new one, use Link in the editing tools.")
                for ((page, onPage) in list.groupBy { it.page }.toSortedMap()) {
                    SectionTitle("On page ${page + 1}")
                    for (s in onPage) {
                        val where = when { s.uri != null -> "Opens ${s.uri!!.removePrefix("mailto:")}"; s.destPage != null -> "Goes to page ${s.destPage!! + 1}"; else -> "Something Leaf cannot change (a script or another file)" }
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp).background(c.surface, RoundedCornerShape(LeafRadius.md.dp))
                                .clickable(enabled = !s.other, role = Role.Button, onClickLabel = "Change the link") { changing = s }
                                .padding(start = LeafSpace.s4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(where, Leaf.type.body, if (s.other) c.textMuted else c.text, Modifier.weight(1f).padding(vertical = LeafSpace.s2.dp), maxLines = 2)
                            IconBtn(LeafIcons.Delete, "Delete the link on page ${s.page + 1} that ${where.replaceFirstChar { it.lowercase() }}", { deleting = s }, enabled = app.busy == null)
                        }
                    }
                }
            }
        }
    }
    changing?.let { s -> LinkDialog(app, file, LinkDraft(s.page, s.rect, s), onClose = { changing = null }) }
    deleting?.let { s ->
        LeafDialog("Delete this link?", { deleting = null }, content = { Txt("The words stay on the page; tapping them will no longer open anything. Undo brings the link back.", Leaf.type.body) }) {
            LeafButton("Cancel", { deleting = null })
            LeafButton("Delete", { deleting = null; app.edit("Deleting the link", { it.deleteLink(s.id) }) }, primary = true, danger = true)
        }
    }
}

// ---- Edit the contents list ----

private class FlatItem(val item: OutlineItem, val path: List<Int>)

private fun flatten(items: List<OutlineItem>, prefix: List<Int> = emptyList()): List<FlatItem> =
    items.flatMapIndexed { i, it -> listOf(FlatItem(it, prefix + i)) + flatten(it.children, prefix + i) }

/**
 * The contents list (bookmarks) as an editable list: choose an entry, then rename it, send it to another page, move it, put it under the
 * one above or take it out a level, or delete it; or add an entry for the page on screen. Edits are made on a draft with the same rules as
 * Windows (OutlineEdit) and written to the file as one step with "Put it in the file"; Undo takes that step back.
 */
@Composable
fun ContentsEditPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    var original by remember { mutableStateOf<List<OutlineItem>?>(null) }
    var items by remember { mutableStateOf<List<OutlineItem>>(emptyList()) }
    var chosen by remember { mutableStateOf<List<Int>?>(null) }
    var naming by remember { mutableStateOf<Pair<String, String>?>(null) } // title and page being typed, for the chosen entry or a new one
    var adding by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val o = withContext(Dispatchers.IO) { runCatching { file.reader.view.outline() }.getOrDefault(emptyList()) }
        original = o; items = o
    }
    val changed = original != null && !sameTree(original!!, items)
    fun apply(ch: OutlineChange?) { if (ch == null) app.toast = "That entry cannot move that way." else { items = ch.items; chosen = ch.path } }
    val back = { if (changed) leaving = true else onClose() }
    val here = file.reader.currentPage
    ToolPage("Edit the contents list", onBack = back, footer = {
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            val p = chosen
            if (p != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconBtn(LeafIcons.Edit, "Rename or change its page", { OutlineEdit.find(items, p)?.let { naming = it.title to "${(it.pageIndex ?: here) + 1}" } })
                IconBtn(LeafIcons.ExpandLess, "Move up", { apply(OutlineEdit.move(items, p, -1)) })
                IconBtn(LeafIcons.ExpandMore, "Move down", { apply(OutlineEdit.move(items, p, 1)) })
                IconBtn(LeafIcons.ChevronRight, "Put it under the entry above", { apply(OutlineEdit.indent(items, p)) })
                IconBtn(LeafIcons.ChevronLeft, "Take it out one level", { apply(OutlineEdit.outdent(items, p)) })
                IconBtn(LeafIcons.Delete, "Delete it and the entries under it", { apply(OutlineEdit.delete(items, p)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafButton("Add page ${here + 1}", { adding = true; naming = "" to "${here + 1}" }, Modifier.weight(1f), icon = LeafIcons.Add)
                LeafButton("Put it in the file", {
                    val out = items
                    app.edit("Changing the contents list", { it.setOutline(out) }, after = { original = out; app.toast = "Contents list changed. Save to keep it." })
                }, Modifier.weight(1f), primary = true, enabled = changed && app.busy == null)
            }
        }
    }) {
        if (original == null) { Txt("Reading the contents list…", Leaf.type.body, c.textMuted); return@ToolPage }
        Hint("The contents list (also called bookmarks) lets people jump to parts of the file. Tap an entry to choose it, then use the buttons below.")
        if (items.isEmpty()) Txt("The list is empty. Go to a page and add it, then give it a name.", Leaf.type.body, c.textMuted)
        for (f in flatten(items)) {
            val isChosen = f.path == chosen
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp)
                    .background(if (isChosen) c.accentSoft else Color.Transparent, RoundedCornerShape(LeafRadius.md.dp))
                    .clickable(role = Role.Button) { chosen = if (isChosen) null else f.path }
                    .semantics { selected = isChosen }
                    .padding(start = (LeafSpace.s3 + (f.path.size - 1) * LeafSpace.s5).dp, end = LeafSpace.s3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(f.item.title.ifBlank { "(no title)" }, if (f.path.size == 1) Leaf.type.label else Leaf.type.body, modifier = Modifier.weight(1f).padding(vertical = LeafSpace.s2.dp), maxLines = 2)
                Txt(f.item.pageIndex?.let { "${it + 1}" } ?: "–", Leaf.type.caption, c.textMuted)
            }
        }
    }
    naming?.let { (t0, p0) ->
        var title by remember(t0) { mutableStateOf(t0) }
        var page by remember(p0) { mutableStateOf(p0) }
        val n = page.toIntOrNull()?.takeIf { it in 1..file.reader.pageCount }
        val done = { naming = null; adding = false }
        LeafDialog(if (adding) "Add an entry" else "Change the entry", done, content = {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Field(title, { title = it }, "Name, for example Chapter 2")
                Txt("Goes to page", Leaf.type.label)
                Field(page, { page = it.filter(Char::isDigit).take(6) }, "Page, 1 to ${file.reader.pageCount}", number = true, error = n == null)
            }
        }) {
            LeafButton("Cancel", done)
            LeafButton(if (adding) "Add" else "Change", {
                val name = title.trim(); val idx = n!! - 1
                if (adding) apply(OutlineEdit.add(items, chosen, name, idx))
                else chosen?.let { p -> OutlineEdit.rename(items, p, name)?.let { r -> apply(OutlineEdit.retarget(r.items, p, idx)) } }
                done()
            }, primary = true, enabled = title.isNotBlank() && n != null)
        }
    }
    if (leaving) LeafDialog("Leave without putting the changes in the file?", { leaving = false }, content = { Txt("Your changes to the contents list will be lost.", Leaf.type.body) }) {
        LeafButton("Keep editing", { leaving = false })
        LeafButton("Leave", { leaving = false; onClose() }, danger = true)
    }
}

private fun sameTree(a: List<OutlineItem>, b: List<OutlineItem>): Boolean =
    a.size == b.size && a.indices.all { a[it].title == b[it].title && a[it].pageIndex == b[it].pageIndex && sameTree(a[it].children, b[it].children) }
