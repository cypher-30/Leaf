package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTheme
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

private val PDFS = listOf(WindowsPicker.Filter("PDF documents", listOf("*.pdf")))
private val ALL_FILES = WindowsPicker.Filter("All files", listOf("*.*"))

/** Choose several PDFs at once (Merge). Empty when the dialog is cancelled. */
private fun pickFiles(parent: Frame, title: String): List<File> {
    WindowsPicker.open(parent, title, PDFS, multiple = true)?.let { return it }
    val d = FileDialog(parent, title, FileDialog.LOAD)
    d.isMultipleMode = true
    d.setFilenameFilter { _, n -> n.endsWith(".pdf", ignoreCase = true) }
    d.isVisible = true
    return d.files.toList()
}

/** Choose a folder (Batch). Null when the dialog is cancelled. */
private fun pickFolder(parent: Frame, title: String): File? {
    WindowsPicker.open(parent, title, emptyList(), folders = true)?.let { return it.firstOrNull() }
    val d = javax.swing.JFileChooser().apply { dialogTitle = title; fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; isAcceptAllFileFilterUsed = false }
    return if (d.showOpenDialog(parent) == javax.swing.JFileChooser.APPROVE_OPTION) d.selectedFile else null
}

/** Choose several pictures at once (Convert). Empty when the dialog is cancelled. */
private fun pickPictures(parent: Frame, title: String): List<File> {
    WindowsPicker.open(parent, title, listOf(WindowsPicker.Filter("Pictures", leaf.pdf.PICTURE_EXTENSIONS.map { "*.$it" }), ALL_FILES), multiple = true)?.let { return it }
    val d = FileDialog(parent, title, FileDialog.LOAD)
    d.isMultipleMode = true
    d.setFilenameFilter { _, n -> leaf.pdf.PICTURE_EXTENSIONS.any { n.endsWith(".$it", ignoreCase = true) } }
    d.isVisible = true
    return d.files.toList()
}

private fun pickFile(parent: Frame, title: String, save: Boolean, suggested: String? = null, folder: File? = null): File? {
    val modern = if (save) WindowsPicker.save(parent, title, PDFS, suggested, folder, "pdf") else WindowsPicker.open(parent, title, PDFS, startIn = folder)
    if (modern != null) {
        val f = modern.firstOrNull() ?: return null
        return if (save && !f.name.endsWith(".pdf", true)) File(f.path + ".pdf") else f
    }
    val d = FileDialog(parent, title, if (save) FileDialog.SAVE else FileDialog.LOAD)
    if (folder != null) d.directory = folder.path
    if (!save) d.setFilenameFilter { _, n -> n.endsWith(".pdf", ignoreCase = true) }
    if (suggested != null) d.file = suggested
    d.isVisible = true
    val name = d.file ?: return null
    return File(d.directory, if (save && !name.endsWith(".pdf", true)) "$name.pdf" else name)
}

private const val MIN_WINDOW_W = 640
private const val MIN_WINDOW_H = 460

/** About 80% of the usable screen (taskbar excluded), so there is breathing space and the whole window is visible. */
private fun startSize(): DpSize {
    val area = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val w = (area.width * 0.8).toInt().coerceIn(MIN_WINDOW_W, 1280).coerceAtMost(area.width)
    val h = (area.height * 0.8).toInt().coerceIn(MIN_WINDOW_H, 860).coerceAtMost(area.height)
    return DpSize(w.dp, h.dp)
}

/** Shown over the whole window while a file is dragged above it, so it is clear that letting go will open it. */
@Composable
private fun DropOverlay() {
    Box(Modifier.fillMaxSize().background(Leaf.colors.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.widthIn(max = 420.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                Icon(LeafIcons.UploadFile, null, Modifier.size(32.dp), tint = Leaf.colors.accent)
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                    Txt("Drop to open", Leaf.type.title)
                    Txt("Let go and Leaf opens this PDF.", Leaf.type.body, Leaf.colors.textMuted)
                }
            }
        }
    }
}

/** F034: asked once per tab before the first change to a signed file. The signed file itself is never saved over (Save is refused), so the changes go to a copy. */
@Composable
private fun SignedEditDialog(name: String, onCopy: () -> Unit, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Leaf.colors.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(440.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                Txt("This file is signed", Leaf.type.title)
                Txt("$name has a certificate signature. Changing it would break that signature, so Leaf keeps the signed file as it is: your changes can only be kept with Save a copy.", Leaf.type.body, Leaf.colors.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Change it and save a copy", onCopy, kind = ButtonKind.Primary)
                    LeafButton("Cancel", onCancel)
                }
            }
        }
    }
}

@Composable
private fun DiscardDialog(onKeep: () -> Unit, onDiscard: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Leaf.colors.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(420.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                Txt("You have changes that are not saved", Leaf.type.title)
                Txt("If you continue, these changes are lost. Use Save or Save a copy first to keep them.", Leaf.type.body, Leaf.colors.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Keep editing", onKeep)
                    LeafButton("Discard changes", onDiscard, kind = ButtonKind.Danger)
                }
            }
        }
    }
}

@Composable
private fun OpenLinkDialog(address: String, onCancel: () -> Unit, onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Leaf.colors.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(480.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                Txt("Open this link?", Leaf.type.title)
                Txt("This PDF wants to open the address below in your browser or email program. Only continue if you trust the PDF.", Leaf.type.body, Leaf.colors.textMuted)
                Txt(address, Leaf.type.body)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Open link", onOpen)
                    LeafButton("Cancel", onCancel, kind = ButtonKind.Secondary)
                }
            }
        }
    }
}

fun main(args: Array<String>) {
    val dir = RecentFiles.defaultDir()
    // F083: a Leaf is already running, so hand it the files (it opens them as tabs and comes to the front) and end.
    if (!SingleInstance.claim(dir)) { SingleInstance.handOver(dir, args.map { File(it) }); return }
    LeafCursors.warm(); leaf.pdf.jvm.PdfBoxTools.dataDir = dir
    // F083: the installed Leaf lists itself with Windows as a PDF program (the person still makes it the default in Windows' own page)
    DefaultPdfApp.offMarker = File(dir, "pdf-app-off")
    Thread({ runCatching { DefaultPdfApp().registerIfNeeded() } }, "leaf-pdf-app").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    leafApplication(args, singleInstanceDir = dir)
}

/** The keyboard key for a note tool's letter. */
private fun keyOf(t: NoteTool): Key = when (t.key) {
    'H' -> Key.H; 'U' -> Key.U; 'K' -> Key.K; 'C' -> Key.C; 'D' -> Key.D; 'S' -> Key.S; 'X' -> Key.X; else -> Key.T
}

/** The whole app. [onReady] hands the state to a checker (see OpenFlowCheck); the real main passes nothing. */
@OptIn(ExperimentalComposeUiApi::class)
fun leafApplication(args: Array<String>, recent: RecentFiles? = RecentFiles.default(), splash: Boolean = true,
    settings: SettingsStore? = if (recent == null) null else SettingsStore.default(), singleInstanceDir: File? = null, onReady: (AppState) -> Unit = {}) = application {
    // remember: the window title reads state.doc, so this scope re-runs after every open. Without remember, a fresh
    // empty AppState replaced the one holding the PDF the user had just chosen, and "nothing happened".
    val state = remember { AppState(recent, settings, SignatureStore.default(), PrintPresetStore.default(), recoveryStore = RecoveryStore.default(), stampStore = StampStore.default(), scanner = RealScanner, speech = RealSpeech).also { s -> s.startRecovery(); args.forEach { s.open(File(it), wait = true) }; onReady(s) } }
    // The splash only plays when Leaf starts empty (a PDF given on the command line goes straight to the reader). While it plays,
    // PDFium and PDFBox are loaded on a background thread so the first open is quick; the splash is cut short if a file opens first.
    var splashDone by remember { mutableStateOf(!splash || args.isNotEmpty()) }
    remember { if (!splashDone) Thread { leaf.pdf.jvm.Pdf.warmUp() }.apply { isDaemon = true; name = "leaf-warmup" }.start() }
    val frameRef = remember { arrayOfNulls<Frame>(1) }
    // F083: files from a second launch open here as tabs, and the window comes to the front (restored if minimised).
    remember {
        singleInstanceDir?.let { d ->
            SingleInstance.watch(d) { files ->
                javax.swing.SwingUtilities.invokeLater {
                    files.forEach { state.open(it) }
                    frameRef[0]?.let { f -> if (f.extendedState and Frame.ICONIFIED != 0) f.extendedState = f.extendedState and Frame.ICONIFIED.inv(); f.toFront(); f.requestFocus() }
                }
            }
        }
    }
    val windowState = rememberWindowState(position = WindowPosition.Aligned(Alignment.Center), size = startSize())
    val pickers = remember { WindowPickers { frameRef[0]!! } }
    val keyHandler = remember { leafKeyHandler(state, pickers) }
    Window(
        onCloseRequest = {
            val quit = { state.endRecoverySession(); exitApplication() } // ending on purpose: the safety copies are not needed
            if (state.busy != null) state.runWhenIdle { quit() } // let the running save or edit finish first
            else if (state.anyDirty) state.askDiscard = { quit() } else quit()
        },
        title = state.doc?.let { "${if (it.dirty) "* " else ""}${it.sourceName} - Leaf" } ?: "Leaf",
        icon = BitmapPainter(useResource("leaf-icon.png", ::loadImageBitmap)),
        state = windowState,
        onPreviewKeyEvent = keyHandler,
    ) {
        frameRef[0] = window
        // Measuring only (scrollCheck sets leaf.frameProbe): the time of every frame the window draws
        if (FrameProbe.enabled) LaunchedEffect(Unit) { while (true) androidx.compose.runtime.withFrameNanos { FrameProbe.frames.add(it) } }
        // Full screen: the window fills the screen; leaving puts it back as it was (floating or maximised).
        var placementBefore by remember { mutableStateOf(androidx.compose.ui.window.WindowPlacement.Floating) }
        LaunchedEffect(state.fullscreen) {
            val full = androidx.compose.ui.window.WindowPlacement.Fullscreen
            if (state.fullscreen && windowState.placement != full) { placementBefore = windowState.placement; windowState.placement = full }
            else if (!state.fullscreen && windowState.placement == full) windowState.placement = placementBefore
        }
        SideEffect { window.minimumSize = Dimension(MIN_WINDOW_W, MIN_WINDOW_H) }
        // The Windows title bar takes Leaf's own colours (the tab row's surface), dark when Leaf is dark, and follows every theme change.
        val darkBar = when (state.themeChoice) {
            leaf.ui.theme.ThemeChoice.System -> androidx.compose.foundation.isSystemInDarkTheme()
            leaf.ui.theme.ThemeChoice.Light -> false
            leaf.ui.theme.ThemeChoice.Dark -> true
        }
        LaunchedEffect(darkBar) {
            val c = if (darkBar) leaf.ui.theme.DarkColors else leaf.ui.theme.LightColors
            // the first run can come before Windows has made the window: try again for a few seconds
            for (attempt in 0 until 50) { if (WindowChrome.match(window, c.surface, c.text, darkBar)) break; kotlinx.coroutines.delay(100) }
        }
        // Measuring only: LEAF_DPI_LOG names a local file that gets the screen scale Leaf draws at (Compose's and Windows' view of it).
        System.getenv("LEAF_DPI_LOG")?.let { out ->
            val density = androidx.compose.ui.platform.LocalDensity.current.density
            LaunchedEffect(density) {
                kotlinx.coroutines.delay(2000) // after the window is shown and the title bar colours were asked for
                val t = window.graphicsConfiguration.defaultTransform
                for (pass in 0 until 2) runCatching {
                    if (pass == 1) kotlinx.coroutines.delay(4000); File(out).appendText("compose density=$density awt scaleX=${t.scaleX} scaleY=${t.scaleY} window=${window.width}x${window.height} title bar=${WindowChrome.lastResults} own title row=${WindowFrame.active} ${WindowFrame.problem ?: ""} insets=${window.insets} row=${WindowFrame.Hits.rowWidthPx}x${WindowFrame.Hits.rowHeightPx} content=${window.contentPane.width}x${window.contentPane.height} buttons=${WindowFrame.Hits.buttons} max=${WindowFrame.Hits.maxButton}\n") }
            }
        }
        // Leaf's own title row instead of Windows' title bar, once the window is on screen (stays Windows' bar if that fails)
        var ownTitleRow by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            for (attempt in 0 until 50) {
                if (window.isShowing) { ownTitleRow = WindowFrame.install(window); break }
                kotlinx.coroutines.delay(100)
            }
        }
        LeafRoot(
            state, pickers, splashDone, onSplashDone = { splashDone = true },
            windowButtons = ownTitleRow, maximised = windowState.placement == androidx.compose.ui.window.WindowPlacement.Maximized,
        )
    }
}

/** Where files and folders are chosen and shown. The real app asks Windows; a test driver answers by itself so no dialog ever blocks it. */
interface LeafPickers {
    fun file(title: String, save: Boolean, suggested: String? = null, folder: File? = null): File?
    fun files(title: String): List<File>
    fun folder(title: String): File?
    fun pictures(title: String): List<File>
    /** Choose one comic book file (.cbz). Null when cancelled. */
    fun comic(title: String): File? = null
    /** Choose one file of any kind (Convert > Other files to PDF). Null when cancelled. */
    fun anyFile(title: String): File? = null
    /** Shows a file or folder in Windows. */
    fun show(f: File)
}

/** The file pickers for panels that need one deep inside a screen (Add picture, Sign). The window and the test driver each provide their own. */
val LocalPickers = androidx.compose.runtime.staticCompositionLocalOf<LeafPickers?> { null }

/** The real pickers: Windows' own dialogs over [frame]. */
class WindowPickers(private val frame: () -> Frame) : LeafPickers {
    override fun file(title: String, save: Boolean, suggested: String?, folder: File?) = pickFile(frame(), title, save, suggested, folder)
    override fun files(title: String) = pickFiles(frame(), title)
    override fun folder(title: String) = pickFolder(frame(), title)
    override fun pictures(title: String) = pickPictures(frame(), title)
    override fun anyFile(title: String): File? {
        WindowsPicker.open(frame(), title, listOf(ALL_FILES))?.let { return it.firstOrNull() }
        val d = FileDialog(frame(), title, FileDialog.LOAD); d.isVisible = true
        val n = d.file ?: return null; return File(d.directory, n)
    }
    override fun comic(title: String): File? {
        WindowsPicker.open(frame(), title, listOf(WindowsPicker.Filter("Comic books", listOf("*.cbz", "*.zip")), ALL_FILES))?.let { return it.firstOrNull() }
        val d = FileDialog(frame(), title, FileDialog.LOAD); d.setFilenameFilter { _, n -> n.endsWith(".cbz", true) || n.endsWith(".zip", true) }; d.isVisible = true
        val n = d.file ?: return null; return File(d.directory, n)
    }
    override fun show(f: File) { java.awt.Desktop.getDesktop().open(f) }
}

/** The window's keyboard shortcuts as one function, so the real window and the test driver use exactly the same rules. */
fun leafKeyHandler(state: AppState, pickers: LeafPickers): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { e ->
            // typing a page number in the toolbar: plain keys and text editing belong to the box, other shortcuts still work
            if (state.pageBoxFocused && e.key != Key.F11 && (!e.isCtrlPressed || e.key == Key.A || e.key == Key.C || e.key == Key.V || e.key == Key.X || e.key == Key.Z || e.key == Key.Y)) false
            else if (e.type == KeyEventType.KeyDown && e.key == Key.F11 && state.doc != null && !state.paletteOpen) { state.toggleFullscreen(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.fullscreen && !state.paletteOpen && !state.noteEditing && !state.formEditing) { state.exitFullscreen(); true }
            else if (e.type == KeyEventType.KeyDown && (e.key == Key.PageDown || e.key == Key.PageUp) && !e.isCtrlPressed && !e.isAltPressed && state.readerVisible && !state.paletteOpen && !state.noteEditing && !state.formEditing && state.passwordPrompt == null) {
                state.pageStep(if (e.key == Key.PageDown) 1 else -1); true
            }
            else if (e.type == KeyEventType.KeyDown && (e.key == Key.Menu || (e.key == Key.F10 && e.isShiftPressed)) && state.doc != null && (state.readerVisible || state.organiseOpen) && !state.paletteOpen) { state.openPageMenuFromKeyboard(); true }
            else if (e.type == KeyEventType.KeyDown && state.organiseOpen && !e.isCtrlPressed && !e.isAltPressed && !state.paletteOpen && !state.settingsOpen && !state.mergeOpen && !state.splitOpen &&
                (e.key == Key.DirectionLeft || e.key == Key.DirectionRight || e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.MoveHome || e.key == Key.MoveEnd)) {
                when (e.key) {
                    Key.DirectionLeft -> state.moveChosenPage(-1, 0, e.isShiftPressed); Key.DirectionRight -> state.moveChosenPage(1, 0, e.isShiftPressed)
                    Key.DirectionUp -> state.moveChosenPage(0, -1, e.isShiftPressed); Key.DirectionDown -> state.moveChosenPage(0, 1, e.isShiftPressed)
                    Key.MoveHome -> state.moveChosenPage(0, 0, e.isShiftPressed, to = 0); else -> state.moveChosenPage(0, 0, e.isShiftPressed, to = Int.MAX_VALUE)
                }
                true
            }
            else if (e.type == KeyEventType.KeyDown && !e.isCtrlPressed && !e.isAltPressed && (e.key == Key.MoveHome || e.key == Key.MoveEnd || e.key == Key.Spacebar || e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.DirectionLeft || e.key == Key.DirectionRight) && state.readingKey(e.key, e.isShiftPressed)) true
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.settingsOpen) { state.settingsOpen = false; true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.mergeOpen && !state.paletteOpen) { state.closeMerge(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.splitOpen && !state.paletteOpen) { state.closeSplit(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.compressOpen && !state.paletteOpen) { state.closeCompress(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.ocrOpen && !state.paletteOpen) { state.closeOcr(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.convertOpen && !state.paletteOpen) { state.closeConvert(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.printOpen && !state.paletteOpen) { state.closePrint(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.batchOpen && !state.paletteOpen) { state.closeBatch(); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.protectOpen && !state.paletteOpen && state.passwordPrompt == null) { state.closeProtect(); true }
            else if (e.type == KeyEventType.KeyDown && state.organiseOpen && !state.paletteOpen && !state.settingsOpen && !state.mergeOpen && !state.splitOpen && (e.key == Key.Escape || e.key == Key.Delete || (e.isCtrlPressed && e.key == Key.A))) {
                when (e.key) { Key.Escape -> state.closeOrganise(); Key.Delete -> state.deleteSelection(); else -> state.selectAllPages() }; true
            }
            else if (e.type == KeyEventType.KeyDown && state.notesOpen && !state.noteEditing && !e.isCtrlPressed && !e.isAltPressed && !state.paletteOpen && !state.settingsOpen && !state.mergeOpen && !state.splitOpen && !state.organiseOpen &&
                (e.key == Key.Escape || NoteTool.entries.any { it.built && keyOf(it) == e.key })) {
                // Letters pick a tool while the notes panel is open; Esc puts the tool down, and a second Esc closes the panel.
                if (e.key == Key.Escape) { if (state.noteTool != null) state.chooseTool(null) else state.closeNotes() }
                else state.chooseTool(NoteTool.entries.first { it.built && keyOf(it) == e.key })
                true
            }
            else if (state.formEditing && e.type == KeyEventType.KeyDown && (!e.isCtrlPressed || e.key == Key.Z || e.key == Key.Y)) false // typing in a field or choosing: keys belong to it
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && state.readerVisible && !state.paletteOpen && !state.settingsOpen && !state.noteEditing && state.escapePanel()) true // one Esc rule for every right-hand panel
            else if (state.noteEditing && e.type == KeyEventType.KeyDown && e.isCtrlPressed && (e.key == Key.Z || e.key == Key.Y)) false // typing in a note: Undo belongs to the text box
            else if (e.type != KeyEventType.KeyDown || !e.isCtrlPressed) false else when (e.key) {
                Key.Comma -> { state.settingsOpen = !state.settingsOpen; true }
                Key.W -> { state.closeActiveTab(); true }
                Key.Tab -> { state.cycleTab(if (e.isShiftPressed) -1 else 1); true }
                Key.O -> { pickers.file("Open a PDF", false)?.let { state.open(it) }; true }
                Key.S -> {
                    if (e.isShiftPressed) { saveCopyDialog(pickers, state) } else state.save(); true
                }
                Key.Z -> { if (e.isShiftPressed) state.redo() else state.undo(); true }
                Key.Y -> { state.redo(); true }
                Key.K -> { if (state.paletteOpen) state.closePalette() else state.openPalette(); true }
                Key.F -> { if (state.doc != null) { state.openSearch(); true } else false }
                Key.P -> { state.openPrint() }
                Key.R -> { if (e.isShiftPressed && state.doc != null) { state.toggleReadingView(); true } else false }
                Key.G -> state.askPageBox()
                else -> false
            }
}

/** Everything inside the window: tabs, Home or Reader, the full-page tools, the palette, dialogs. [dragDrop] is off for the offscreen test driver. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LeafRoot(
    state: AppState, pickers: LeafPickers, splashDone: Boolean, onSplashDone: () -> Unit, dragDrop: Boolean = true,
    windowButtons: Boolean = false, maximised: Boolean = false,
) {
    // Take keyboard focus at start so shortcuts such as Ctrl+O work on the Home screen before anything is clicked.
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { rootFocus.requestFocus() }
        androidx.compose.runtime.CompositionLocalProvider(LocalPickers provides pickers) {
        LeafTheme(state.themeChoice, state.reduceMotion) {
            var dropping by remember { mutableStateOf(false) }
            val dropTarget = remember {
                object : DragAndDropTarget {
                    override fun onEntered(event: DragAndDropEvent) { dropping = true }
                    override fun onExited(event: DragAndDropEvent) { dropping = false }
                    override fun onEnded(event: DragAndDropEvent) { dropping = false }
                    override fun onDrop(event: DragAndDropEvent): Boolean {
                        dropping = false
                        val files = runCatching {
                            (event.awtTransferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>()
                        }.getOrDefault(emptyList())
                        state.openDropped(files)
                        return files.isNotEmpty()
                    }
                }
            }
            // The title row (tabs and window buttons) sits above everything else, so a full-page tool or a question never covers
            // the window buttons. While a question is asked its tabs do nothing.
            val asking = state.passwordPrompt != null || state.insertAsk != null || state.ownerPrompt != null || state.askOpenLink != null ||
                state.askSignedEdit != null || state.askDiscard != null
            Column(
                Modifier.fillMaxSize()
                    // Focus rings show after Tab or arrow keys and go away on any mouse press, like other Windows programs
                    .onPreviewKeyEvent { e ->
                        state.stopAutoScroll?.let { stop -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { stop(); return@onPreviewKeyEvent true } }
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Tab || e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) leaf.ui.components.FocusVisuals.keyboardUsed()
                        false
                    }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                if (ev.type == androidx.compose.ui.input.pointer.PointerEventType.Press) leaf.ui.components.FocusVisuals.pointerUsed()
                            }
                        }
                    }
                    .focusRequester(rootFocus).focusable().dragAndDropTarget(
                    shouldStartDragAndDrop = { it.awtTransferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor) },
                    target = dropTarget,
                ),
            ) {
            if (!state.fullscreen) TitleRow(state, onOpen = { pickers.file("Open a PDF", false)?.let { state.open(it) } }, windowButtons = windowButtons, maximised = maximised, enabled = !asking)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // B004: under a full-page tool or a question, the reader (and Home) is still drawn but must not be read out or reached with Tab.
                val covered = state.readerCovered
                Column(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics {}.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier)) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (state.doc == null) {
                            Home(state) { pickers.file("Open a PDF", false)?.let { state.open(it) } }
                        } else {
                            // key: switching tabs starts the reader afresh, so nothing remembered by the previous tab (picture, scroll) leaks into this one.
                            androidx.compose.runtime.key(state.activeId) {
                                Reader(state, onHome = { state.showHome() }, onOpen = { pickers.file("Open a PDF", false)?.let { state.open(it) } }, onSaveCopy = { saveCopyDialog(pickers, state) })
                            }
                        }
                    }
                }
                if (!splashDone && state.doc == null) Splash(state.reduceMotion) { onSplashDone(); state.noteSplashDone() }
                if (state.mergeOpen) MergeScreen(
                    state,
                    onAddFiles = { state.addMergeFiles(pickers.files("Add PDFs to merge")) },
                    onMerge = {
                        val first = state.mergeItems.firstOrNull()?.file
                        val name = first?.name?.removeSuffix(".pdf")?.removeSuffix(".PDF")?.plus(" (merged).pdf") ?: "Merged.pdf"
                        pickers.file("Save the merged PDF as", true, name, first?.parentFile)?.let { state.merge(it) }
                    },
                )
                if (state.organiseOpen && state.doc != null) OrganiseScreen(
                    state,
                    onInsertFile = { pickers.file("Choose the PDF to take pages from", false)?.let { state.askInsert(it) } },
                    onReplaceFile = { pickers.file("Choose the PDF with the new pages", false)?.let { state.askReplace(it) } },
                    onExtract = {
                        val name = (state.doc?.sourceName ?: "pages").removeSuffix(".pdf").removeSuffix(".PDF") + " (pages).pdf"
                        pickers.file("Save the chosen pages as", true, name, state.active?.file?.parentFile)?.let { state.extractSelection(it) }
                    },
                )
                if (state.splitOpen) SplitScreen(
                    state,
                    onChooseFile = { pickers.file("Choose the PDF to split", false)?.let { state.setSplitSource(it) } },
                    onSplit = { state.split() },
                    onShowFolder = { f -> runCatching { pickers.show(f) } },
                )
                if (state.printOpen) PrintScreen(state, onShowQueue = { runCatching { Runtime.getRuntime().exec(arrayOf("rundll32", "printui.dll,PrintUIEntry", "/o")) } })
                if (state.batchOpen) BatchScreen(
                    state,
                    onAddFiles = { state.addBatchFiles(pickers.files("Choose the PDFs for the batch")) },
                    onChooseFolder = { pickers.folder("Choose the folder for the results")?.let { state.batchFolder = it } },
                    onAddFolder = { pickers.folder("Choose a folder: every PDF directly inside it is added")?.let { state.addBatchFolder(it) } },
                    onShowFolder = { f -> runCatching { pickers.show(f) } },
                )
                if (state.protectOpen) ProtectScreen(
                    state,
                    onChooseFile = { pickers.file("Choose the PDF", false)?.let { state.setProtectSource(it) } },
                    onOpenResult = { f -> state.closeProtect(); state.open(f) },
                    onShowFolder = { f -> runCatching { pickers.show(f) } },
                )
                if (state.convertOpen) ConvertScreen(
                    state,
                    onChooseFile = { pickers.file(if (state.convertMode == 2) "Choose the PDF whose words to save" else "Choose the PDF to turn into pictures", false)?.let { state.setConvertSource(it) } },
                    onAddPictures = { state.addPictures(pickers.pictures("Choose the pictures to put in a PDF")) },
                    onAddComic = { pickers.comic("Choose a comic book file (.cbz)")?.let { state.addComic(it) } },
                    onChooseDoc = { pickers.anyFile("Choose the file to turn into a PDF")?.let { state.chooseDocSource(it) } },
                    onStartPictures = { state.pagesToPictures() },
                    onStartPdf = { state.picturesToPdf() },
                    onStartText = { state.pdfToText() },
                    onOpenPdf = { f -> state.closeConvert(); state.open(f) },
                    onShowFolder = { f -> runCatching { pickers.show(f) } },
                )
                if (state.ocrOpen) OcrScreen(
                    state,
                    onChooseFile = { pickers.file("Choose the scanned PDF", false)?.let { state.setOcrSource(it) } },
                    onStart = { state.ocr() },
                    onOpenResult = { f -> state.closeOcr(); state.open(f) },
                    onShowFolder = { f -> runCatching { pickers.show(f) } },
                    onLanguageFolder = { runCatching { pickers.show(state.ocrLanguageFolder()) } },
                )
                if (state.compressOpen) CompressScreen(
                    state,
                    onChooseFile = { pickers.file("Choose the PDF to make smaller", false)?.let { state.setCompressSource(it) } },
                    onCompress = { state.compress() },
                    onChooseDamaged = { pickers.file("Choose the damaged PDF", false)?.let { state.chooseRepairFile(it) } },
                    onOpenResult = { f -> state.closeCompress(); state.open(f) },
                    onShowFolder = { f -> runCatching { pickers.show(f) } },
                )
                if (state.settingsOpen) SettingsScreen(state, onShowFolder = { state.dataFolder?.let { f -> runCatching { f.mkdirs(); pickers.show(f) } } })
                if (state.paletteOpen) {
                    val commands = remember(state.doc, state.revision, state.busy, state.recentList, state.themeChoice, state.reduceMotion, state.paletteOpen, state.tabs.toList(), state.activeId) {
                        paletteCommands(state, onOpen = { pickers.file("Open a PDF", false)?.let { state.open(it) } }, onSaveCopy = { saveCopyDialog(pickers, state) })
                    }
                    CommandPalette(state, commands)
                }
                if (dropping) DropOverlay()
                state.passwordPrompt?.let { p -> PasswordDialog(state, p) }
                state.insertAsk?.let { a -> InsertDialog(state, a) }
                state.ownerPrompt?.let { p -> OwnerPasswordDialog(state, p) }
                state.askOpenLink?.let { a ->
                    OpenLinkDialog(a, onCancel = { state.askOpenLink = null }, onOpen = { state.askOpenLink = null; state.openLinkInBrowser(a) })
                }
                state.askSignedEdit?.let { ask -> SignedEditDialog(ask.name, onCopy = { state.answerSignedEdit(true) }, onCancel = { state.answerSignedEdit(false) }) }
                state.askDiscard?.let { go ->
                    DiscardDialog(onKeep = { state.askDiscard = null }, onDiscard = { state.askDiscard = null; go() })
                }
            }
            }
        }
        }
}

private fun saveCopyDialog(pickers: LeafPickers, state: AppState) {
    val d = state.doc ?: return
    val suggested = d.sourceName.removeSuffix(".pdf") + " (copy).pdf"
    pickers.file("Save a copy", true, suggested)?.let { state.saveCopy(it) }
}
