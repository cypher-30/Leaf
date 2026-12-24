package leaf.phone

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import leaf.pdf.isOpenableAddress
import leaf.pdf.parseTypedPage
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LocalReduceMotion
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Panel { Contents, Pages, Notes, Results }

/** The reader: pages one under the other, pinch to zoom, double tap to zoom in, tap to show or hide the bars. */
@Composable
fun ReaderScreen(app: PhoneApp, file: OpenFile) {
    val r = file.reader
    val c = Leaf.colors
    val reduce = LocalReduceMotion.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var chrome by remember { mutableStateOf(true) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var goTo by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var askLink by remember { mutableStateOf<String?>(null) }
    var refusedLink by remember { mutableStateOf<String?>(null) }
    var linkProblem by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var voiceOpen by remember { mutableStateOf(false) }
    var filesOpen by remember { mutableStateOf(false) }
    var layoutOpen by remember { mutableStateOf(false) }
    var certOpen by remember { mutableStateOf(false) }
    var fileTool by remember { mutableStateOf<FileTool?>(null) }
    val readAloud = remember { ReadAloud(ctx, app) }
    androidx.compose.runtime.DisposableEffect(readAloud) { onDispose { readAloud.release() } }
    val tools = remember(file) { ToolState(app, file) }
    val taps = remember(file) { TapState(app, file) }
    val move = remember(file) { MoveState(app, file) }
    androidx.compose.runtime.DisposableEffect(move) { app.move = move; onDispose { app.move = null } }
    LaunchedEffect(file.revision) { move.closeIfOutdated() }
    androidx.compose.runtime.DisposableEffect(tools) { app.finishDrawing = tools::flushInk; onDispose { app.finishDrawing = null } }

    /** Everything in the More sheet, in its groups. */
    fun sections() = listOf(
        MenuSection("Read", listOfNotNull(
            MenuItem("Go to a page", LeafIcons.MenuBook) { goTo = true },
            MenuItem("Open files", LeafIcons.FolderOpen) { filesOpen = true },
            MenuItem("How pages are shown", LeafIcons.PageLayout) { layoutOpen = true },
            MenuItem("Full screen", LeafIcons.Fullscreen) { app.fullScreen = true; app.toast = "Tap the page to leave full screen." },
            if (readAloud.reading) MenuItem("Stop reading aloud", LeafIcons.VolumeUp) { readAloud.stop() }
            else MenuItem("Read aloud from this page", LeafIcons.VolumeUp) { readAloud.start(file, r.currentPage) },
            MenuItem("Voice and speed", LeafIcons.VolumeUp) { voiceOpen = true },
            MenuItem("Read words in an area", LeafIcons.Subject) { editing = true; chrome = true; tools.tool = PhoneTool.ReadWords },
            MenuItem("Measure distance and area", LeafIcons.LineShape) { editing = true; tools.tool = PhoneTool.Measure },
            MenuItem("Print", LeafIcons.Print) { printOpenFile(ctx, app, file) },
            app.shareIntent()?.let { i -> MenuItem("Share this file", LeafIcons.Share) { ctx.startActivity(i) } },
        )),
        MenuSection("Pages", listOf(
            MenuItem("Organise pages", LeafIcons.GridView) { app.openTool(Screen.Organise) },
            MenuItem("Split this file", LeafIcons.CallSplit) { app.splitState = SplitState(app, app.scope).also { it.chooseOpen(file) }; app.openTool(Screen.Split) },
            MenuItem("Pages per sheet and booklets", LeafIcons.PageLayout) { fileTool = FileTool.Sheets },
            MenuItem("Pictures on this page", LeafIcons.Image) { fileTool = FileTool.Pictures },
        )),
        MenuSection("Change this file", listOf(
            MenuItem("Document details", LeafIcons.InfoOutline) { fileTool = FileTool.Details },
            MenuItem("Edit the contents list", LeafIcons.Subject) { fileTool = FileTool.Contents },
            MenuItem("Links in this file", LeafIcons.Link) { fileTool = FileTool.Links },
            MenuItem("Watermark, header and page numbers", LeafIcons.Title) { fileTool = FileTool.Marks },
            MenuItem("Change colours", LeafIcons.DarkMode) { fileTool = FileTool.Colours },
            MenuItem("Put another PDF on the pages", LeafIcons.UploadFile) { fileTool = FileTool.Overlay },
            MenuItem("Files inside this PDF", LeafIcons.FolderOpen) { fileTool = FileTool.Attachments },
            MenuItem("Form fields", LeafIcons.Edit) { fileTool = FileTool.Fields },
            MenuItem("Form answers", LeafIcons.Download) { fileTool = FileTool.FormAnswers },
        )),
        MenuSection("Finish", listOf(
            MenuItem("Sign with a certificate", LeafIcons.Signature) { certOpen = true },
            MenuItem("Check signatures", LeafIcons.Check) { fileTool = FileTool.Signatures },
            MenuItem("Make notes part of the page", LeafIcons.Stamp) { fileTool = FileTool.Flatten },
            MenuItem("Remove hidden details", LeafIcons.Lock) { fileTool = FileTool.Hidden },
            MenuItem("Accessibility check", LeafIcons.InfoOutline) { fileTool = FileTool.Access },
        )),
        MenuSection("Save", listOfNotNull(
            MenuItem("Save", LeafIcons.Save) { app.save() }.takeIf { file.dirty && !file.copyOnly },
            MenuItem("Save a copy", LeafIcons.Download) { app.saveRefused = SaveRefused("Leaf writes this file, with any changes, to a new file you choose. The original stays as it is.") },
            MenuItem("Settings", LeafIcons.Settings) { app.rememberPlace(); app.openSettings() },
        )),
    )
    /** What the reader's bars start, found by searching in the More sheet. */
    fun extras() = listOf(
        MenuItem("Find words in this file", LeafIcons.Search) { searchOpen = true; chrome = true },
        MenuItem("Contents, pages and notes", LeafIcons.MenuBook) { panel = Panel.Contents },
    ) + ToolGroup.entries.flatMap { it.tools }.map { t -> MenuItem(t.label, t.icon) { editing = true; chrome = true; tools.tool = t } }
    app.readerActions = { sections().flatMap { it.items } + extras() }
    androidx.compose.runtime.DisposableEffect(file) { app.words = tools.words; onDispose { app.readerActions = null; app.words = null; tools.words.close() } }
    LaunchedEffect(app.wanted, file) { // chosen on the Tools tab before this file was opened
        val w = app.wanted ?: return@LaunchedEffect
        app.wanted = null
        (sections().flatMap { it.items } + extras()).firstOrNull { it.label == w }?.action?.invoke()
    }

    val hold = remember(file) { HoldState(app, file) }
    androidx.compose.runtime.DisposableEffect(hold) { app.hold = hold; onDispose { app.hold = null } }
    LaunchedEffect(file.revision) { hold.clear() } // the letters are numbered afresh after a change
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { app.fullScreen = false } }
    val startEditing = { editing = true; chrome = true; searchOpen = false }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current

    BackHandler {
        when {
            move.active -> move.cancel()
            hold.active -> hold.clear()
            app.fullScreen -> { app.fullScreen = false; chrome = true }
            fileTool != null -> fileTool = null
            panel != null -> panel = null
            tools.tool != null -> tools.tool = null
            editing -> editing = false
            searchOpen -> { searchOpen = false; searchText = ""; r.endSearch() }
            else -> app.closeToHome()
        }
    }
    LaunchedEffect(searchText) {
        if (!searchOpen) return@LaunchedEffect
        delay(SEARCH_WAIT_MS) // search when typing pauses
        if (searchText != r.query) r.search(searchText, reduce)
    }

    val barPx = with(density) { (LeafSpace.s10 + LeafSpace.s3).dp.toPx() }
    val full = app.fullScreen && !editing && !searchOpen
    val edge = with(density) { LeafSpace.s3.dp.toPx() }
    val topPx = if (full) edge else WindowInsets.statusBars.getTop(density) + barPx
    val bottomPx = if (full) edge else WindowInsets.navigationBars.getBottom(density) + barPx
    FullScreen(full)

    Box(Modifier.fillMaxSize().background(c.canvas).onGloballyPositioned { tools.sign.root = it }) {
        PageCanvas(r, topPx, bottomPx, app.pageLayout, app.coverAlone, dark = app.darkPages && !editing, tools = if (editing) tools else null, hold = hold, onHold = { p ->
            if (!tools.sign.active && !move.active && (!editing || tools.tool == null) && hold.hold(p)) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }, onTap = { p ->
            if (move.active) return@PageCanvas // Done or Cancel first, so a stray tap loses nothing
            if (hold.active) { hold.clear(); return@PageCanvas }
            r.pageAt(p)?.let { r.aim(it.first) } // of two pages side by side, the one touched is the current one
            if (full) { app.fullScreen = false; chrome = true; return@PageCanvas }
            if (tools.sign.active) return@PageCanvas // a signature is being placed: a tap elsewhere changes nothing
            val placing = tools.tool?.takeIf { editing && it.taps }
            val at = r.pageAt(p)
            if (placing == PhoneTool.EditText) {
                if (at != null) scope.launch {
                    val run = taps.runAt(at.first, at.second, at.third)
                    if (run != null) taps.run = run else app.toast = "There are no words of the page's own there. Tap right on a line of text."
                }
                return@PageCanvas
            }
            if (placing == PhoneTool.Field && at != null) { // on a field that is there: move it; anywhere else: a new one
                scope.launch { val hit = taps.fieldSpotAt(at.first, at.second, at.third); if (tools.tool == PhoneTool.Field) { if (hit != null) move.start(hit.first, hit.second) else tools.tap(at.first, at.second, at.third) } }
                return@PageCanvas
            }
            if (placing != null) { at?.let { (i, fx, fy) -> tools.tap(i, fx, fy) }; return@PageCanvas }
            val plain = editing && tools.tool == null
            if (plain) tools.looking?.cancel()
            val job = scope.launch {
                /** The person has gone on to a tool while Leaf was still looking: nothing may open over it. */
                fun late() = plain && (tools.tool != null || tools.sign.active)
                // a form field to fill (reading or editing), then a note to read or change, then a link
                if (at != null && tools.tool == null) {
                    taps.fieldAt(at.first, at.second, at.third)?.let { if (!late()) taps.field = it; return@launch }
                    if (!late()) taps.noteAt(at.first, at.second, at.third)?.let { if (!late()) { if (editing && it.kind == leaf.pdf.NoteKind.Picture) move.start(it) else taps.note = it }; return@launch }
                }
                val l = r.linkAt(p, with(density) { LeafSpace.s3.dp.toPx() })
                when {
                    l == null -> {
                        if (!late()) chrome = !chrome
                        // Sign may already be open: it still lands on this spot
                        if (plain && editing && (tools.tool == null || tools.tool == PhoneTool.Sign)) tools.spot = at
                    }
                    late() -> { }
                    l.destPage != null -> r.goToPage(l.destPage!!, reduceMotion = reduce)
                    isOpenableAddress(l.uri!!) -> askLink = l.uri
                    else -> refusedLink = l.uri
                }
            }
            if (plain) tools.looking = job
        })

        if ((chrome && !full) || searchOpen || editing) Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(c.bg).statusBarsPadding()) {
            if (tools.sign.active) Row(Modifier.fillMaxWidth().height(leaf.ui.theme.LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tools.sign.phase != SignPhase.Drawing) Txt("Place your signature", Leaf.type.heading, maxLines = 1)
            } else if (move.active) Row(Modifier.fillMaxWidth().height(leaf.ui.theme.LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s5.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt("Move the ${move.thing}", Leaf.type.heading, maxLines = 1)
            } else if (editing) Row(Modifier.fillMaxWidth().height(leaf.ui.theme.LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(LeafIcons.Check, "Done editing", { tools.tool = null; tools.spot = null; editing = false })
                Column(Modifier.weight(1f).padding(horizontal = LeafSpace.s2.dp)) {
                    Txt("Editing", Leaf.type.heading, maxLines = 1)
                    Txt(if (file.dirty) "Changes not saved yet" else "No unsaved changes", Leaf.type.caption, c.textMuted, maxLines = 1)
                }
                IconBtn(LeafIcons.Undo, "Undo", app::undo, enabled = file.canUndo && app.busy == null)
                IconBtn(LeafIcons.Redo, "Redo", app::redo, enabled = file.canRedo && app.busy == null)
                LeafButton(if (file.copyOnly) "Save a copy" else "Save", { app.save() }, enabled = file.dirty && app.busy == null, primary = true)
            } else if (!searchOpen) Row(Modifier.fillMaxWidth().height(leaf.ui.theme.LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(LeafIcons.ArrowBack, "Close this file and go back to Home", app::closeToHome)
                Row(
                    Modifier.weight(1f).height(leaf.ui.theme.LeafTouch.target.dp).clickable(role = Role.Button, onClickLabel = "See the open files or open another") { filesOpen = true }.padding(horizontal = LeafSpace.s2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
                ) {
                    Txt(file.name, Leaf.type.heading, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    val open = app.parked.size + 1
                    if (open > 1) Txt("$open", Leaf.type.label, c.text, Modifier.background(c.accentSoft, RoundedCornerShape(LeafRadius.full.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s1.dp).semantics { contentDescription = "$open files open" })
                }
                IconBtn(LeafIcons.Search, "Find words in this file", { searchOpen = true; chrome = true })
                IconBtn(LeafIcons.MenuBook, "Contents, pages and notes", { panel = Panel.Contents })
                IconBtn(LeafIcons.Edit, "Mark up, sign and edit this file", { editing = true; chrome = true })
                Box {
                    IconBtn(LeafIcons.MoreHoriz, "More", { menu = true })
                    if (menu) MoreSheet(
                        onDismiss = { menu = false },
                        sections = sections(), extra = extras(), everywhere = everywhere(app), pages = r.pageCount,
                        goToPage = { r.goToPage(it, reduceMotion = reduce) },
                    )
                }
            } else SearchBar(r, searchText, { searchText = it }, onClose = { searchOpen = false; searchText = ""; r.endSearch() }, onList = { panel = Panel.Results })
            Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 1.dp).background(c.border))
        }

        // on the page the signature lies under the bars, like the page itself; on its way there it passes over everything
        if (tools.sign.phase != SignPhase.Moving) { SignPicture(tools.sign); SignHandles(tools.sign) }
        MoveHandles(move, file)
        if (tools.sign.active) SignBar(tools.sign, app, Modifier.align(Alignment.BottomCenter))
        else if (move.active) MoveBar(move, app, Modifier.align(Alignment.BottomCenter))
        else if (hold.active) PickedBar(hold, tools, app.busy == null, startEditing, Modifier.align(Alignment.BottomCenter))
        else if (editing) ToolBar(tools, Modifier.align(Alignment.BottomCenter))
        else if (chrome && !full && !searchOpen) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = LeafSpace.s4.dp)) {
            val shape = RoundedCornerShape(LeafRadius.full.dp)
            Row(
                Modifier.background(c.surface, shape).border(1.dp, c.border, shape).clickable(role = Role.Button, onClickLabel = "Go to a page") { goTo = true }
                    .defaultMinSize(minHeight = LeafSpace.s10.dp).padding(horizontal = LeafSpace.s5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Txt(r.whereText, Leaf.type.label) }
        }

        panel?.let { p -> SidePanel(r, p, onPick = { panel = it }, onClose = { panel = null }, reduce = reduce, title = file.name, onHold = { hold.menu = PageSpot(it, null) }) }
        app.busy?.let { b -> BusyBar(b.label, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = LeafSpace.s10.dp + LeafSpace.s4.dp)) }
        ReadAloudBar(readAloud, onVoice = { voiceOpen = true }, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = (LeafSpace.s10 + LeafSpace.s6).dp))
        fileTool?.let { t -> FileToolPage(app, file, t, startTool = { pt -> fileTool = null; editing = true; tools.tool = pt }) { fileTool = null } }
        SignSheet(tools.sign, tools)
        if (tools.sign.phase == SignPhase.Moving) SignPicture(tools.sign)
        SignJourney(tools.sign)
    }

    if (goTo) GoToPageDialog(r, onClose = { goTo = false }, reduce = reduce)
    if (voiceOpen) VoiceDialog(readAloud) { voiceOpen = false }
    if (filesOpen) OpenFilesDialog(app, file) { filesOpen = false }
    if (layoutOpen) LayoutDialog(app, r) { layoutOpen = false }
    PageMenu(app, file, hold, tools) { panel = null; startEditing() }
    PlacingDialog(tools)
    AreaWordsSheet(app, tools.words)
    Choosers(app, tools)
    FieldDialog(app, taps)
    NoteDialog(app, taps, editing, move)
    TextRunDialog(app, taps)
    if (certOpen) CertSignDialog(app, file, onClose = { certOpen = false })
    BlackOutFlow(app, file, tools)
    tools.linkDraft?.let { d -> LinkDialog(app, file, d, onClose = { tools.linkDraft = null }) }
    askLink?.let { uri ->
        LeafDialog("Open this web address?", { askLink = null }, content = {
            Txt(uri, Leaf.type.body, maxLines = 4)
            Txt("It opens in another app, outside Leaf.", Leaf.type.caption, c.textMuted)
        }) {
            LeafButton("Cancel", { askLink = null })
            LeafButton("Open", {
                askLink = null
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) } catch (e: ActivityNotFoundException) { linkProblem = uri }
            }, primary = true)
        }
    }
    refusedLink?.let { uri ->
        LeafDialog("Leaf does not open this kind of link", { refusedLink = null }, content = {
            Txt("For your safety Leaf only opens web and email links. This one points to: $uri", Leaf.type.body)
        }) { LeafButton("OK", { refusedLink = null }, primary = true) }
    }
    linkProblem?.let { uri ->
        LeafDialog("Could not open the link", { linkProblem = null }, content = {
            Txt("No app on this phone can open $uri.", Leaf.type.body)
        }) { LeafButton("OK", { linkProblem = null }, primary = true) }
    }
}

class MenuItem(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val action: () -> Unit)
class MenuSection(val title: String, val items: List<MenuItem>)

/** The reader's More: a sheet from the bottom with the file's actions in named groups, each with its icon (thumb reach, no long dropdown). */
@Composable
private fun MoreSheet(onDismiss: () -> Unit, sections: List<MenuSection>, extra: List<MenuItem>, everywhere: List<Found>, pages: Int, goToPage: (Int) -> Unit) {
    var query by remember { mutableStateOf("") }
    val c = Leaf.colors
    val shape = RoundedCornerShape(topStart = LeafRadius.xl.dp, topEnd = LeafRadius.xl.dp)
    androidx.compose.ui.window.Dialog(onDismiss, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onDismiss), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(MORE_HEIGHT).background(c.bg, shape).border(1.dp, c.border, shape)
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.navigationBarsPadding().imePadding(),
            ) {
                SheetHandle()
                Column(
                    Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
                    verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
                ) {
                    ToolSearchBox(query) { query = it }
                    if (query.isNotBlank()) {
                        val inFile = (sections.flatMap { it.items } + extra).map { m ->
                            val about = fileThings.firstOrNull { it.label == m.label }
                            Found(m.label, about?.does.orEmpty(), m.icon, about?.words.orEmpty(), m.action)
                        }
                        val jump = leaf.pdf.typedPageJump(query)?.takeIf { it in 1..pages }?.let { n -> Found("Go to page $n", "This file has $pages pages.", LeafIcons.MenuBook, emptyList()) { goToPage(n - 1) } }
                        SearchResults(listOfNotNull(jump) + search(inFile + everywhere, query), query) { onDismiss(); it.run() }
                    } else for (sec in sections.filter { it.items.isNotEmpty() }) {
                        SectionTitle(sec.title)
                        ListGroup(sec.items) { item -> ListRow(item.label, icon = item.icon, onClick = { onDismiss(); item.action() }) }
                    }
                }
            }
        }
    }
}

private const val MORE_HEIGHT = 0.85f

@Composable
private fun SearchBar(r: ReaderState, text: String, onText: (String) -> Unit, onClose: () -> Unit, onList: () -> Unit) {
    val c = Leaf.colors
    val reduce = LocalReduceMotion.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(text, onText, "Find words in this file", Modifier.weight(1f), focus = focus, leading = LeafIcons.Search, onDone = { r.search(text, reduce) })
            IconBtn(LeafIcons.Close, "Close find", onClose)
        }
        if (r.query.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            val n = r.hits.size
            val pages = r.hits.map { it.page }.distinct().size
            val summary = when {
                n == 0 && r.searching -> "Looking… page ${r.searched + 1} of ${r.pageCount}"
                n == 0 -> "No matches for “${r.query}”."
                else -> "${r.current + 1} of $n" + (if (r.searching) " so far" else "") + " · on $pages ${if (pages == 1) "page" else "pages"}"
            }
            Column(Modifier.weight(1f).padding(start = LeafSpace.s2.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                Txt(summary, Leaf.type.label, maxLines = 1)
                if (!r.searching && r.noTextPages > 0) Txt(
                    if (r.noTextPages == 1) "1 page is a picture of text and could not be searched." else "${r.noTextPages} pages are pictures of text and could not be searched.",
                    Leaf.type.caption, c.textMuted, maxLines = 2,
                )
            }
            IconBtn(LeafIcons.ExpandLess, "Previous match", { r.goToHit(r.current - 1, reduce) }, enabled = n > 0)
            IconBtn(LeafIcons.ExpandMore, "Next match", { r.goToHit(r.current + 1, reduce) }, enabled = n > 0)
            IconBtn(LeafIcons.Subject, "List of matches", onList, enabled = n > 0)
        }
    }
}

@Composable
private fun GoToPageDialog(r: ReaderState, onClose: () -> Unit, reduce: Boolean) {
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val go = {
        val t = parseTypedPage(text, r.pageCount)
        if (t.index != null) { r.goToPage(t.index!!, reduceMotion = reduce); onClose() } else problem = t.problem
    }
    LeafDialog("Go to a page", onClose, content = {
        Field(text, { text = it.filter(Char::isDigit); problem = null }, "Page number, 1 to ${r.pageCount}", number = true, error = problem != null, onDone = go, focus = focus)
        problem?.let { Txt(it, Leaf.type.caption, Leaf.colors.danger, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
    }) {
        LeafButton("Cancel", onClose)
        LeafButton("Go", go, primary = true)
    }
}

/** The pages, drawn from the reader state, with pinch, pan, fling, double tap and tap. */
@Composable
private fun PageCanvas(r: ReaderState, topPx: Float, bottomPx: Float, layout: leaf.pdf.PageLayout, cover: Boolean, dark: Boolean, tools: ToolState?, hold: HoldState, onHold: (Offset) -> Unit, onTap: (Offset) -> Unit) {
    val holdNow by rememberUpdatedState(hold)
    val onHoldNow by rememberUpdatedState(onHold)
    val onTapNow by rememberUpdatedState(onTap)
    val toolsNow by rememberUpdatedState(tools)
    val scope = rememberCoroutineScope()
    val c = Leaf.colors
    val density = LocalDensity.current
    val reduce = LocalReduceMotion.current
    val decay = rememberSplineBasedDecay<Float>()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(density) { LeafSpace.s3.dp.toPx() }
    LaunchedEffect(r, size, topPx, bottomPx, layout, cover) { r.layout(size.width, size.height, margin, margin, topPx, bottomPx, layout, cover) }
    val byPage = remember(r.hits) { r.hits.withIndex().groupBy { it.value.page } }
    Canvas(
        Modifier.fillMaxSize().onSizeChanged { size = it }
            .semantics { contentDescription = "${r.whereText}. Pinch to zoom; double tap to zoom in or out."; onLongClick("Open the menu of page ${r.currentPage + 1}") { holdNow.menu = PageSpot(r.currentPage, null); true }
                customActions = listOf(CustomAccessibilityAction("Next page") { r.step(1, reduce) }, CustomAccessibilityAction("Page before") { r.step(-1, reduce) }) }
            .pointerInput(r) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    r.stop()
                    val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    var moving = false; var pinched = false
                    var pan = Offset.Zero; var zoom = 1f
                    // with a tool chosen, one finger on a page uses the tool; two fingers still move and zoom the page
                    val t = toolsNow?.takeIf { it.tool != null }
                    val startPage = if (t != null) r.pageAt(down.position)?.first else null
                    var drawing = false
                    val h = holdNow
                    if (t == null) h.grab(down.position, LeafSpace.s7.dp.toPx())
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.none { it.pressed }) break
                        if (h.pulling) { // held words, or one of their handles: the finger picks more words
                            ev.changes.firstOrNull { it.id == down.id }?.let { h.pull(it.position); it.consume() } // the tap detector has already used the move, so it does not count as one
                            continue
                        }
                        if (ev.changes.count { it.pressed } > 1) {
                            pinched = true
                            if (drawing) { t!!.cancel(); drawing = false; moving = true }
                        }
                        val z = ev.calculateZoom(); val p = ev.calculatePan()
                        if (drawing) {
                            ev.changes.firstOrNull { it.id == down.id }?.let { ch -> val (fx, fy) = r.pointOn(startPage!!, ch.position); t!!.move(fx, fy); ch.consume() }
                            continue
                        }
                        if (!moving) {
                            pan += p; zoom *= z
                            if (pan.getDistance() > viewConfiguration.touchSlop || abs(1 - zoom) * ev.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop) {
                                if (t != null && startPage != null && !pinched) {
                                    drawing = true
                                    val (fx, fy) = r.pointOn(startPage, down.position)
                                    val (mx, my) = r.pointOn(startPage, ev.changes.first().position)
                                    scope.launch { if (t.start(startPage, fx, fy)) t.move(mx, my) }
                                    ev.changes.forEach { it.consume() }
                                    continue
                                }
                                moving = true
                            }
                        }
                        if (moving) {
                            val cen = ev.calculateCentroid(useCurrent = false)
                            if (z != 1f && cen.isSpecified()) r.zoomBy(z, cen.x, cen.y)
                            if (pinched || !r.turns) r.panBy(p.x, p.y) else r.turnBy(p.x)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        ev.changes.firstOrNull { it.id == down.id }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                    }
                    if (h.pulling) h.release()
                    else if (drawing) t!!.end()
                    else if (r.turnX != 0f) r.endTurn(if (pinched) 0f else tracker.calculateVelocity().x, TURN_SPEED_DP.dp.toPx(), reduce)
                    else if (moving && !pinched && !r.turns) { val v = tracker.calculateVelocity(); r.fling(v.x, v.y, decay) }
                }
            }
            .pointerInput(r) { detectTapGestures(onTap = { onTapNow(it) }, onLongPress = { onHoldNow(it) }, onDoubleTap = { r.toggleZoom(it, reduce) }) },
    ) {
        @Suppress("UNUSED_VARIABLE") val tick = r.drawn // draw again when pages arrive
        val z = r.zoom
        val hair = 1.dp.toPx()
        val look = if (dark) DarkPage else null
        val over = if (dark) BlendMode.Screen else BlendMode.Multiply // found words must stand out on dark paper too
        for (i in r.visible()) {
            val x = r.xOf(i); val y = r.yOf(i)
            val w = r.widths[i] * z; val h = r.heights[i] * z
            drawRect(if (dark) leaf.ui.theme.DarkColors.surface else c.page, Offset(x, y), Size(w, h))
            r.pageImage(i)?.let { img ->
                drawImage(img, dstOffset = IntOffset(x.roundToInt(), y.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()), colorFilter = look, filterQuality = FilterQuality.Medium)
            }
            r.tiles[i]?.let { t ->
                val k = z / t.zoomAt
                drawImage(t.image, dstOffset = IntOffset((x + t.left * k).roundToInt(), (y + t.top * k).roundToInt()),
                    dstSize = IntSize((t.image.width * k).roundToInt(), (t.image.height * k).roundToInt()), colorFilter = look, filterQuality = FilterQuality.Medium)
            }
            drawRect(c.border, Offset(x, y), Size(w, h), style = Stroke(hair))
            if (tools != null) drawToolPreview(tools, i, x, y, w, h, c.selection, hair, c.danger)
            tools?.spot?.let { (p, fx, fy) -> if (p == i && !tools.sign.active) { val at = Offset(x + fx * w, y + fy * h); drawCircle(c.accent, 7 * hair, at, style = Stroke(2 * hair)); drawCircle(c.accent, 2 * hair, at) } }
            if (hold.page == i) for (b in hold.rects) {
                val at = Offset(x + b.left * w, y + b.top * h); val sz = Size((b.right - b.left) * w, (b.bottom - b.top) * h)
                drawRect(c.selection, at, sz, alpha = 0.5f, blendMode = BlendMode.Multiply) // shows on light paper
                drawRect(c.selection, at, sz, alpha = 0.35f) // and on dark parts
            }
            byPage[i]?.forEach { (k, hit) ->
                for (b in hit.match.rects) {
                    val bx = x + b.left * w; val by = y + b.top * h; val bw = (b.right - b.left) * w; val bh = (b.bottom - b.top) * h
                    drawRoundRect(c.searchHighlight, Offset(bx - hair, by - hair), Size(bw + 2 * hair, bh + 2 * hair), CornerRadius(2 * hair), alpha = if (dark) 0.4f else if (k == r.current) 1f else 0.6f, blendMode = over)
                    if (k == r.current) drawRoundRect(c.accent, Offset(bx - 2 * hair, by - 2 * hair), Size(bw + 4 * hair, bh + 4 * hair), CornerRadius(3 * hair), style = Stroke(2 * hair))
                }
            }
        }
        hold.handles()?.let { (a, b) -> for (q in listOf(a, b)) { val p = q + Offset(0f, LeafSpace.s4.dp.toPx() / 2 + 2 * hair); drawCircle(c.bg, LeafSpace.s4.dp.toPx() / 2 + 2 * hair, p); drawCircle(c.accent, LeafSpace.s4.dp.toPx() / 2, p) } }
    }
}

private fun Offset.isSpecified() = !x.isNaN() && !y.isNaN()

/** A flick faster than this turns the page however short it was. */
private const val TURN_SPEED_DP = 300

private const val SEARCH_WAIT_MS = 350L

/**
 * What the finger is making on page [i] (at [x], [y], [w] x [h] on screen) before it becomes a note: marked words, the line being drawn,
 * lines waiting to be kept, the shape. Lines and shapes show in the pen's own colour, as they will look in the file.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawToolPreview(t: ToolState, i: Int, x: Float, y: Float, w: Float, h: Float, selection: Color, hair: Float, danger: Color) {
    // chosen black-out areas look as they do on Windows: the danger colour, see-through, with a solid edge
    for (b in t.blackBoxes) if (b.page == i) blackOutBox(Offset(x + b.left * w, y + b.top * h), Size((b.right - b.left) * w, (b.bottom - b.top) * h), danger)
    if (t.page == i) for (b in t.marked) {
        drawRect(selection, Offset(x + b.left * w, y + b.top * h), Size((b.right - b.left) * w, (b.bottom - b.top) * h), alpha = 0.5f, blendMode = BlendMode.Multiply)
    }
    val ink = Color(0xFF000000.toInt() or t.pen)
    val width = ToolState.PEN_WIDTH_PT / 612f * w // about the drawn width on a letter-size page
    fun line(points: List<leaf.pdf.PagePoint>) {
        if (points.size < 2) return
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(x + points[0].x * w, y + points[0].y * h)
            for (k in 1 until points.size) lineTo(x + points[k].x * w, y + points[k].y * h)
        }
        drawPath(path, ink, style = Stroke(maxOf(width, hair * 2), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
    if (t.inkPage == i) t.strokes.forEach(::line)
    if (t.page == i) line(t.stroke)
    val a = t.from; val b = t.to
    if (t.tool == PhoneTool.Measure) {
        val (mp, ma, mb) = t.measured ?: return
        if (mp != i) return
        val ax = x + ma.x * w; val ay = y + ma.y * h; val bx = x + mb.x * w; val by = y + mb.y * h
        if (t.measureArea) {
            drawRect(selection, Offset(minOf(ax, bx), minOf(ay, by)), Size(abs(bx - ax), abs(by - ay)), alpha = 0.25f)
            drawRect(danger, Offset(minOf(ax, bx), minOf(ay, by)), Size(abs(bx - ax), abs(by - ay)), style = Stroke(hair * 2))
        } else {
            drawLine(danger, Offset(ax, ay), Offset(bx, by), hair * 2, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(danger, hair * 4, Offset(ax, ay)); drawCircle(danger, hair * 4, Offset(bx, by))
        }
        return
    }
    if ((t.tool == PhoneTool.Link || t.tool == PhoneTool.Erase || t.tool == PhoneTool.ReadWords) && t.page == i && a != null && b != null) {
        drawRect(selection, Offset(x + minOf(a.x, b.x) * w, y + minOf(a.y, b.y) * h), Size(abs(b.x - a.x) * w, abs(b.y - a.y) * h), alpha = 0.35f)
        return
    }
    if (t.tool == PhoneTool.BlackOut && t.page == i && a != null && b != null) {
        blackOutBox(Offset(x + minOf(a.x, b.x) * w, y + minOf(a.y, b.y) * h), Size(abs(b.x - a.x) * w, abs(b.y - a.y) * h), danger)
        return
    }
    if (t.page == i && a != null && b != null) {
        val ax = x + a.x * w; val ay = y + a.y * h; val bx = x + b.x * w; val by = y + b.y * h
        val st = Stroke(maxOf(width, hair * 2))
        when (t.shape) {
            leaf.pdf.ShapeKind.Line, leaf.pdf.ShapeKind.Arrow -> drawLine(ink, Offset(ax, ay), Offset(bx, by), st.width, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            leaf.pdf.ShapeKind.Rectangle -> drawRect(ink, Offset(minOf(ax, bx), minOf(ay, by)), Size(abs(bx - ax), abs(by - ay)), style = st)
            leaf.pdf.ShapeKind.Ellipse -> drawOval(ink, Offset(minOf(ax, bx), minOf(ay, by)), Size(abs(bx - ax), abs(by - ay)), style = st)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.blackOutBox(at: Offset, size: Size, danger: Color) {
    drawRect(danger.copy(alpha = 0.40f), at, size)
    drawRect(danger, at, size, style = androidx.compose.ui.graphics.drawscope.Stroke(leaf.ui.theme.LeafFocus.width * density))
}
