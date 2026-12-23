package leaf.phone

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.pdf.Arrange
import leaf.pdf.ArrangePlan
import leaf.pdf.PageMargins
import leaf.pdf.PaperSize
import leaf.pdf.ResizeFit
import leaf.pdf.ResizeSpec
import leaf.pdf.android.PdfiumAndroidView
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** Small pictures of the open version's pages, made once per version and page. */
private class Thumbs(private val file: OpenFile) {
    private val made = HashMap<Pair<Int, Int>, ImageBitmap>()
    fun get(rev: Int, page: Int): ImageBitmap? = made[rev to page]
    suspend fun make(rev: Int, page: Int, widthPx: Int): ImageBitmap? {
        made[rev to page]?.let { return it }
        val b = withContext(Dispatchers.IO) {
            runCatching { (file.doc.view as PdfiumAndroidView).renderBitmap(page, widthPx) }.getOrNull()
        } ?: return null
        if (made.size > MAX_THUMBS) made.keys.filter { it.first != rev }.forEach { made.remove(it) }
        return b.asImageBitmap().also { made[rev to page] = it }
    }
}

/**
 * Organise pages of the open file: choose pages by tapping them, then turn, move, copy, delete, add blank pages or pages from another
 * PDF, reverse, find blank pages, crop or change the paper size. Every change is one step that Undo takes back; Save writes the file.
 */
@Composable
fun OrganiseScreen(app: PhoneApp, file: OpenFile) {
    val c = Leaf.colors
    val scope = rememberCoroutineScope()
    var chosen by remember(file) { mutableStateOf<Set<Int>>(emptySet()) }
    var sizeOpen by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val thumbs = remember(file) { Thumbs(file) }
    // the page count and sizes of one version, read together: during an edit the file can already have its new pages while the
    // screen still shows the old ones, so nothing here reads the file page by page
    val sizes = remember(file.revision) { file.doc.view.let { v -> (0 until v.pageCount).map { v.pageSize(it) } } }
    val n = sizes.size
    val busy = app.busy != null
    BackHandler { if (chosen.isNotEmpty()) chosen = emptySet() else app.backFromTool() }
    LaunchedEffect(n) { chosen = chosen.filter { it < n }.toSet() }

    fun apply(label: String, plan: ArrangePlan?, done: String? = null) {
        if (plan == null) { app.toast = "A PDF needs at least one page, so Leaf cannot take every page out."; return }
        app.edit(label, { it.arrange(plan.specs) }, after = { chosen = plan.selectAfter; done?.let { app.toast = it } })
    }

    var adding by remember { mutableStateOf<Pair<java.io.File, Int>?>(null) } // the PDF chosen to add and its page count
    var moreOpen by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf<Triple<java.io.File, Int, List<Int>>?>(null) } // the PDF whose pages replace the chosen ones, its page count, the pages that go
    val addFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) app.organiseAdd = uri else app.organiseReplacing = null }
    // the PDF chosen to add (from the picker, or handed in by a test): Leaf's own copy and its page count, then the sheet asks which pages and where
    LaunchedEffect(app.organiseAdd) {
        val uri = app.organiseAdd ?: return@LaunchedEffect
        val got = withContext(Dispatchers.IO) { runCatching { app.files.copyIn(uri).let { it to leaf.pdf.jvm.PdfBoxTools.pageCount(it) } }.getOrNull() }
        val out = app.organiseReplacing?.filter { it < n }?.takeIf { it.isNotEmpty() }
        app.organiseReplacing = null
        if (got == null) app.toast = "Leaf could not read that file. It may be damaged, or need a password."
        else if (out != null) replacing = Triple(got.first, got.second, out)
        else adding = got
        app.organiseAdd = null // last: clearing the key earlier would stop this effect before the copy is made
    }
    val saveChosen = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val pages = chosen.sorted()
        app.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { val f = java.io.File(app.files.runFolder(), "pages.pdf"); file.doc.extractPages(pages, f); app.files.copyOut(f, uri) }.isSuccess }
            app.toast = if (ok) "Saved ${pages.size} ${if (pages.size == 1) "page" else "pages"} as a new PDF. This file is not changed." else "Android did not let Leaf write the file there. Choose another place."
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(leaf.ui.theme.LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(LeafIcons.ArrowBack, "Back to reading", app::backFromTool)
            Column(Modifier.weight(1f).padding(horizontal = LeafSpace.s2.dp)) {
                Txt("Organise pages", Leaf.type.heading, maxLines = 1)
                Txt(if (file.dirty) "Changes not saved yet" else "No unsaved changes", Leaf.type.caption, c.textMuted, maxLines = 1)
            }
            IconBtn(LeafIcons.Undo, "Undo", app::undo, enabled = file.canUndo && !busy)
            IconBtn(LeafIcons.Redo, "Redo", app::redo, enabled = file.canRedo && !busy)
            LeafButton(if (file.copyOnly) "Save a copy" else "Save", { app.save() }, enabled = file.dirty && !busy, primary = true)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(
                if (chosen.isEmpty()) "Tap pages to choose them. $n ${if (n == 1) "page" else "pages"}." else "${chosen.size} of $n ${if (n == 1) "page" else "pages"} chosen",
                Leaf.type.label, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (chosen.size < n) LeafButton("All", { chosen = (0 until n).toSet() }) else LeafButton("None", { chosen = emptySet() })
        }
        app.busy?.let { BusyBar(it.label, Modifier.padding(horizontal = LeafSpace.s5.dp)) }

        LazyVerticalGrid(
            GridCells.Adaptive((LeafSpace.s10 * 2 + LeafSpace.s7).dp),
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(LeafSpace.s4.dp),
            horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
        ) {
            items((0 until n).toList(), key = { "${file.revision}-$it" }) { i ->
                val on = i in chosen
                val size = sizes[i]
                var img by remember(file.revision, i) { mutableStateOf(thumbs.get(file.revision, i)) }
                LaunchedEffect(file.revision, i) { if (img == null) img = thumbs.make(file.revision, i, THUMB_PX) }
                val shape = RoundedCornerShape(LeafRadius.md.dp)
                Column(
                    Modifier.combinedClickable(role = Role.Checkbox, onClickLabel = if (on) "Stop choosing page ${i + 1}" else "Choose page ${i + 1}",
                        onLongClickLabel = "Choose page ${i + 1} and see what can be done with it", onLongClick = { if (!busy) { chosen = chosen + i; moreOpen = true } }) {
                        chosen = if (on) chosen - i else chosen + i
                    }.semantics { selected = on; contentDescription = "Page ${i + 1}" + if (on) ", chosen" else "" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(size.widthPt / size.heightPt).background(c.page, shape)
                            .border(if (on) LeafSpace.s1.dp * 2 else 1.dp, if (on) c.accent else c.border, shape),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        img?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize().padding(1.dp)) }
                        if (on) Box(Modifier.padding(LeafSpace.s2.dp).size(LeafSpace.s7.dp).background(c.accent, RoundedCornerShape(LeafRadius.full.dp)), contentAlignment = Alignment.Center) {
                            LeafIcon(LeafIcons.Check, c.onAccent, Modifier.size(LeafSpace.s5.dp))
                        }
                    }
                    Txt("${i + 1}", Leaf.type.caption, if (on) c.accent else c.textMuted)
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        val some = chosen.isNotEmpty() && !busy
        // what fits the moment, all on screen at once: with pages chosen, what to do with them; otherwise, what to add or find
        Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = LeafSpace.s2.dp, vertical = LeafSpace.s2.dp)) {
            if (chosen.isNotEmpty()) {
                Action(LeafIcons.RotateLeft, "Turn left", some) { apply("Turning", Arrange.rotate(n, chosen, 270)) }
                Action(LeafIcons.RotateRight, "Turn right", some) { apply("Turning", Arrange.rotate(n, chosen, 90)) }
                Action(LeafIcons.ExpandLess, "Earlier", some && chosen.min() > 0) { apply("Moving", Arrange.nudge(n, chosen, -1)) }
                Action(LeafIcons.ExpandMore, "Later", some && chosen.max() < n - 1) { apply("Moving", Arrange.nudge(n, chosen, 1)) }
                Action(LeafIcons.Delete, "Delete", some) { askDelete = true }
                Action(LeafIcons.MoreHoriz, "More", some) { moreOpen = true }
            } else {
                Action(LeafIcons.Add, "Blank page", !busy) { apply("Adding a blank page", Arrange.blankAfter(n, n - 1)) }
                Action(LeafIcons.UploadFile, "Add a PDF", !busy) { addFrom.launch(arrayOf("application/pdf")) }
                Action(LeafIcons.SwapHoriz, "Reverse", !busy && n > 1) { apply("Reversing the pages", Arrange.reverse(n), "Pages reversed. Undo puts them back.") }
                Action(LeafIcons.Search, "Find blank", !busy) {
                    var found = emptyList<Int>()
                    app.edit("Looking for blank pages", { found = it.blankPages() }, after = {
                        chosen = found.toSet()
                        app.toast = when (found.size) { 0 -> "No blank pages found."; 1 -> "Page ${found[0] + 1} looks blank and is chosen. Look, then Delete if you want."; else -> "${found.size} pages look blank and are chosen. Look, then Delete if you want." }
                    })
                }
                Action(LeafIcons.Crop, "Crop or size", !busy) { sizeOpen = true }
            }
        }
    }

    if (askDelete) LeafDialog(if (chosen.size == 1) "Delete page ${chosen.first() + 1}?" else "Delete ${chosen.size} pages?", { askDelete = false }, content = {
        Txt("Undo brings them back until you close the file.", Leaf.type.body)
    }) {
        LeafButton("Cancel", { askDelete = false })
        LeafButton("Delete", { askDelete = false; apply("Deleting", Arrange.delete(n, chosen)) }, primary = true, danger = true)
    }
    if (moreOpen) LeafDialog(if (chosen.size == 1) "Page ${chosen.first() + 1}" else "${chosen.size} pages", { moreOpen = false }, content = {
        ListGroup(listOf(
            Triple(LeafIcons.ContentCopy, "Copy them", "A copy of each goes right after it.") to { apply("Copying", Arrange.duplicate(n, chosen)) },
            Triple(LeafIcons.Download, "Save them as a new PDF", "A new file with just these pages. This file is not changed.") to { saveChosen.launch(PhoneFiles.suggested(file.name, "pages")) },
            Triple(LeafIcons.UploadFile, "Replace them with pages from a PDF", "These pages come out and the other file's pages go in their place.") to { app.organiseReplacing = chosen.sorted(); addFrom.launch(arrayOf("application/pdf")) },
            Triple(LeafIcons.Crop, "Crop or size them", "Cut edges, trim empty edges or change the paper size.") to { sizeOpen = true },
        )) { (t, go) -> ListRow(t.second, t.third, icon = t.first, onClick = { moreOpen = false; go() }) }
    }) { LeafButton("Close", { moreOpen = false }) }
    replacing?.let { (src, count, out) -> ReplacePdfSheet(app, src, count, n, out, onDone = { replacing = null; chosen = emptySet() }, onCancel = { replacing = null; src.parentFile?.deleteRecursively() }) }
    adding?.let { (src, count) -> AddPdfSheet(app, src, count, n, chosen, onAdded = { adding = null }, onCancel = { adding = null; src.parentFile?.deleteRecursively() }) }
    if (sizeOpen) PageSizeDialog(app, if (chosen.isEmpty()) (0 until n).toList() else chosen.sorted(), all = chosen.isEmpty() || chosen.size == n) { sizeOpen = false }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Action(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Leaf.colors
    Column(
        Modifier.weight(1f).defaultMinSize(minHeight = leaf.ui.theme.LeafTouch.rowTwoLine.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = LeafSpace.s2.dp, vertical = LeafSpace.s1.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        LeafIcon(icon, if (enabled) c.text else c.textDisabled)
        Txt(label, Leaf.type.caption.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), if (enabled) c.text else c.textDisabled, maxLines = 2) // two lines at large text sizes
    }
}

private enum class SizeWay(val label: String) { Cut("Cut edges"), Trim("Trim empty edges"), Paper("Paper size"), Back("Bring edges back") }

/** Crop the chosen pages (typed millimetres, or trim empty edges), give them a new paper size, or bring cropped edges back. */
@Composable
private fun PageSizeDialog(app: PhoneApp, pages: List<Int>, all: Boolean, onClose: () -> Unit) {
    val c = Leaf.colors
    var way by remember { mutableStateOf(SizeWay.Cut) }
    var mm by remember { mutableStateOf(listOf("10", "10", "10", "10")) }
    var paper by remember { mutableStateOf(PaperSize.A4) }
    var fit by remember { mutableStateOf(ResizeFit.Fit) }
    val which = if (all) "every page" else if (pages.size == 1) "page ${pages[0] + 1}" else "the ${pages.size} chosen pages"
    val values = mm.map { it.replace(',', '.').toFloatOrNull() }
    val mmOk = values.all { it != null && it >= 0f && it < 500f } && values.any { (it ?: 0f) > 0f }
    LeafDialog("Crop or resize", onClose, content = {
        Column(Modifier.heightLimit(), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("For $which.", Leaf.type.caption, c.textMuted)
            ChoiceList(SizeWay.entries.map { Triple(it, it.label, null) }, way, { way = it })
            when (way) {
                SizeWay.Cut -> {
                    listOf("Left", "Top", "Right", "Bottom").forEachIndexed { k, side ->
                        Field(mm[k], { v -> mm = mm.toMutableList().also { it[k] = v.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(5) } }, "$side (mm)", label = "$side edge to hide, in millimetres", number = true, error = values[k] == null)
                    }
                    Hint("Hides the edges; nothing is deleted, so Bring edges back undoes it even after saving. Use Redact for private details.")
                }
                SizeWay.Trim -> Hint("Leaf finds where the ink is on each page and hides the empty paper around it, keeping a small margin. Blank pages are left alone.")
                SizeWay.Paper -> {
                    Segmented(PaperSize.entries.map { it to it.label }, paper, { paper = it })
                    Hint(paper.mmLabel + ". Wide pages stay wide.")
                    ChoiceList(ResizeFit.entries.map { Triple(it, it.label, it.help) }, fit, { fit = it })
                }
                SizeWay.Back -> Hint("Shows the whole page again where Leaf or another program hid its edges.")
            }
        }
    }) {
        LeafButton("Cancel", onClose)
        LeafButton("Apply", {
            onClose()
            when (way) {
                SizeWay.Cut -> {
                    val pt = values.map { (it ?: 0f) * 72f / 25.4f }
                    app.edit("Cropping", { it.cropPages(PageMargins(pt[0], pt[1], pt[2], pt[3]), pages) }, after = { app.toast = "Cropped. Undo or Bring edges back shows the edges again." })
                }
                SizeWay.Trim -> {
                    var done = 0
                    app.edit("Trimming empty edges", { done = it.cropToContent(pages, TRIM_PADDING_PT) }, after = { app.toast = if (done == 0) "There were no empty edges to trim." else "Trimmed $done ${if (done == 1) "page" else "pages"}." })
                }
                SizeWay.Paper -> app.edit("Changing the paper size", { it.resizePages(ResizeSpec(paper.widthPt, paper.heightPt, fit), pages) }, after = { app.toast = "Now ${paper.label}. Undo puts the old size back." })
                SizeWay.Back -> {
                    var done = 0
                    app.edit("Bringing the edges back", { done = it.resetCrop(pages) }, after = { app.toast = if (done == 0) "No hidden edges on those pages." else "Edges shown again on $done ${if (done == 1) "page" else "pages"}." })
                }
            }
        }, primary = true, enabled = way != SizeWay.Cut || mmOk)
    }
}

/** Keeps a tall dialog inside the screen, scrolling its contents. */
@Composable
private fun Modifier.heightLimit(): Modifier = heightIn(max = (LeafSpace.s10 * 10).dp).verticalScroll(rememberScrollState())

private const val THUMB_PX = 320
private const val MAX_THUMBS = 400
private const val TRIM_PADDING_PT = 6f

/** After choosing a PDF to add: which of its pages, and where (after a page, or after every N pages, such as a cover sheet). */
@Composable
private fun AddPdfSheet(app: PhoneApp, src: java.io.File, count: Int, n: Int, chosen: Set<Int>, onAdded: () -> Unit, onCancel: () -> Unit) {
    var range by remember { mutableStateOf("") }
    var every by remember { mutableStateOf(false) }
    var after by remember { mutableStateOf("${if (chosen.isEmpty()) n else chosen.max() + 1}") }
    var gap by remember { mutableStateOf("2") }
    val pages = when (val r = leaf.pdf.parsePageRange(range, count)) { is leaf.pdf.RangeResult.Pages -> r.pages; else -> null }
    val places = (if (every) gap.toIntOrNull()?.let { leaf.pdf.InsertPlace.Every(it) } else after.toIntOrNull()?.let { leaf.pdf.InsertPlace.At(it) })
        ?.let { leaf.pdf.insertPlaces(n, it) }
    LeafDialog("Add pages from ${src.name}", onCancel, content = {
        Field(range, { range = it }, "Pages: all $count (or for example 1-2)", label = "Pages to add", error = pages == null)
        if (pages == null) Hint((leaf.pdf.parsePageRange(range, count) as leaf.pdf.RangeResult.Problem).message)
        ChoiceList(listOf(Triple(false, "After one page", null), Triple(true, "After every few pages", "For example a cover sheet before each part.")), every, { every = it })
        if (every) Field(gap, { gap = it.filter(Char::isDigit).take(4) }, "Pages between each copy", label = "Pages between each copy", number = true)
        else Field(after, { after = it.filter(Char::isDigit).take(5) }, "After page (0 puts them first)", label = "After page", number = true)
        places?.exceptionOrNull()?.let { Hint(it.message ?: "") }
    }) {
        LeafButton("Cancel", onCancel)
        LeafButton("Add", {
            val ps = pages ?: return@LeafButton; val at = places?.getOrNull() ?: return@LeafButton
            onAdded() // closes the sheet; Leaf's copy of the file is deleted only after the pages are in
            app.edit("Adding the pages", { doc -> try { doc.insertPagesAt(src, ps, at) } finally { src.parentFile?.deleteRecursively() } }, after = {
                app.toast = if (at.size > 1) "Added ${ps.size} ${if (ps.size == 1) "page" else "pages"} ${at.size} times. Undo takes them out." else "Pages added. Undo takes them out."
            })
        }, primary = true, enabled = pages != null && places?.isSuccess == true && app.busy == null)
    }
}

/** F038: after choosing a PDF from More > Replace: which of its pages take the place of the chosen ones (they go where the first chosen page was). */
@Composable
private fun ReplacePdfSheet(app: PhoneApp, src: java.io.File, count: Int, n: Int, out: List<Int>, onDone: () -> Unit, onCancel: () -> Unit) {
    var range by remember { mutableStateOf("") }
    val parsed = leaf.pdf.parsePageRange(range, count)
    val pages = (parsed as? leaf.pdf.RangeResult.Pages)?.pages?.takeIf { it.isNotEmpty() }
    LeafDialog("Replace pages", onCancel, content = {
        Field(range, { range = it }, "Pages: all $count (or for example 1-2)", label = "Pages from ${src.name}", error = pages == null)
        if (parsed is leaf.pdf.RangeResult.Problem) Hint(parsed.message)
        if (pages != null) Txt(
            "${leaf.pdf.pageListText(out).replaceFirstChar { it.uppercase() }} of this file ${if (out.size == 1) "comes" else "come"} out, and " +
                "${pages.size} ${if (pages.size == 1) "page goes" else "pages go"} in where page ${out.first() + 1} was. This file becomes ${n - out.size + pages.size} pages.",
            Leaf.type.body,
        )
    }) {
        LeafButton("Cancel", onCancel)
        LeafButton("Replace", {
            val ps = pages ?: return@LeafButton
            onDone() // closes the sheet; Leaf's copy of the file is deleted only after the pages are in
            app.edit("Replacing the pages", { doc -> try { doc.replacePages(out, src, ps) } finally { src.parentFile?.deleteRecursively() } }, after = {
                app.toast = "Replaced ${out.size} ${if (out.size == 1) "page" else "pages"}. Undo puts ${if (out.size == 1) "it" else "them"} back."
            })
        }, primary = true, enabled = pages != null && app.busy == null)
    }
}
