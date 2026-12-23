package leaf.phone

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.Arrange
import leaf.pdf.ArrangePlan
import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.PageChars
import leaf.pdf.PageRect
import leaf.pdf.nearestChar
import leaf.pdf.selectedText
import leaf.pdf.selectionRects
import leaf.pdf.wordAt
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTouch

/** The page whose menu is open, and where on it the finger was (null when opened from the small pictures). */
class PageSpot(val page: Int, val at: Pair<Float, Float>?)

/**
 * Press and hold on the pages (F041), the phone's right click: on words it picks them (keep dragging, or drag a round handle, to pick more),
 * anywhere else it opens the page's menu.
 */
class HoldState(private val app: PhoneApp, private val file: OpenFile) {
    /** The page with picked words, or -1. */
    var page by mutableIntStateOf(-1); private set
    var rects by mutableStateOf<List<PageRect>>(emptyList()); private set
    var menu by mutableStateOf<PageSpot?>(null)
    /** The finger that held is still down: moving it picks more words instead of moving the page. */
    var pulling = false; private set
    private var chars: PageChars? = null
    private var first = -1
    private var last = -1
    /** The letters that stay picked while the finger moves. */
    private var fixed = IntRange.EMPTY
    private var waiting: Offset? = null
    val active get() = page >= 0

    /** Held at [p] on the screen. Returns false when there is no page there. */
    fun hold(p: Offset): Boolean {
        if (pulling) return false // a handle is being dragged
        val r = file.reader
        val (i, x, y) = r.pageAt(p) ?: return false
        clear(); pulling = true
        app.scope.launch {
            val c = r.chars(i)
            val w = c?.let { wordAt(it, x, y, FINGER) }
            if (w == null) { pulling = false; menu = PageSpot(i, x to y); return@launch }
            chars = c; page = i; fixed = w; pick(w.first, w.last)
            waiting?.let(::pull)
        }
        return true
    }

    fun pull(p: Offset) {
        if (!pulling) return
        val c = chars ?: run { waiting = p; return }
        val (x, y) = file.reader.pointOn(page, p)
        val n = nearestChar(c, x, y, file.reader.aspect(page))
        if (n >= 0) pick(minOf(fixed.first, n), maxOf(fixed.last, n))
    }

    private fun pick(a: Int, b: Int) { if (a == first && b == last) return; first = a; last = b; rects = selectionRects(chars!!, a, b) }

    fun release() { pulling = false; waiting = null }

    /** Where the two handles are on screen: under the first and the last letter. */
    fun handles(): Pair<Offset, Offset>? {
        val a = rects.firstOrNull() ?: return null; val b = rects.last()
        return file.reader.screenOf(page, a.left, a.bottom) to file.reader.screenOf(page, b.right, b.bottom)
    }

    /** A finger went down at [p]: takes hold of a handle when one is within [reach] pixels. */
    fun grab(p: Offset, reach: Float): Boolean {
        val (a, b) = handles() ?: return false
        val da = (p - a).getDistance(); val db = (p - b).getDistance()
        if (minOf(da, db) > reach) return false
        fixed = if (da < db) last..last else first..first
        pulling = true
        return true
    }

    val words: String get() = chars?.let { selectedText(it, first, last) }.orEmpty()

    fun clear() { page = -1; rects = emptyList(); chars = null; first = -1; last = -1; waiting = null }

    fun copy(ctx: android.content.Context) = copyChecked(ctx, words)

    /** Every word of [page], for the page's menu. */
    fun copyPage(ctx: android.content.Context, page: Int) {
        val r = file.reader
        app.scope.launch {
            val c = r.chars(page)
            if (c == null) { app.toast = "This page is a picture, so it has no words to copy. Try Read words in an area."; return@launch }
            copyChecked(ctx, leaf.pdf.wordsInBox(c, PageRect(0f, 0f, 1f, 1f)))
        }
    }

    private fun copyChecked(ctx: android.content.Context, text: String) {
        app.scope.launch {
            if (withContext(Dispatchers.IO) { mayNotCopy(file) }) { app.problem = Problem("This file may not be copied", NO_COPY); return@launch }
            copyWords(ctx, "Words from ${file.name}", text); clear(); app.toast = "Copied."
        }
    }

    fun mark(kind: MarkupKind, colour: Int, done: String) {
        val note = Note.Markup(page, colour, kind, rects)
        clear()
        app.edit("Marking the words", { it.addNotes(listOf(note)) }, after = { app.toast = "$done Save keeps it." })
    }

    companion object { const val FINGER = 0.012f }
}

/** With words picked: what to do with them, in place of the bar at the bottom. */
@Composable
fun PickedBar(h: HoldState, tools: ToolState, idle: Boolean, startEditing: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val ctx = LocalContext.current
    Column(modifier.fillMaxWidth().background(c.surface).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Txt("“${h.words}”", Leaf.type.caption, c.textMuted, Modifier.padding(horizontal = LeafSpace.s5.dp).padding(top = LeafSpace.s3.dp).semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 1)
        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s2.dp, vertical = LeafSpace.s2.dp)) {
            @Composable fun act(icon: ImageVector, label: String, on: Boolean = true, go: () -> Unit) = Column(
                Modifier.weight(1f).defaultMinSize(minHeight = LeafTouch.rowTwoLine.dp).clickable(enabled = on, role = Role.Button, onClick = go).padding(horizontal = LeafSpace.s1.dp, vertical = LeafSpace.s1.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                LeafIcon(icon, if (on) c.text else c.textDisabled)
                Txt(label, Leaf.type.caption.copy(textAlign = TextAlign.Center), if (on) c.text else c.textDisabled, maxLines = 2)
            }
            act(LeafIcons.ContentCopy, "Copy") { h.copy(ctx) }
            act(LeafIcons.Highlighter, "Highlight", idle) { startEditing(); h.mark(MarkupKind.Highlight, tools.marker, "Highlighted.") }
            act(LeafIcons.FormatUnderlined, "Underline", idle) { startEditing(); h.mark(MarkupKind.Underline, tools.marker, "Underlined.") }
            act(LeafIcons.Strikethrough, "Strike out", idle) { startEditing(); h.mark(MarkupKind.Strike, tools.marker, "Crossed out.") }
            act(LeafIcons.MoreHoriz, "This page") { val p = h.page; h.clear(); h.menu = PageSpot(p, null) }
        }
    }
}

/** What can be done with one page: opened by pressing and holding an empty part of it, or its small picture. */
@Composable
fun PageMenu(app: PhoneApp, file: OpenFile, h: HoldState, tools: ToolState, startEditing: () -> Unit) {
    val ctx = LocalContext.current
    var saving by remember { mutableIntStateOf(-1) }
    var askDelete by remember { mutableIntStateOf(-1) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val i = saving; saving = -1
        if (uri == null || i < 0) return@rememberLauncherForActivityResult
        app.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { val f = java.io.File(app.files.runFolder(), "page.pdf"); file.doc.extractPages(listOf(i), f); app.files.copyOut(f, uri) }.isSuccess }
            app.toast = if (ok) "Saved page ${i + 1} as a new PDF. This file is not changed." else "Android did not let Leaf write the file there. Choose another place."
        }
    }
    fun arrange(label: String, plan: ArrangePlan?, done: String) {
        if (plan == null) { app.toast = "A PDF needs at least one page."; return }
        startEditing(); app.edit(label, { it.arrange(plan.specs) }, after = { app.toast = done })
    }
    val spot = h.menu
    if (spot != null) {
        val i = spot.page; val n = file.reader.pageCount; val one = setOf(i)
        val go = { act: () -> Unit -> { h.menu = null; act() } }
        fun place(t: PhoneTool) { val (x, y) = spot.at!!; startEditing(); tools.tool = t; tools.tap(i, x, y) }
        LeafDialog("Page ${i + 1}", { h.menu = null }, content = {
            @Composable fun group(items: List<Triple<ImageVector, String, () -> Unit>>) = ListGroup(items) { (icon, label, act) -> ListRow(label, icon = icon, iconTint = if (label.startsWith("Delete")) Leaf.colors.danger else null, onClick = go(act)) }
            if (spot.at != null) group(listOf(
                Triple(LeafIcons.ChatBubble, "Comment here") { place(PhoneTool.Comment) },
                Triple(LeafIcons.TextBox, "Text box here") { place(PhoneTool.TextBox) },
                Triple(LeafIcons.Signature, "Sign here") { startEditing(); tools.tool = null; tools.spot = Triple(i, spot.at.first, spot.at.second); tools.tool = PhoneTool.Sign },
            ))
            group(listOf(Triple(LeafIcons.ContentCopy, "Copy the page's words") { h.copyPage(ctx, i) }))
            if (app.busy == null) group(listOfNotNull(
                Triple(LeafIcons.RotateLeft, "Turn left") { arrange("Turning", Arrange.rotate(n, one, 270), "Page ${i + 1} turned. Save keeps it.") },
                Triple(LeafIcons.RotateRight, "Turn right") { arrange("Turning", Arrange.rotate(n, one, 90), "Page ${i + 1} turned. Save keeps it.") },
                Triple(LeafIcons.Add, "Add a blank page after") { arrange("Adding a blank page", Arrange.blankAfter(n, i), "Blank page added after page ${i + 1}.") },
                Triple(LeafIcons.PictureAsPdf, "Add a copy of this page") { arrange("Copying the page", Arrange.duplicate(n, one), "A copy of page ${i + 1} goes right after it.") },
                Triple(LeafIcons.Print, "Print this page") { printOpenFile(ctx, app, file, only = i) },
                Triple(LeafIcons.Download, "Save this page as a new PDF") { saving = i; saveAs.launch(PhoneFiles.suggested(file.name, "page ${i + 1}")) },
                Triple(LeafIcons.GridView, "Organise pages") { app.openTool(Screen.Organise) },
                if (n > 1) Triple(LeafIcons.Delete, "Delete this page…") { askDelete = i } else null,
            ))
        }) { LeafButton("Close", { h.menu = null }) }
    }
    if (askDelete >= 0) LeafDialog("Delete page ${askDelete + 1}?", { askDelete = -1 }, content = { Txt("Undo brings it back until you close the file.", Leaf.type.body) }) {
        LeafButton("Cancel", { askDelete = -1 })
        LeafButton("Delete", { val i = askDelete; askDelete = -1; arrange("Deleting", Arrange.delete(file.reader.pageCount, setOf(i)), "Page ${i + 1} deleted. Undo brings it back.") }, primary = true, danger = true)
    }
}
