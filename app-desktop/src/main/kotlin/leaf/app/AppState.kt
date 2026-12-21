package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import leaf.pdf.PageBitmap
import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.PageLink
import leaf.pdf.PdfDocument
import leaf.pdf.TextMatch
import leaf.pdf.jvm.Pdf
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.io.File

/**
 * A page picture ready for the screen. Marked unchangeable: Compose wraps the bitmap in a new Skia image every time it is drawn,
 * and for a changeable bitmap Skia copies every pixel (about 13 MB for one page at 150%) and uploads it again on each frame,
 * which made scrolling stutter. Nothing draws into these pictures after they are made.
 */
fun PageBitmap.toImageBitmap(): ImageBitmap {
    val bmp = Bitmap()
    bmp.allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE))
    bmp.installPixels(bgra)
    bmp.setImmutable()
    return bmp.asComposeImageBitmap()
}

/** A byte-budgeted cache of rendered pages. Keys carry the document revision so edits never show stale pages. */
fun PageBitmap.toPng(): ByteArray {
    val bmp = Bitmap()
    bmp.allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE))
    bmp.installPixels(bgra)
    return org.jetbrains.skia.Image.makeFromBitmap(bmp).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
}

class PageCache(private val maxBytes: Long = 256L * 1024 * 1024) {
    private val map = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {}
    private var bytes = 0L
    @Synchronized fun get(key: String): ImageBitmap? = map[key]
    @Synchronized fun put(key: String, img: ImageBitmap) {
        map.put(key, img)?.let { bytes -= it.width.toLong() * it.height * 4 }
        bytes += img.width.toLong() * img.height * 4
        val it = map.entries.iterator()
        while (bytes > maxBytes && it.hasNext()) {
            val e = it.next()
            if (map.size <= 1) break
            bytes -= e.value.width.toLong() * e.value.height * 4
            it.remove()
        }
    }
    @Synchronized fun clear() { map.clear(); bytes = 0 }
}

private const val MAX_HITS = 500

/** Edit text is off, works on the page itself with a small box under the line, or also shows the side panel. */
enum class EditTextStage { Off, OnPage, Panel }

/** One side of a picture, for cropping. */
enum class CropSide { Left, Top, Right, Bottom }

/** F020: a handle on the crop outline of a picture: an edge or a corner, and which sides of the kept part it moves. */
enum class CropHandle(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean, val words: String) {
    Left(true, false, false, false, "left edge"), Top(false, true, false, false, "top edge"),
    Right(false, false, true, false, "right edge"), Bottom(false, false, false, true, "bottom edge"),
    TopLeft(true, true, false, false, "top left corner"), TopRight(false, true, true, false, "top right corner"),
    BottomLeft(true, false, false, true, "bottom left corner"), BottomRight(false, false, true, true, "bottom right corner");

    /** Where the handle sits on the kept part [k] (fractions of the picture). */
    fun x(k: leaf.pdf.PageRect) = if (left) k.left else if (right) k.right else (k.left + k.right) / 2
    fun y(k: leaf.pdf.PageRect) = if (top) k.top else if (bottom) k.bottom else (k.top + k.bottom) / 2

    companion object {
        /**
         * The kept part after dragging handle [h] by [dx], [dy] (fractions of the picture) from [start], with the same limits as the sliders:
         * at most 80 per cent cut from any side, and at least a tenth of the picture kept each way.
         */
        fun moved(start: leaf.pdf.PageRect, h: CropHandle, dx: Float, dy: Float): leaf.pdf.PageRect {
            var l = start.left; var t = start.top; var r = start.right; var b = start.bottom
            if (h.left) l = (l + dx).coerceIn(0f, minOf(0.8f, r - 0.1f))
            if (h.right) r = (r + dx).coerceIn(maxOf(0.2f, l + 0.1f), 1f)
            if (h.top) t = (t + dy).coerceIn(0f, minOf(0.8f, b - 0.1f))
            if (h.bottom) b = (b + dy).coerceIn(maxOf(0.2f, t + 0.1f), 1f)
            return leaf.pdf.PageRect(l, t, r, b)
        }
    }
}

class AppState(
    private val recent: RecentFiles? = null, private val settings: SettingsStore? = null, private val signStore: SignatureStore? = null,
    private val printStore: PrintPresetStore? = null, private val tools: leaf.pdf.PdfTools = leaf.pdf.jvm.PdfBoxTools,
    private val recoveryStore: RecoveryStore? = null, private val stampStore: StampStore? = null,
    private val pdfApp: DefaultPdfApp = DefaultPdfApp(),
    /** Asks Windows to scan a page. Pretend unless Main.kt gives the real one, so tests and the driver never open Windows' scan window. */
    val scanner: ScannerRunner = PretendScanner(),
    /** Reads text aloud. Pretend unless Main.kt gives the real one, so tests and the driver never make a sound. */
    val speech: SpeechRunner = PretendSpeech(),
) {
    /** Every open file, in the order of the tab strip. */
    val tabs = androidx.compose.runtime.mutableStateListOf<DocTab>()
    /** The tab being shown, or null when the Home screen is showing. */
    var activeId by mutableStateOf<Int?>(null)
        private set
    private var nextTabId = 1
    /** True while a page that covers the window (a tool, Settings) or a question is in front of the reader: the reader is then hidden from screen readers and Tab (B004). */
    val readerCovered: Boolean get() = mergeOpen || (organiseOpen && doc != null) || splitOpen || printOpen || batchOpen || protectOpen || convertOpen || ocrOpen || compressOpen || settingsOpen ||
        passwordPrompt != null || ownerPrompt != null || askDiscard != null || askOpenLink != null || askSignedEdit != null || insertAsk != null
    /** Which files limit copying and the owner passwords typed for them (shared by every tool that copies; see [CopyLimits]). */
    val copyLimits = CopyLimits { tools.copyLimited(it) }
    val active: DocTab? get() = tabs.firstOrNull { it.id == activeId }
    /** The document of the tab being shown (null on Home). */
    val doc: PdfDocument? get() = active?.doc
    /** Mirrors doc.revision; reading it in composables makes them refresh after an edit, undo or redo. */
    val revision: Int get() = active?.revision ?: 0
    val anyDirty: Boolean get() = tabs.any { it.doc.dirty || it.inkBuffer.isNotEmpty() }
    private val saved = settings?.load() ?: LeafSettings()
    private var themeState by mutableStateOf(saved.theme)
    private var reduceState by mutableStateOf(saved.reduceMotion)
    private var defaultZoomState by mutableStateOf(saved.defaultZoom)
    /** Light, dark or follow Windows. Changing it is remembered for next time. */
    var themeChoice: ThemeChoice
        get() = themeState
        set(v) { themeState = v; persistSettings() }
    /** Turns off animation (the splash becomes a still logo, controls change instantly). */
    var reduceMotion: Boolean
        get() = reduceState
        set(v) { reduceState = v; persistSettings() }
    /** How wide pages are when a file opens (1 = fills the window). */
    var defaultZoom: Float
        get() = defaultZoomState
        set(v) { defaultZoomState = v; persistSettings() }
    private var pagesHiddenState by mutableStateOf(saved.pagesPanelHidden)
    /** The Pages / Contents list on the left is folded away to a slim strip. Remembered for next time. */
    var pagesPanelHidden: Boolean
        get() = pagesHiddenState
        set(v) { pagesHiddenState = v; persistSettings() }
    /**
     * Reading view: both side panels and the tool bar step aside so the pages get the whole window, like a PDF opened in a browser.
     * Any tool that needs its panel (Find, Add notes...) ends it. Different from full screen (F11), which also hides the title bar of the window.
     */
    var readingView by mutableStateOf(false)
        private set
    fun enterReadingView() {
        val t = active ?: return
        closeCurrentPanel(t)
        if (t.panel != null) t.panelHidden = true // a redaction that is still running keeps its tool, just folded away
        readingView = true
    }
    fun exitReadingView() { readingView = false }
    fun toggleReadingView() { if (readingView) exitReadingView() else enterReadingView() }
    /** Folds the tool panel away (the tool stays on) or brings it back. */
    fun hidePanel() { active?.let { if (it.panel != null) it.panelHidden = true } }
    fun showPanelAgain() { active?.panelHidden = false; readingView = false }
    private fun persistSettings() { settings?.save(LeafSettings(themeState, reduceState, defaultZoomState, pageLayout, coverAlone, pagesHiddenState)) }
    var settingsOpen by mutableStateOf(false)
    val dataFolder: File? get() = settings?.folder ?: recent?.folder
    var zoom: Float
        get() = active?.zoom ?: defaultZoomState
        set(v) { active?.zoom = v }
    var currentPage: Int
        get() = active?.currentPage ?: 0
        set(v) { active?.currentPage = v }
    var scrollRequest: Int?
        get() = active?.scrollRequest
        set(v) { active?.scrollRequest = v }
    /** With a scroll request: how far down the page (0..1) to bring into view, so a search hit is visible and not just its page. */
    var scrollFraction: Float
        get() = active?.scrollFraction ?: 0f
        set(v) { active?.scrollFraction = v }
    var message by mutableStateOf<Message?>(null)
    var askDiscard by mutableStateOf<(() -> Unit)?>(null)
    /** Web address waiting for the user to say yes before it is opened in the browser. */
    var askOpenLink by mutableStateOf<String?>(null)
    /** Recently opened files, newest first; empty unless a [RecentFiles] store was given (only the real app gives one). */
    var recentList by mutableStateOf<List<RecentFiles.Entry>>(recent?.list() ?: emptyList())
        private set
    /** The shown tab's page pictures, link boxes and render queue (only used while a document is showing). */
    val cache: PageCache get() = active!!.cache
    val linkCache: java.util.concurrent.ConcurrentHashMap<String, List<PageLink>> get() = active!!.linkCache
    val renderQueue: RenderQueue<ImageBitmap> get() = active!!.renderQueue

    class Message(val title: String, val body: String, val danger: Boolean)

    fun refresh() { active?.refresh() }

    private var firstPageLogged = false
    private var homeLogged = false
    /**
     * Only when the LEAF_TIMING environment variable names a file: appends how long after the process started the
     * first page (or the Home screen) appeared. Local file, nothing sent anywhere; used to measure cold start.
     */
    fun noteFirstPage() { if (!firstPageLogged) { firstPageLogged = true; logTiming("first page shown") } }
    fun noteSplashDone() = logTiming("splash finished")
    fun noteHomeShown() { if (!homeLogged) { homeLogged = true; logTiming("home shown") } }

    private fun logTiming(what: String) {
        val out = System.getenv("LEAF_TIMING") ?: return
        val now = java.time.Instant.now()
        val own = ProcessHandle.current()
        fun since(h: ProcessHandle?) = h?.info()?.startInstant()?.orElse(null)?.let { java.time.Duration.between(it, now).toMillis() }
        File(out).appendText("$what: ${since(own)} ms after JVM process start, ${since(own.parent().orElse(null))} ms after launcher start\n")
    }

    /**
     * What Leaf is doing in the background, in plain words ("Turning the page"), or null when idle. Opening, editing, undoing
     * and saving all run on one background worker so the window never freezes on a big file; while one is running the others are
     * refused (their buttons are disabled), and the document stays readable: the old version is shown until the new one is ready.
     */
    var busy by mutableStateOf<String?>(null)
        private set
    private val idleLock = Any()
    private var afterIdle: (() -> Unit)? = null

    /**
     * Runs [action] on the UI thread as soon as nothing is running: now if idle, else right after the current operation ends.
     * Used when the window is closed mid-save so the save is never cut off. The check and the hand-over happen under one lock,
     * so an operation finishing at that very moment cannot leave the action waiting forever.
     */
    fun runWhenIdle(action: () -> Unit) {
        val now = synchronized(idleLock) { if (busy == null) true else { afterIdle = action; false } }
        if (now) javax.swing.SwingUtilities.invokeLater(action)
    }

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "leaf-edit").apply { isDaemon = true } }

    /** Starts [work] on the worker, or runs it right here when [wait] (startup and offscreen checks). Ignored if something is already running. */
    private fun background(label: String, wait: Boolean = false, onError: (Exception) -> Unit, work: () -> Unit) {
        if (busy != null) return
        busy = label
        val run = {
            try { work() } catch (e: Exception) { onError(e) } finally {
                val next = synchronized(idleLock) { busy = null; afterIdle.also { afterIdle = null } }
                next?.let { javax.swing.SwingUtilities.invokeLater(it) }
            }
        }
        if (wait) run() else worker.execute(run)
    }

    private fun sameFile(a: File?, b: File): Boolean = a != null && runCatching { a.canonicalPath.equals(b.canonicalPath, ignoreCase = true) }.getOrDefault(false)

    /**
     * Opens [file] in a new tab, or shows its tab if it is already open (so one file is never open twice, which would let two tabs
     * save over each other). Opening never replaces or closes another tab, so unsaved edits elsewhere are safe.
     */
    // ---- Side by side (F004) ----
    /** The tab shown beside the active one (read only), or null. */
    var sideId by mutableStateOf<Int?>(null)
    val sideTab: DocTab? get() = sideId?.let { id -> tabs.firstOrNull { it.id == id && it.id != activeId } }
    /** The side pane follows the main side page for page. */
    var scrollTogether by mutableStateOf(true)
    /** Set while a file opened for Compare's "Side by side" should go beside tab [besideAfterOpen] instead of in front. */
    private var besideAfterOpen: Int? = null

    /** Shows [tab] beside the active file. */
    fun showBeside(tab: DocTab) {
        if (active == null || tab.id == activeId || tab !in tabs) return
        sideId = tab.id; message = null
    }
    /** From the palette: the next open file goes beside this one; with only one file open, says what to do. */
    fun showBesideNext(): Boolean {
        val a = active ?: return false
        val others = tabs.filter { it.id != a.id }
        if (others.isEmpty()) { message = Message("Open a second PDF first", "Side by side shows two open files next to each other. Open another PDF (Ctrl+O), then choose this again, or right-click its tab.", false); return true }
        showBeside(others.firstOrNull { it.id != sideId } ?: others.first()); return true
    }
    fun closeBeside() { sideId = null }
    /** The side file becomes the one worked on, and the main one goes beside it. */
    fun swapSides() { val s = sideTab ?: return; show(s) }
    /** F067 + F004: shows the compared file beside this one, scrolling together; opens it first when it is not open yet. */
    fun compareSideBySide(wait: Boolean = false) {
        val t = active ?: return
        val other = t.compareOther ?: return
        scrollTogether = true
        val open = tabs.firstOrNull { sameFile(it.file, other) }
        if (open != null) { showBeside(open); return }
        besideAfterOpen = t.id
        open(other, wait)
    }

    fun open(file: File, wait: Boolean = false) {
        tabs.firstOrNull { sameFile(it.file, file) }?.let { show(it); return }
        if (busy != null) { // a click or drop during another job must say why nothing happened
            message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false)
            return
        }
        if (!file.name.endsWith(".pdf", ignoreCase = true) && convertibleForOpening(file)) { openConverted(file, wait); return }
        background("Opening ${file.name}", wait, onError = {
            message = Message("Could not open this file", "${file.name} is not a PDF Leaf can read, or it is damaged. (${it.message ?: "no detail"})", true)
        }) {
            if (tools.protection(file) == leaf.pdf.Protection.NeedsPassword) { passwordPrompt = PasswordPrompt(file, wrong = false); message = null; return@background }
            val d = Pdf.open(file)
            val tab = DocTab(nextTabId++, file, d, defaultZoomState).also { it.refresh() }
            active?.releaseMemory()
            tabs.add(tab); activeId = tab.id; message = null
            besideAfterOpen?.let { main -> besideAfterOpen = null; if (tabs.any { it.id == main }) { activeId = main; sideId = tab.id; return@background } }
            organiseOpen = organiseAfterOpen; organiseAfterOpen = false // a newly opened file is read first unless Organise was what was asked for
            if (formAfterOpen) { tab.formOpen = true; formAfterOpen = false }
            if (signAfterOpen) { tab.signOpen = true; signAfterOpen = false }
            if (pictureAfterOpen) { tab.addPictureOpen = true; pictureAfterOpen = false }
            if (redactAfterOpen) { tab.redactOpen = true; redactAfterOpen = false }
            if (detailsAfterOpen) { tab.detailsOpen = true; detailsAfterOpen = false }
            if (sanitiseAfterOpen) { tab.sanitiseOpen = true; sanitiseAfterOpen = false }
            if (flattenAfterOpen) { tab.flattenOpen = true; flattenAfterOpen = false }
            if (marksAfterOpen) { tab.marksOpen = true; marksAfterOpen = false }
            if (sizeAfterOpen) { tab.sizeOpen = true; sizeAfterOpen = false }
            if (stampsAfterOpen) { tab.stampsOpen = true; stampsAfterOpen = false }
            if (linksAfterOpen) { tab.linksOpen = true; linksAfterOpen = false }
            if (eraseAfterOpen) { tab.eraseOpen = true; eraseAfterOpen = false }
            if (imagesAfterOpen) { tab.imagesOpen = true; imagesAfterOpen = false }
            if (readBoxAfterOpen) { tab.readBoxOpen = true; readBoxAfterOpen = false; checkBoxLimit(tab) }
            if (speechAfterOpen) { tab.speechOpen = true; speechAfterOpen = false; loadVoices(tab) }
            if (accessAfterOpen) { tab.accessOpen = true; accessAfterOpen = false; loadAccess(tab) }
            if (measureAfterOpen) { tab.measureOpen = true; measureAfterOpen = false; checkMeasureLimit(tab) }
            if (summaryAfterOpen) { tab.summaryOpen = true; summaryAfterOpen = false; loadSummary(tab) }
            if (attachAfterOpen) { tab.attachOpen = true; attachAfterOpen = false; loadAttach(tab) }
            if (compareAfterOpen) { tab.compareOpen = true; compareAfterOpen = false }
            if (combineAfterOpen) { tab.combineOpen = true; combineAfterOpen = false }
            if (certAfterOpen) { tab.certOpen = true; certAfterOpen = false; checkCert(tab) }
            if (formBuildAfterOpen) { tab.formBuildOpen = true; formBuildAfterOpen = false }
            if (editAfterOpen) { tab.editTextOpen = true; tab.panelHidden = true; editAfterOpen = false }
            if (notesAfterOpen) { tab.notesOpen = true; notesAfterOpen = false } // the Add notes card on Home asked for a file first
            recent?.let { r -> r.record(file, d.view.pageCount); recentList = r.list() }
            Thread { val signed = runCatching { tools.checkSignatures(file).isNotEmpty() }.getOrDefault(false); if (signed) javax.swing.SwingUtilities.invokeLater { tab.signedFile = true } }.apply { isDaemon = true; name = "leaf-signed-check" }.start()
            saveThumbnailLater(file, d)
        }
    }

    /** Shows [tab]; the tab it replaces on screen lets go of its page pictures (they are drawn again when you come back). */
    fun show(tab: DocTab) {
        if (activeId == tab.id) return
        if (sideId == tab.id) sideId = activeId // the side file comes to the front: the main one takes its place beside it
        flushInk()
        active?.let { keepLiveText(it) }
        organiseOpen = false
        active?.releaseMemory()
        activeId = tab.id
    }

    /** Shows the Home screen. Every tab stays open. */
    fun showHome() { flushInk(); active?.let { keepLiveText(it) }; organiseOpen = false; active?.releaseMemory(); activeId = null }

    /** Next or previous tab, wrapping around; with the Home screen showing, the first or last tab. */
    fun cycleTab(step: Int) {
        if (tabs.isEmpty()) return
        val i = tabs.indexOfFirst { it.id == activeId }
        show(tabs[if (i < 0) (if (step > 0) 0 else tabs.size - 1) else ((i + step) % tabs.size + tabs.size) % tabs.size])
    }

    /** Closes a tab. Unsaved changes in it ask first. Refused while Leaf is busy (the background work may be using that file). */
    fun closeTab(tab: DocTab, settled: Boolean = false) {
        if (tab.inkBuffer.isNotEmpty()) { flushInk(tab) { closeTab(tab, settled) }; return } // unwritten pen strokes are written first
        if (!settled && hasLiveText(tab)) { settleDraft(tab, keep = true) { javax.swing.SwingUtilities.invokeLater { closeTab(tab, settled = true) } }; return } // a live text preview ends before the file closes
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Close the tab in a moment.", false); return }
        stopSpeakingOf(tab)
        val go = {
            val i = tabs.indexOf(tab)
            if (i >= 0) {
                val wasActive = activeId == tab.id
                if (wasActive) organiseOpen = false
                tabs.removeAt(i)
                if (wasActive) activeId = tabs.getOrNull(minOf(i, tabs.size - 1))?.id
                if (sideId == tab.id || sideId == activeId) sideId = null
                recoveryStore?.drop(tab.id)
                tab.close()
            }
        }
        if (tab.doc.dirty) askDiscard = go else go()
    }

    fun closeActiveTab() { active?.let { closeTab(it) } }

    // ---- Merge (F044, F045) ----
    /** The Merge screen covers the window while true; the file list is kept when you leave it and cleared after a merge. */
    var mergeOpen by mutableStateOf(false)
    val mergeItems = androidx.compose.runtime.mutableStateListOf<MergeItem>()
    var mergeBookmarks by mutableStateOf(true)
    /** Mix instead of join (only with exactly two files): fronts in the first file, backs in the second. */
    var mergeMix by mutableStateOf(false)
    var mergeMixReverse by mutableStateOf(true)
    var mergeMixEach by mutableStateOf("1")
    private var nextMergeId = 1

    fun openMerge() { mergeOpen = true; settingsOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false }
    fun closeMerge() { mergeOpen = false }

    /** Adds PDFs to the end of the list. Their page counts are read in the background; files that cannot be read are skipped with a plain message. */
    fun addMergeFiles(files: List<File>, wait: Boolean = false) {
        val pdfs = files.filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
        val skipped = files.size - pdfs.size
        if (pdfs.isEmpty()) {
            if (files.isNotEmpty()) message = Message("That is not a PDF", "${files[0].name} is not a PDF file, so it was not added.", false)
            return
        }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val bad = ArrayList<String>()
        background("Reading the files", wait, onError = { message = Message("Could not add the files", it.message ?: "Unknown problem", true) }) {
            val found = ArrayList<MergeItem>()
            for (f in pdfs) {
                try { found += MergeItem(nextMergeId++, f, tools.pageCount(f)) } catch (e: Exception) { bad += f.name }
            }
            mergeItems.addAll(found)
            val problems = ArrayList<String>()
            if (bad.isNotEmpty()) problems += "Could not read ${bad.joinToString(", ")}. ${if (bad.size == 1) "It is" else "They are"} damaged or protected by a password, so ${if (bad.size == 1) "it was" else "they were"} not added."
            if (skipped > 0) problems += "$skipped file${if (skipped == 1) " was" else "s were"} not PDFs and ${if (skipped == 1) "was" else "were"} left out."
            message = if (problems.isEmpty()) null else Message("Some files were not added", problems.joinToString(" "), bad.isNotEmpty())
        }
    }

    fun moveMergeItem(from: Int, to: Int) {
        if (from !in mergeItems.indices) return
        val t = to.coerceIn(0, mergeItems.size - 1)
        if (t == from) return
        mergeItems.add(t, mergeItems.removeAt(from))
    }
    fun removeMergeItem(item: MergeItem) { mergeItems.remove(item) }

    /** Pages that will be in the result, or null while any file's page range is not valid. */
    val mergePageTotal: Int? get() {
        var n = 0
        for (i in mergeItems) { val r = i.result; if (r is leaf.pdf.RangeResult.Pages) n += r.pages.size else return null }
        return n
    }

    /** Open tabs whose unsaved changes the merge will not see (it reads the saved files). */
    val mergeUnsavedNames: List<String> get() = mergeItems.filter { item -> tabs.any { it.doc.dirty && sameFile(it.file, item.file) } }.map { it.file.name }.distinct()

    /** Writes the merged file to [target] in the background, then opens it in a tab. The files being merged are never changed. */
    fun merge(target: File, wait: Boolean = false) {
        if (mergeItems.isEmpty() || mergePageTotal == null) return
        val inputs = mergeItems.map { MergeInput(it.file, (it.result as leaf.pdf.RangeResult.Pages).pages, copyLimits.passwordFor(it.file)) }
        val mix = if (mergeMix && inputs.size == 2) leaf.pdf.MixOptions(mergeMixEach.trim().toIntOrNull()?.coerceIn(1, 100) ?: 1, mergeMixReverse) else null
        val options = MergeOptions(bookmarkPerFile = mergeBookmarks, mix = mix)
        background("Merging ${inputs.size} files", wait, onError = { message = Message("Could not merge", it.message ?: "Unknown problem", true) }) {
            tools.merge(inputs, options, target)
            mergeItems.clear(); mergeOpen = false; message = null
            runWhenIdle { open(target) }
        }
    }

    // ---- Split (F049, F052) ----
    class SplitSource(val file: File, val pageCount: Int)
    /** What a finished split made: where, and how many files. */
    class SplitDone(val folder: File, val count: Int, val largestBytes: Long = 0L)
    /** The files a size limit would make, worked out for [file] and [maxBytes]. */
    class SizePlanResult(val file: File, val maxBytes: Long, val plan: leaf.pdf.SizeSplitPlan)
    var splitOpen by mutableStateOf(false)
    var splitSource by mutableStateOf<SplitSource?>(null)
        private set
    var splitMode by mutableStateOf(leaf.pdf.SplitMode.EveryFewPages)
    var splitFew by mutableStateOf("5")
    var splitRanges by mutableStateOf("")
    var splitAfter by mutableStateOf("")
    var nameUseName by mutableStateOf(true)
    var nameUseNumber by mutableStateOf(true)
    var nameUsePages by mutableStateOf(false)
    var nameUseTitle by mutableStateOf(true)
    /** By bookmarks: 1 is the top of the bookmark list, 0 means every depth. */
    var splitLevel by mutableStateOf(1)
    var splitPattern by mutableStateOf("")
    /** The bookmarks of the chosen file, read with it; null until then. */
    var splitBookmarks by mutableStateOf<List<leaf.pdf.BookmarkEntry>?>(null)
        private set
    /** The words of each page of the chosen file, read when Split by words is chosen; null until then. */
    var splitTexts by mutableStateOf<List<String>?>(null)
    var splitText by mutableStateOf("")
    /** By size: the most one new file may be, in megabytes as typed. */
    var splitMegabytes by mutableStateOf("10")
    var splitSizeResult by mutableStateOf<SizePlanResult?>(null)
        private set
    var splitSizeWorking by mutableStateOf(false)
        private set
    var splitDone by mutableStateOf<SplitDone?>(null)
        private set

    /** Opens the Split page, starting with the file in the tab being shown (if any). */
    fun openSplit() {
        settingsOpen = false; mergeOpen = false; organiseOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; splitOpen = true; splitDone = null
        val f = active?.file
        if (f != null && splitSource?.file != f) setSplitSource(f)
    }
    fun closeSplit() { splitOpen = false }

    /** Chooses the PDF to split; its page count is read in the background. */
    fun setSplitSource(file: File, wait: Boolean = false) {
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so it cannot be split.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Reading ${file.name}", wait, onError = {
            message = Message("Could not read this file", "${file.name} is damaged or protected by a password, so Leaf cannot split it.", true)
        }) {
            splitSource = SplitSource(file, tools.pageCount(file)); splitDone = null; message = null; splitSizeResult = null
            splitBookmarks = try { tools.bookmarks(file) } catch (_: Exception) { emptyList() }
            splitLevel = 1; splitTexts = null
        }
    }

    /** Reads the words of every page of the chosen file (once) so the pages that have the typed words can be found. */
    fun loadSplitTexts(wait: Boolean = false) {
        val s = splitSource ?: return
        if (splitTexts != null || busy != null) return
        background("Reading the words of ${s.file.name}", wait, onError = { splitTexts = emptyList(); message = Message("Could not read the words", it.message ?: "Unknown problem", true) }) { splitTexts = tools.pageTexts(s.file) }
    }

    private val splitInput: String get() = when (splitMode) {
        leaf.pdf.SplitMode.EveryFewPages -> splitFew
        leaf.pdf.SplitMode.PageRanges -> splitRanges
        leaf.pdf.SplitMode.AfterPages -> splitAfter
        else -> ""
    }
    /** The files the current choices would make, or the reason they cannot. Null until a file is chosen. */
    val splitPlan: leaf.pdf.SplitPlan? get() {
        val s = splitSource ?: return null
        return when (splitMode) {
            leaf.pdf.SplitMode.ByBookmark -> splitBookmarks?.let { leaf.pdf.planSplitByBookmarks(it, splitLevel, splitPattern, s.pageCount) } ?: leaf.pdf.SplitPlan(emptyList(), "Leaf is reading the bookmarks...", pending = true)
            leaf.pdf.SplitMode.BySize -> {
                val bytes = splitLimitBytes() ?: return leaf.pdf.SplitPlan(emptyList(), "Type a size in megabytes, for example 10.")
                val r = splitSizeResult?.takeIf { it.file == s.file && it.maxBytes == bytes }
                    ?: return leaf.pdf.SplitPlan(emptyList(), "Leaf is working out where to cut...", pending = true)
                val p = r.plan
                if (p.pieces.size < 2) leaf.pdf.SplitPlan(emptyList(), "The whole file is already ${leaf.pdf.sizeLabel(p.sizes.firstOrNull() ?: 0L)}, which fits in ${splitMegabytes.trim()} MB, so there is nothing to split. Type a smaller size.")
                else if (p.pieces.size > leaf.pdf.MAX_SPLIT_FILES) leaf.pdf.SplitPlan(emptyList(), "That would make ${p.pieces.size} files. Leaf makes up to ${leaf.pdf.MAX_SPLIT_FILES} at once; type a bigger size.")
                else leaf.pdf.SplitPlan(p.pieces, null, notes = p.sizes.mapIndexed { i, b -> (if (i in p.tooBig) "over the limit, " else "") + leaf.pdf.sizeLabel(b) })
            }
            leaf.pdf.SplitMode.ByText -> splitTexts?.let { leaf.pdf.planSplitByText(it, splitText) } ?: leaf.pdf.SplitPlan(emptyList(), "Leaf is reading the words...", pending = true)
            else -> leaf.pdf.planSplit(splitMode, splitInput, s.pageCount)
        }
    }
    val splitNameList: List<String> get() {
        val s = splitSource ?: return emptyList(); val p = splitPlan ?: return emptyList()
        return leaf.pdf.splitNames(s.file.name.removeSuffix(".pdf").removeSuffix(".PDF"), p.pieces, nameUseName, nameUseNumber, nameUsePages, p.titles, nameUseTitle && splitMode == leaf.pdf.SplitMode.ByBookmark)
    }

    /** The size limit typed, in bytes; null when it is not a sensible number (between 0.05 and 100000 MB). */
    fun splitLimitBytes(): Long? = splitMegabytes.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.05..100000.0 }?.let { (it * 1024 * 1024).toLong() }

    /** Works out the files for the size typed, after a short pause so typing does not start a run per keystroke. Cancelling the caller stops the run. */
    suspend fun refreshSizePlan(debounceMs: Long = 500L) {
        val s = splitSource ?: return
        val bytes = splitLimitBytes() ?: return
        if (splitSizeResult?.let { it.file == s.file && it.maxBytes == bytes } == true) return
        if (debounceMs > 0) kotlinx.coroutines.delay(debounceMs)
        splitSizeWorking = true
        try {
            val job = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
            val plan = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tools.planSplitBySize(s.file, bytes, cancelled = { job?.isActive == false }) }
            splitSizeResult = SizePlanResult(s.file, bytes, plan)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { message = Message("Could not work out the files", e.message ?: "Unknown problem", true)
        } finally { splitSizeWorking = false }
    }
    internal suspend fun previewSizePlan() = refreshSizePlan(0L)
    /** The new folder: next to the original, named after it, and never one that already exists. */
    fun splitFolder(): File? {
        val s = splitSource ?: return null
        val base = s.file.name.removeSuffix(".pdf").removeSuffix(".PDF") + " (split)"
        var f = File(s.file.parentFile, base); var n = 2
        while (f.exists()) f = File(s.file.parentFile, "$base $n").also { n++ }
        return f
    }
    /** Open tabs whose unsaved changes the split will not see (it reads the saved file). */
    val splitUnsaved: Boolean get() = splitSource?.let { s -> tabs.any { it.doc.dirty && sameFile(it.file, s.file) } } == true

    /** Makes the files in the background. The original is never changed. */
    fun split(wait: Boolean = false, folder: File? = splitFolder()) {
        val s = splitSource ?: return
        val plan = splitPlan ?: return
        if (plan.problem != null || folder == null) return
        val names = splitNameList
        background("Splitting ${s.file.name} into ${plan.pieces.size} files", wait, onError = { message = Message("Could not split", it.message ?: "Unknown problem", true) }) {
            val made = tools.split(s.file, plan.pieces, names, folder, ownerPassword = copyLimits.passwordFor(s.file))
            splitDone = SplitDone(folder, made.size, made.maxOfOrNull { it.length() } ?: 0L); message = null
        }
    }

    // ---- Compress (F059) ----
    class CompressSource(val file: File, val survey: leaf.pdf.CompressSurvey)
    /** What a compression did: the [result], the [preset] used, and the new [file] (when one was written). */
    class CompressDone(val result: leaf.pdf.CompressResult, val preset: leaf.pdf.CompressPreset, val file: File)
    var compressOpen by mutableStateOf(false)
    var compressSource by mutableStateOf<CompressSource?>(null)
        private set
    var compressPreset by mutableStateOf(leaf.pdf.CompressPreset.Balanced)
    var compressDone by mutableStateOf<CompressDone?>(null)
        private set

    /** Opens the Compress page, starting with the file in the tab being shown (if any). */
    fun openCompress() {
        settingsOpen = false; mergeOpen = false; organiseOpen = false; splitOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; compressOpen = true; compressDone = null
        val f = active?.file
        if (f != null && compressSource?.file != f) setCompressSource(f)
    }
    fun closeCompress() { compressOpen = false }

    // ---- Fast web copy (F060) and PDF/A archive copy (F058), parts of the Compress page; they use the file chosen at the top ----
    var finishDone by mutableStateOf<Triple<File, String, String>?>(null)   // file, headline, details
    var finishError by mutableStateOf<String?>(null)
    var finishPart by mutableStateOf(2)
    fun makeFastWebCopy(wait: Boolean = false) {
        val src = compressSource?.file ?: return
        val target = BatchRunner.freeName(src.parentFile, src.nameWithoutExtension + " (fast web)", ".pdf")
        finishDone = null; finishError = null
        background("Making a fast web copy", wait, onError = { finishError = it.message ?: "Leaf could not make a fast web copy." }) {
            tools.makeFastWebCopy(src, target)
            finishDone = Triple(target, "Fast web copy made", "Saved as \"${target.name}\" next to the original. The first page can now show before the rest of the file has arrived. The original is not changed.")
        }
    }
    fun makePdfACopy(wait: Boolean = false) {
        val src = compressSource?.file ?: return; val part = finishPart
        val target = BatchRunner.freeName(src.parentFile, src.nameWithoutExtension + " (PDF-A)", ".pdf")
        finishDone = null; finishError = null
        background("Making an archive copy", wait, onError = { finishError = it.message ?: "Leaf could not make an archive copy." }) {
            val r = tools.makePdfA(src, target, part)
            val dropped = if (r.droppedAnnotations > 0) " ${r.droppedAnnotations} note${if (r.droppedAnnotations == 1) "" else "s"} that PDF/A does not allow ${if (r.droppedAnnotations == 1) "was" else "were"} left out." else ""
            finishDone = Triple(target, "Archive copy made (PDF/A-${r.part}b)", "Saved as \"${target.name}\" next to the original. Fonts are inside the file and colours are RGB.$dropped Copies made this way pass the veraPDF checker in Leaf's own tests, but Leaf does not check each copy, so use a PDF/A checker if a rule asks for proof. The original is not changed.")
        }
    }

    // ---- Repair a damaged PDF (F060), a part of the Compress page ----
    var repairFile by mutableStateOf<File?>(null)
    /** The repaired copy and what was found, after a repair. */
    var repairDone by mutableStateOf<Pair<File, leaf.pdf.RepairResult>?>(null)
    var repairError by mutableStateOf<String?>(null)
    fun chooseRepairFile(f: File) {
        repairDone = null; repairError = null
        if (!f.isFile || !f.name.endsWith(".pdf", ignoreCase = true)) { repairFile = null; repairError = "${f.name} is not a PDF file."; return }
        repairFile = f
    }
    /** The name the repaired copy will get, next to the original. */
    fun repairTarget(): File? = repairFile?.let { BatchRunner.freeName(it.parentFile, it.name.removeSuffix(".pdf").removeSuffix(".PDF") + " (repaired)", ".pdf") }
    fun repair(wait: Boolean = false) {
        val src = repairFile ?: return; val target = repairTarget() ?: return
        repairDone = null; repairError = null
        background("Rebuilding the damaged file", wait, onError = { repairError = it.message ?: "Leaf could not rebuild this file." }) {
            repairDone = target to tools.repair(src, target)
        }
    }

    /** Chooses the PDF to compress; the pictures in it are counted in the background. */
    fun setCompressSource(file: File, wait: Boolean = false) {
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so it cannot be compressed.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Reading ${file.name}", wait, onError = {
            message = Message("Could not read this file", "${file.name} is damaged or protected by a password, so Leaf cannot compress it.", true)
        }) { compressSource = CompressSource(file, tools.survey(file)); compressDone = null; message = null }
    }

    /** The smaller copy: next to the original, named after it, and never a file that already exists. */
    fun compressTarget(): File? {
        val s = compressSource ?: return null
        val base = s.file.name.removeSuffix(".pdf").removeSuffix(".PDF") + " (compressed)"
        var f = File(s.file.parentFile, "$base.pdf"); var n = 2
        while (f.exists()) f = File(s.file.parentFile, "$base $n.pdf").also { n++ }
        return f
    }
    /** Open tabs whose unsaved changes the compression will not see (it reads the saved file). */
    val compressUnsaved: Boolean get() = compressSource?.let { s -> tabs.any { it.doc.dirty && sameFile(it.file, s.file) } } == true

    /** Makes the smaller copy in the background. The original is never changed. */
    fun compress(wait: Boolean = false, target: File? = compressTarget()) {
        val s = compressSource ?: return
        val to = target ?: return
        val preset = compressPreset
        background("Making ${s.file.name} smaller", wait, onError = { message = Message("Could not compress", it.message ?: "Unknown problem", true) }) {
            val r = tools.compress(s.file, preset, to, ownerPassword = copyLimits.passwordFor(s.file))
            compressDone = CompressDone(r, preset, to); message = null
        }
    }

    private val ARROW_SCROLL_PX = 90f

    // ---- Keyboard everywhere (F071) ----
    /** Set by the Menu key or Shift+F10: the page whose right-click menu should open (the page itself consumes it). */
    var menuRequest by mutableStateOf<Int?>(null)
    /** Set by the arrow keys: how far to scroll the reader, in pixels (the page view consumes it). */
    var scrollNudge by mutableStateOf<Float?>(null)
    /** How many page pictures sit in one row of Organise now, set by the screen so Up and Down move by a row. */
    var organiseColumns = 1

    /** True when plain keys (Space, Home, End, arrows) belong to the reader: it is showing and no text box could be using them. */
    val readingKeysFree: Boolean get() = readerVisible && !pageBoxFocused && !searchOpen && !signOpen && !addPictureOpen && !redactOpen && !detailsOpen && !marksOpen && !sizeOpen && !linksOpen && !eraseOpen && !imagesOpen && !formBuildOpen && !certOpen && !combineEditing && !speechOpen && !accessOpen && !measureEditing && !summaryOpen && !attachOpen && !compareOpen && !readBoxEditing && !stampsOpen && !editTextOpen && !noteEditing && !formEditing && !paletteOpen && passwordPrompt == null

    /** The Menu key or Shift+F10: opens the right-click menu for the page you are on (the first chosen page in Organise). */
    fun openPageMenuFromKeyboard() {
        val t = active ?: return
        menuRequest = if (organiseOpen) (selection.minOrNull() ?: 0).also { if (selection.isEmpty()) selectPage(0) } else t.currentPage
    }

    /** Arrow keys, Home and End in Organise: moves the chosen page (Shift extends the choice). [dx] and [dy] are steps across and down; [to] jumps to the first or last page. */
    fun moveChosenPage(dx: Int, dy: Int, extend: Boolean, to: Int? = null) {
        val t = active ?: return
        val n = t.doc.view.pageCount
        if (n == 0) return
        val from = if (extend) t.cursor else (selection.lastOrNull() ?: t.cursor)
        val target = (to ?: (from + dx + dy * organiseColumns)).coerceIn(0, n - 1)
        t.cursor = target
        selectPage(target, shift = extend)
    }

    /** Keys that read the document: Home, End, Space, Shift+Space and the arrows. Returns true when the key was used. */
    fun readingKey(key: androidx.compose.ui.input.key.Key, shift: Boolean): Boolean {
        if (!readingKeysFree) return false
        // F020: with a picture or text box picked, the arrows move it (1 point, or 10 with Shift) instead of scrolling
        val step = if (shift) 10f else 1f
        when (key) {
            androidx.compose.ui.input.key.Key.DirectionLeft -> if (nudgePicked(-step, 0f)) return true
            androidx.compose.ui.input.key.Key.DirectionRight -> if (nudgePicked(step, 0f)) return true
            androidx.compose.ui.input.key.Key.DirectionUp -> if (nudgePicked(0f, -step)) return true
            androidx.compose.ui.input.key.Key.DirectionDown -> if (nudgePicked(0f, step)) return true
            else -> {}
        }
        val n = doc?.view?.pageCount ?: return false
        return when (key) {
            androidx.compose.ui.input.key.Key.MoveHome -> { goToPage(0); true }
            androidx.compose.ui.input.key.Key.MoveEnd -> { goToPage(n - 1); true }
            androidx.compose.ui.input.key.Key.Spacebar -> { pageStep(if (shift) -1 else 1); true }
            androidx.compose.ui.input.key.Key.DirectionDown -> { scrollNudge = ARROW_SCROLL_PX; true }
            androidx.compose.ui.input.key.Key.DirectionUp -> { scrollNudge = -ARROW_SCROLL_PX; true }
            androidx.compose.ui.input.key.Key.DirectionRight -> if (pageLayout.paged) { pageStep(1); true } else false
            androidx.compose.ui.input.key.Key.DirectionLeft -> if (pageLayout.paged) { pageStep(-1); true } else false
            else -> false
        }
    }

    // ---- Page layout and full screen (F002) ----
    var pageLayout by mutableStateOf(saved.pageLayout)
        private set
    /** In the two-page layouts the first page is shown by itself, so pairs fall as in a printed book. */
    var coverAlone by mutableStateOf(saved.coverAlone)
        private set
    var fullscreen by mutableStateOf(false)
        private set
    /** The rows of pages the reader shows now: each row is the pages side by side. */
    val layoutRows: List<List<Int>> get() = pageRows(pageLayout, doc?.view?.pageCount ?: 0, coverAlone)
    /** True while the reader itself is what the window shows (no tool page is covering it). */
    val readerVisible: Boolean get() = doc != null && !(settingsOpen || mergeOpen || splitOpen || compressOpen || ocrOpen || convertOpen || printOpen || batchOpen || protectOpen || organiseOpen)

    fun chooseLayout(l: PageLayout) { pageLayout = l; layoutChanged() }
    fun chooseCoverAlone(on: Boolean) { coverAlone = on; layoutChanged() }
    /** Every open file keeps its place: the page it was on is brought back into view in the new arrangement. */
    private fun layoutChanged() {
        persistSettings()
        for (t in tabs) {
            val rows = pageRows(pageLayout, t.doc.view.pageCount, coverAlone)
            t.scrollIndex = rowOfPage(rows, t.currentPage); t.scrollOffset = 0
        }
        active?.let { goToPage(it.currentPage) }
    }
    fun toggleFullscreen() { if (doc != null || fullscreen) fullscreen = !fullscreen }
    fun exitFullscreen() { fullscreen = false }
    /** Previous or next row of pages (a page, or a pair in the two-page layouts). */
    fun pageStep(direction: Int) {
        val t = active ?: return
        val rows = layoutRows
        val r = rowOfPage(rows, t.currentPage) + direction
        if (r in rows.indices) goToPage(rows[r].first())
    }

    // ---- Recovery: safety copies of unsaved work (F078) ----
    /** Unsaved work found from a Leaf that did not end normally, offered on Home. */
    var recoverables by mutableStateOf<List<Recoverable>>(emptyList())
        private set

    /**
     * Looks for safety copies left by a Leaf that did not end normally, then keeps new ones: every [everyMillis] milliseconds each open
     * file with unsaved changes gets a fresh safety copy (a hard link, so it costs nothing), and a file that is saved or closed loses it.
     * Files with no file of their own (a protected file opened with its password) get none, so their password-free content is never left on disk.
     */
    fun startRecovery(wait: Boolean = false, everyMillis: Long = 3000) {
        val store = recoveryStore ?: return
        val scan = { recoverables = try { store.orphans() } catch (_: Exception) { emptyList() } }
        if (wait) scan() else Thread(scan, "leaf-recovery-scan").apply { isDaemon = true }.start()
        if (everyMillis > 0) Thread {
            while (true) { try { Thread.sleep(everyMillis) } catch (_: InterruptedException) { return@Thread }; keepSafetyCopies() }
        }.apply { isDaemon = true; name = "leaf-recovery" }.start()
    }

    /** One round of the safety copies (the timer calls this; tests call it directly). */
    fun keepSafetyCopies() {
        val store = recoveryStore ?: return
        for (t in tabs.toList()) {
            val original = t.file ?: continue
            try {
                val d = t.doc
                if (d.dirty) { val rev = d.revision; if (t.keptRevision != rev) { store.keep(t.id, d.sourceName, original, d); t.keptRevision = rev } }
                else if (t.keptRevision != -1) { store.drop(t.id); t.keptRevision = -1 }
            } catch (_: Exception) { /* the file was closed meanwhile, or the disk is full: the next round tries again */ }
        }
    }

    /** Leaf is ending on purpose: the safety copies of this run are no longer needed. */
    fun endRecoverySession() { recoveryStore?.endSession() }

    /** Opens the safety copy with its unsaved changes back. When the original has changed or moved since, or is already open, it opens as a separate copy so nothing is overwritten. */
    fun restoreRecoverable(r: Recoverable, wait: Boolean = false) {
        val store = recoveryStore ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Getting ${r.name} back", wait, onError = {
            message = Message("Could not get ${r.name} back", "The safety copy could not be opened. (${it.message ?: "no detail"})", true)
        }) {
            val unchanged = r.original?.takeIf { it.isFile && it.lastModified() == r.originalModified }
            val original = unchanged?.takeIf { f -> tabs.none { sameFile(it.file, f) } }
            val d = leaf.pdf.jvm.Pdf.openRecovered(original, r.copy, r.name)
            val tab = DocTab(nextTabId++, original, d, defaultZoomState).also { it.refresh() }
            active?.releaseMemory()
            tabs.add(tab); activeId = tab.id
            if (original != null) { store.keep(tab.id, r.name, original, d); tab.keptRevision = d.revision }
            store.discard(r); recoverables = recoverables - r
            message = if (original != null) Message("Your changes are back", "${r.name} is open with the changes Leaf kept. They are not saved yet: press Save to keep them, or Undo to go back to the file as it was.", false)
                      else Message("Opened as a separate copy", "The original ${r.name} was changed, moved or is already open, so Leaf did not write over it. Your changes are in this copy: use Save a copy to keep it.", false)
        }
    }

    fun discardRecoverable(r: Recoverable) { recoveryStore?.discard(r); recoverables = recoverables - r }
    fun discardAllRecoverables() { recoverables.forEach { recoveryStore?.discard(it) }; recoverables = emptyList() }
    internal fun previewRecoverables(list: List<Recoverable>) { recoverables = list }

    // ---- Print (F010) ----
    class PrintDone(val printer: String, val pages: Int, val copies: Int)
    var printOpen by mutableStateOf(false)
    var printers by mutableStateOf<List<leaf.pdf.PrinterInfo>?>(null)
        private set
    var printerChosen by mutableStateOf<String?>(null)
    /** 0 = all pages, 1 = this page, 2 = odd pages, 3 = even pages, 4 = pages typed in [printRange]. */
    var printPagesMode by mutableStateOf(0)
    var printRange by mutableStateOf("")
    var printCopies by mutableStateOf("1")
    var printFit by mutableStateOf(leaf.pdf.PrintFit.Shrink)
    var printSides by mutableStateOf(leaf.pdf.PrintSides.One)
    var printBlackAndWhite by mutableStateOf(false)
    var printPresetName by mutableStateOf("")
    val printPresets = androidx.compose.runtime.mutableStateListOf<PrintPreset>().also { l -> printStore?.list()?.let { l.addAll(it) } }
    /** (pages sent, pages in the job) while printing, else null. */
    var printProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var printDone by mutableStateOf<PrintDone?>(null)
        private set
    private val printStop = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Opens the Print page for the shown file. Returns false when there is no file to print. The list of printers is read in the background. */
    fun openPrint(): Boolean {
        val t = active ?: return false
        flushInk(t)
        settingsOpen = false; mergeOpen = false; organiseOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false
        printOpen = true; printDone = null; message = null
        if (printers == null) loadPrinters()
        return true
    }
    fun closePrint() { if (printProgress == null) printOpen = false }

    /** Reads the printers Windows knows (this can take a second or two) and chooses the default one, or the last one used when it is still there. */
    fun loadPrinters(wait: Boolean = false) {
        val work = {
            val list = try { tools.printers() } catch (_: Throwable) { emptyList() }
            printers = list
            if (printerChosen == null || list.none { it.name == printerChosen }) printerChosen = list.firstOrNull { it.isDefault }?.name ?: list.firstOrNull()?.name
        }
        if (wait) work() else Thread(work, "leaf-printers").apply { isDaemon = true }.start()
    }

    val printerInfo: leaf.pdf.PrinterInfo? get() = printers?.firstOrNull { it.name == printerChosen }

    /** The pages the choices describe (zero-based), or a plain problem when the typed pages are wrong. */
    fun printPages(): leaf.pdf.RangeResult {
        val d = doc ?: return leaf.pdf.RangeResult.Problem("There is no file to print.")
        val n = d.view.pageCount
        return when (printPagesMode) {
            1 -> leaf.pdf.RangeResult.Pages(listOf((active?.currentPage ?: 0).coerceIn(0, n - 1)))
            2 -> leaf.pdf.RangeResult.Pages((0 until n step 2).toList())
            3 -> leaf.pdf.RangeResult.Pages((1 until n step 2).toList())
            4 -> if (printRange.isBlank()) leaf.pdf.RangeResult.Problem("Write the pages to print, like 1-3, 5.") else leaf.pdf.parsePageRange(printRange, n)
            else -> leaf.pdf.RangeResult.Pages((0 until n).toList())
        }
    }

    fun printCopiesValue(): Int? = printCopies.trim().toIntOrNull()?.takeIf { it in 1..99 }

    /** Why printing cannot start yet, in plain words, or null. */
    fun printProblem(): String? {
        if (doc == null) return "There is no file to print."
        val list = printers ?: return "Looking for printers..."
        if (list.isEmpty()) return "Leaf found no printers, so there is nothing to print on yet. See the note above."
        if (printerChosen == null) return "Choose a printer."
        if (printCopiesValue() == null) return "Choose between 1 and 99 copies."
        when (val p = printPages()) { is leaf.pdf.RangeResult.Problem -> return p.message; is leaf.pdf.RangeResult.Pages -> if (p.pages.isEmpty()) return "There are no pages to print." }
        if (busy != null) return "Leaf is ${(busy ?: "working").replaceFirstChar { it.lowercase() }}."
        return null
    }

    fun stopPrint() { printStop.set(true) }

    /** Prints what is on screen, including unsaved changes, in the background. The file is never changed. */
    fun printNow(wait: Boolean = false) {
        val t = active ?: return
        if (printProblem() != null || printProgress != null) return
        val pages = (printPages() as leaf.pdf.RangeResult.Pages).pages
        val options = leaf.pdf.PrintOptions(printerChosen!!, pages, printCopiesValue()!!, printFit, if (printerInfo?.canTwoSided == true) printSides else leaf.pdf.PrintSides.One,
            printBlackAndWhite && printerInfo?.canBlackAndWhite == true, "Leaf: ${t.doc.sourceName}")
        printStop.set(false); printProgress = 0 to pages.size; printDone = null
        background("Sending ${t.doc.sourceName} to the printer", wait, onError = {
            printProgress = null
            message = if (it is java.util.concurrent.CancellationException) Message("Printing stopped", "The job was cancelled. Pages already sent may still come out of the printer.", false)
                      else Message("Could not print", it.message ?: "Unknown problem", true)
        }) {
            val dir = java.nio.file.Files.createTempDirectory("leaf-print").toFile()
            try {
                val snapshot = File(dir, "print.pdf")
                t.doc.saveCopy(snapshot)
                tools.print(snapshot, options, onProgress = { d, n -> printProgress = d to n }, cancelled = { printStop.get() })
                printDone = PrintDone(options.printer, pages.size, options.copies); message = null
            } finally { printProgress = null; dir.deleteRecursively() }
        }
    }

    fun applyPrintPreset(p: PrintPreset) {
        if (printers?.any { it.name == p.printer } == true) printerChosen = p.printer
        printCopies = p.copies.toString(); printFit = p.fit; printSides = p.sides; printBlackAndWhite = p.blackAndWhite
    }
    /** Saves the current choices (not the pages) under [printPresetName]. */
    fun savePrintPreset() {
        val name = printPresetName.trim().ifEmpty { return }
        val printer = printerChosen ?: return
        val updated = printStore?.save(PrintPreset(name, printer, printCopiesValue() ?: 1, printFit, printSides, printBlackAndWhite))
            ?: (printPresets.filter { !it.name.equals(name, ignoreCase = true) } + PrintPreset(name, printer, printCopiesValue() ?: 1, printFit, printSides, printBlackAndWhite)).takeLast(PrintPresetStore.MAX)
        printPresets.clear(); printPresets.addAll(updated); printPresetName = ""
    }
    fun deletePrintPreset(name: String) {
        val updated = printStore?.delete(name) ?: printPresets.filter { !it.name.equals(name, ignoreCase = true) }
        printPresets.clear(); printPresets.addAll(updated)
    }
    internal fun previewPrinters(list: List<leaf.pdf.PrinterInfo>) { printers = list; printerChosen = list.firstOrNull { it.isDefault }?.name ?: list.firstOrNull()?.name }
    internal fun previewPrintProgress(done: Int, total: Int) { printProgress = done to total }
    internal fun previewPrintDone(printer: String, pages: Int, copies: Int) { printDone = PrintDone(printer, pages, copies) }

    // ---- Batch: one action on many PDFs (F068) ----
    var batchOpen by mutableStateOf(false)
    val batchItems = androidx.compose.runtime.mutableStateListOf<BatchItem>()
    var batchAction by mutableStateOf(BatchAction.Compress)
    // Saved workflows (F070): where they live, the saved list, the chosen one, and the one being made.
    var workflowStore = WorkflowStore(java.io.File(leaf.pdf.jvm.PdfBoxTools.dataDir, "workflows"))
    var workflows by mutableStateOf<List<Workflow>>(emptyList())
    var workflowChosen by mutableStateOf<String?>(null)
    var workflowName by mutableStateOf("")
    val workflowSteps = androidx.compose.runtime.mutableStateListOf<WorkflowStep>()
    var workflowError by mutableStateOf<String?>(null)
    fun loadWorkflows() { workflows = workflowStore.list(); if (workflowChosen != null && workflows.none { it.name == workflowChosen }) workflowChosen = null }
    fun chooseWorkflow(name: String?) { if (!batchRunning) { workflowChosen = name; workflowError = null } }
    fun addWorkflowStep(a: BatchAction) { workflowError = null; workflowSteps += WorkflowStep(a, batchOption(a)) }
    fun removeWorkflowStep(i: Int) { workflowError = null; if (i in workflowSteps.indices) workflowSteps.removeAt(i) }
    /** Moves step [i] one place up ([by] -1) or down (+1). */
    fun moveWorkflowStep(i: Int, by: Int) { val j = i + by; if (i in workflowSteps.indices && j in workflowSteps.indices) { workflowError = null; val s = workflowSteps.removeAt(i); workflowSteps.add(j, s) } }
    /** Puts the saved workflow [name] into the "make a workflow" area to change it; saving under the same name replaces it. */
    fun editWorkflow(name: String) { val w = workflows.firstOrNull { it.name == name } ?: return; workflowSteps.clear(); workflowSteps.addAll(w.steps); workflowName = w.name; workflowError = null }

    // Choices of the page actions (watermark, header or footer, Bates, turn) and Save the words, as typed on the Batch page.
    var batchMarkText by mutableStateOf("")
    var batchMarkBehind by mutableStateOf(false)
    /** 0..5: top left, top middle, top right, bottom left, bottom middle, bottom right. */
    var batchMarkPlace by mutableStateOf(4)
    var batchBatesPlace by mutableStateOf(5)
    var batchBatesPrefix by mutableStateOf("")
    var batchBatesSuffix by mutableStateOf("")
    var batchBatesDigits by mutableStateOf("6")
    var batchBatesStart by mutableStateOf("1")
    var batchBatesCarry by mutableStateOf(true)
    var batchTurn by mutableStateOf(90)
    var batchTextFormat by mutableStateOf(leaf.pdf.TextFormat.Text)
    /** The choices of [a] as typed above, in the form a saved workflow step keeps (see [MarkOptions]). */
    fun batchOption(a: BatchAction): String {
        fun clean(t: String) = t.replace("|", "").trim()
        return when (a) {
            BatchAction.Compress -> batchCompress.name
            BatchAction.ScanToText -> ocrQuality.name
            BatchAction.ToPictures -> batchFormat.name + "|" + batchDetail.name
            BatchAction.Watermark -> (if (batchMarkBehind) "1" else "0") + "|" + clean(batchMarkText)
            BatchAction.HeaderFooter -> leaf.pdf.MarkPlace.entries[batchMarkPlace].name + "|" + clean(batchMarkText)
            BatchAction.Bates -> listOf(leaf.pdf.MarkPlace.entries[batchBatesPlace].name, batchBatesDigits.trim(), batchBatesStart.trim(), if (batchBatesCarry) "1" else "0", clean(batchBatesPrefix), clean(batchBatesSuffix)).joinToString("|")
            BatchAction.Turn -> batchTurn.toString()
            BatchAction.ToText -> batchTextFormat.name
            else -> ""
        }
    }
    fun saveWorkflow() {
        val w = Workflow(workflowName.trim(), workflowSteps.toList())
        try { workflowStore.save(w); loadWorkflows(); workflowChosen = w.name; workflowName = ""; workflowSteps.clear(); workflowError = null }
        catch (e: IllegalArgumentException) { workflowError = e.message }
    }
    fun deleteWorkflow(name: String) { workflowStore.delete(name); loadWorkflows() }
    /** Adds every PDF directly inside [folder] (not in its sub-folders) to the batch. */
    fun addBatchFolder(folder: File) {
        val pdfs = (folder.listFiles { f -> f.isFile && f.name.endsWith(".pdf", ignoreCase = true) } ?: emptyArray()).sortedBy { it.name.lowercase() }
        if (pdfs.isEmpty()) { message = Message("No PDFs in that folder", "Leaf looks only at the files directly inside the folder, not in folders within it.", false); return }
        addBatchFiles(pdfs)
    }
    var batchFolder by mutableStateOf<File?>(null)
    var batchCompress by mutableStateOf(leaf.pdf.CompressPreset.Balanced)
    var batchPassword by mutableStateOf("")
    /** One owner password for the batch's files whose owner turned off copying (memory only). Empty: those files are skipped. */
    var batchOwnerPassword by mutableStateOf("")
    var batchPasswordRepeat by mutableStateOf("")
    var batchShowPassword by mutableStateOf(false)
    var batchFormat by mutableStateOf(leaf.pdf.PictureFormat.Png)
    var batchDetail by mutableStateOf(leaf.pdf.PictureDetail.Normal)
    var batchRunning by mutableStateOf(false)
        private set
    private val batchStop = java.util.concurrent.atomic.AtomicBoolean(false)

    fun openBatch() {
        settingsOpen = false; mergeOpen = false; organiseOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; printOpen = false; batchOpen = true
        if (ocrLanguages.isEmpty()) ocrLanguages = try { tools.ocrLanguages() } catch (_: Exception) { emptyList() }
        message = null; loadWorkflows()
    }
    /** Closes the page (not while running). The list and results stay, so coming back shows them; the password is forgotten. */
    fun closeBatch() { if (batchRunning) return; batchOpen = false; printOpen = false; batchPassword = ""; batchPasswordRepeat = ""; batchShowPassword = false }

    fun chooseBatchAction(a: BatchAction) { if (!batchRunning) { batchAction = a; message = null } }

    /** Adds PDFs to the list. Other kinds of file and files already in the list are left out with a plain message. */
    fun addBatchFiles(files: List<File>) {
        if (batchRunning) return
        val pdfs = files.filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
        val fresh = pdfs.filter { f -> batchItems.none { sameFile(it.file, f) } }.distinctBy { it.canonicalPath.lowercase() }
        batchItems += fresh.map { BatchItem(it) }
        val skipped = files.size - fresh.size
        message = if (skipped > 0) Message("Some files were left out", "$skipped file${if (skipped == 1) " was" else "s were"} not a PDF or ${if (skipped == 1) "is" else "are"} already in the list.", false) else null
    }
    fun removeBatchItem(item: BatchItem) { if (!batchRunning) batchItems.remove(item) }
    fun clearBatch() { if (!batchRunning) { batchItems.clear(); message = null } }
    /** Forgets what happened and puts every file back to waiting. */
    fun resetBatch() { if (!batchRunning) { batchItems.forEach { it.reset() }; message = null } }

    /** Open tabs with unsaved changes whose files are in the batch (a batch reads the saved files). */
    val batchUnsaved: List<String> get() = tabs.filter { t -> t.doc.dirty && batchItems.any { sameFile(it.file, t.file ?: File("")) } }.map { it.doc.sourceName }

    fun batchSettings() = BatchSettings(
        action = batchAction, folder = batchFolder, compress = batchCompress,
        languages = ocrLanguages.map { it.code }.filter { it in ocrChosen }, quality = ocrQuality, skipPagesWithText = ocrSkipText,
        password = batchPassword, format = batchFormat, detail = batchDetail, workflow = workflows.firstOrNull { it.name == workflowChosen },
        ownerPassword = batchOwnerPassword, option = batchOption(batchAction),
    )

    /** Why the batch cannot start yet, in plain words, or null. */
    fun batchProblem(): String? {
        BatchRunner.problem(batchSettings(), batchItems.size)?.let { return it }
        if ((batchAction == BatchAction.AddPassword || (batchAction == BatchAction.Workflow && workflows.firstOrNull { it.name == workflowChosen }?.steps?.any { it.action == BatchAction.AddPassword } == true)) && batchPassword != batchPasswordRepeat) return "The two passwords are not the same."
        if (batchAction == BatchAction.AddPassword && batchPassword != batchPasswordRepeat) return "The two passwords are not the same."
        return null
    }

    /** Where to look after a run: the chosen folder, or the folder of the first result. */
    fun batchFirstOutput(): File? = batchFolder?.takeIf { batchItems.any { it.output != null } } ?: batchItems.firstNotNullOfOrNull { it.output }?.let { if (it.isDirectory) it.parentFile else it.parentFile }

    fun stopBatch() { batchStop.set(true) }
    /** Shows the running look without running anything (used by the screenshot check only). */
    internal fun previewBatchRunning(on: Boolean) { batchRunning = on }

    /** Puts the failed and not-done files back to waiting and runs them again. */
    fun retryBatchFailed(wait: Boolean = false) {
        if (batchRunning) return
        batchItems.filter { it.status == BatchStatus.Failed || it.status == BatchStatus.Stopped }.forEach { it.reset() }
        startBatch(wait)
    }

    /** Runs the files that are waiting, one after another, in the background. */
    fun startBatch(wait: Boolean = false) {
        if (batchRunning || batchProblem() != null || busy != null) return
        val todo = batchItems.filter { it.status == BatchStatus.Waiting }
        if (todo.isEmpty()) return
        val settings = batchSettings()
        batchStop.set(false); batchRunning = true; message = null
        background("Running a batch of ${todo.size} file${if (todo.size == 1) "" else "s"}", wait, onError = {
            batchRunning = false; message = Message("The batch stopped", it.message ?: "Unknown problem", true)
        }) {
            try { BatchRunner.run(tools, todo, settings, cancelled = { batchStop.get() }) } finally { batchRunning = false }
        }
    }

    // ---- Protect: passwords and limits (F064) ----
    class ProtectSource(val file: File, val protection: leaf.pdf.Protection)
    /** A protected copy was made ([removed] false) or an unprotected one ([removed] true). */
    class ProtectDone(val file: File, val removed: Boolean)
    /** The window asking for the password of [file] before it can be opened; [wrong] when the last try failed. */
    class PasswordPrompt(val file: File, val wrong: Boolean)
    var protectOpen by mutableStateOf(false)
    /** 0 = add a password, 1 = remove a password. */
    var protectMode by mutableStateOf(0)
    var protectSource by mutableStateOf<ProtectSource?>(null)
        private set
    var protectPassword by mutableStateOf("")
    var protectRepeat by mutableStateOf("")
    var protectLimit by mutableStateOf(false)
    var protectOwner by mutableStateOf("")
    var protectCanPrint by mutableStateOf(true)
    var protectCanCopy by mutableStateOf(true)
    var protectCanEdit by mutableStateOf(true)
    var protectCanFill by mutableStateOf(true)
    var protectRemoveWith by mutableStateOf("")
    var protectShow by mutableStateOf(false)
    var protectDone by mutableStateOf<ProtectDone?>(null)
        private set
    var passwordPrompt by mutableStateOf<PasswordPrompt?>(null)
        private set

    private fun clearProtectSecrets() { protectPassword = ""; protectRepeat = ""; protectOwner = ""; protectRemoveWith = ""; protectShow = false }

    /** Opens the Protect page, starting with the file in the tab being shown (if any). */
    fun openProtect() {
        settingsOpen = false; mergeOpen = false; organiseOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; batchOpen = false; printOpen = false; protectOpen = true
        protectDone = null
        val f = active?.file
        if (f != null && protectSource?.file != f) setProtectSource(f)
    }
    fun closeProtect() { protectOpen = false; batchOpen = false; printOpen = false; clearProtectSecrets() }
    fun chooseProtectMode(mode: Int) { protectMode = mode; message = null; protectDone = null; clearProtectSecrets() }

    /** Chooses the PDF to protect or unprotect; whether it already has a password is read in the background. */
    fun setProtectSource(file: File, wait: Boolean = false) {
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so it cannot be protected.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Reading ${file.name}", wait, onError = {
            message = Message("Could not read this file", "${file.name} is damaged, so Leaf cannot protect it.", true)
        }) { protectSource = ProtectSource(file, tools.protection(file)); protectDone = null; message = null; clearProtectSecrets() }
    }

    val protectPermissions: leaf.pdf.PdfPermissions get() = if (protectLimit) leaf.pdf.PdfPermissions(protectCanPrint, protectCanCopy, protectCanEdit, protectCanFill) else leaf.pdf.PdfPermissions()

    /** Why Add a password cannot start yet, in plain words, or null when it can. */
    fun addProtectProblem(): String? {
        val s = protectSource ?: return "Choose a PDF first."
        if (s.protection != leaf.pdf.Protection.None) return "This file already has a password or limits. Use \"Remove a password\" first, then add the new one."
        if (protectLimit && !protectPermissions.limited) return "Untick at least one thing people may do, or turn the limits off."
        if (!protectLimit && protectPassword.isEmpty()) return "Type a password to open the file."
        if (protectPassword != protectRepeat) return "The two passwords are not the same."
        if (protectLimit && protectOwner.isEmpty()) return "Choose a second password for changing the limits."
        if (protectLimit && protectOwner == protectPassword) return "The password for changing the limits must be different from the password to open the file."
        return null
    }

    /** The copy is named after the file and never replaces one that exists. */
    fun protectTarget(): File? {
        val s = protectSource ?: return null
        val base = s.file.name.removeSuffix(".pdf").removeSuffix(".PDF") + if (protectMode == 0) " (protected)" else " (unprotected)"
        var f = File(s.file.parentFile, "$base.pdf"); var n = 2
        while (f.exists()) f = File(s.file.parentFile, "$base $n.pdf").also { n++ }
        return f
    }
    val protectUnsaved: Boolean get() = protectSource?.let { s -> tabs.any { it.doc.dirty && sameFile(it.file, s.file) } } == true

    /** Writes a protected copy next to the original. The passwords are forgotten as soon as it is done. */
    fun addPassword(wait: Boolean = false, target: File? = protectTarget()) {
        val s = protectSource ?: return
        val to = target ?: return
        if (addProtectProblem() != null) return
        val open = protectPassword; val owner = protectOwner; val perms = protectPermissions
        background("Protecting ${s.file.name}", wait, onError = { message = Message("Could not protect this file", it.message ?: "Unknown problem", true) }) {
            tools.addPassword(s.file, open, owner, perms, to)
            protectDone = ProtectDone(to, removed = false); message = null; clearProtectSecrets()
        }
    }

    /** Writes an unprotected copy next to the original, given the password. */
    fun removePassword(wait: Boolean = false, target: File? = protectTarget()) {
        val s = protectSource ?: return
        val to = target ?: return
        val pw = protectRemoveWith
        background("Removing the password from ${s.file.name}", wait, onError = { message = Message("Could not remove the protection", it.message ?: "Unknown problem", true) }) {
            tools.removePassword(s.file, pw, to)
            protectDone = ProtectDone(to, removed = true); message = null; clearProtectSecrets()
        }
    }

    /** Opens [file] with its [password]. A wrong password asks again. Leaf works on an unprotected copy, so Save is refused and Save a copy writes it without the password. */
    fun openWithPassword(file: File, password: String, wait: Boolean = false) {
        background("Opening ${file.name}", wait, onError = {
            if (it is IllegalArgumentException) passwordPrompt = PasswordPrompt(file, wrong = true)
            else message = Message("Could not open this file", "${file.name} is damaged. (${it.message ?: "no detail"})", true)
        }) {
            val d = leaf.pdf.jvm.Pdf.openProtected(file, password)
            val tab = DocTab(nextTabId++, null, d, defaultZoomState).also { it.refresh() }
            active?.releaseMemory()
            tabs.add(tab); activeId = tab.id; message = null; passwordPrompt = null
        }
    }
    fun cancelPasswordPrompt() { passwordPrompt = null }

    /** True for a file Leaf can turn into a PDF to read it: Office, web, text, XPS, DjVu and e-book files (Convert > Other files) and comic books (.cbz). */
    fun convertibleForOpening(file: File): Boolean {
        val ext = file.extension.lowercase()
        if (ext == "cbz") return true
        return ext.isNotEmpty() && ext !in leaf.pdf.PICTURE_EXTENSIONS && runCatching { tools.documentKinds() }.getOrDefault(emptyList()).any { ext in it.extensions }
    }

    /**
     * F009/F056: opens a file that is not a PDF by making a PDF from it first, in Leaf's own folder, and showing that as a new working copy.
     * The original is never changed; Save a copy keeps the PDF where the person chooses.
     */
    private fun openConverted(file: File, wait: Boolean) {
        background("Making a PDF from ${file.name} to open it", wait, onError = {
            message = Message("Could not open this file", it.message ?: "Leaf could not make a PDF from ${file.name}.", true)
        }) {
            val dir = File(leaf.pdf.jvm.PdfBoxTools.dataDir, "opened").apply { mkdirs() }
            val out = File(dir, "${file.nameWithoutExtension}-${System.currentTimeMillis()}.pdf")
            try {
                if (file.extension.equals("cbz", ignoreCase = true)) {
                    val pages = Comics.extract(file, File(leaf.pdf.jvm.PdfBoxTools.dataDir, "comic pages"))
                    try { tools.picturesToPdf(pages, leaf.pdf.PageFit.PictureSize, out) } finally { pages.firstOrNull()?.parentFile?.deleteRecursively() }
                } else tools.convertDocument(file, out, cancelled = { false })
                val d = leaf.pdf.jvm.Pdf.openRecovered(null, out, file.nameWithoutExtension + ".pdf")
                val tab = DocTab(nextTabId++, null, d, defaultZoomState).also { it.refresh() }
                active?.releaseMemory()
                tabs.add(tab); activeId = tab.id
                message = Message("Opened as a new PDF", "Leaf made a PDF from ${file.name} so you can read and change it. The original is not changed. Use Save a copy to keep the PDF.", false)
            } finally { out.delete() }
        }
    }

    // ---- Convert: PDF to pictures, pictures to PDF (F053) ----
    class ConvertSource(val file: File, val pages: Int)
    /** Pages saved as pictures: the [result], and the pages' count asked for. */
    class PicturesDone(val result: leaf.pdf.PicturesResult)
    /** A PDF made from pictures: the new [file] and its [pages]. */
    class PdfMadeFromPictures(val file: File, val pages: Int)
    var convertOpen by mutableStateOf(false)
    /** 0 = PDF to pictures, 1 = pictures to PDF, 2 = PDF to text. */
    var convertMode by mutableStateOf(0)
    var convertSource by mutableStateOf<ConvertSource?>(null)
        private set
    var convertRange by mutableStateOf("")
    var pictureFormat by mutableStateOf(leaf.pdf.PictureFormat.Png)
    var pictureDetail by mutableStateOf(leaf.pdf.PictureDetail.Normal)
    val convertPictures = androidx.compose.runtime.mutableStateListOf<File>()
    var pageFit by mutableStateOf(leaf.pdf.PageFit.A4)
    /** (done, total) while a conversion is running, else null. */
    var convertProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var picturesDone by mutableStateOf<PicturesDone?>(null)
        private set
    var pdfFromPicturesDone by mutableStateOf<PdfMadeFromPictures?>(null)
        private set
    private val convertStop = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Opens the Convert page ([mode] 0 pictures, 1 pictures to PDF, 2 words as text; null keeps the last), starting with the file in the tab being shown (if any). */
    fun openConvert(mode: Int? = null) {
        if (docKinds.isEmpty()) docKinds = try { tools.documentKinds() } catch (_: Exception) { emptyList() }
        settingsOpen = false; mergeOpen = false; organiseOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; protectOpen = false; batchOpen = false; printOpen = false; convertOpen = true
        picturesDone = null; pdfFromPicturesDone = null; textDone = null; docDone = null; docError = null
        if (mode != null && convertProgress == null) convertMode = mode
        val f = active?.file
        if (convertMode != 1 && f != null && convertSource?.file != f) setConvertSource(f)
    }
    fun closeConvert() { if (convertProgress == null) convertOpen = false }
    fun chooseConvertMode(mode: Int) { if (convertProgress == null) { convertMode = mode; message = null; picturesDone = null; pdfFromPicturesDone = null; textDone = null; docDone = null; docError = null } }
    fun stopConvert() { convertStop.set(true) }

    /** Chooses the PDF whose pages become pictures. */
    fun setConvertSource(file: File, wait: Boolean = false) {
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so its pages cannot be turned into pictures.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Reading ${file.name}", wait, onError = {
            message = Message("Could not read this file", "${file.name} is damaged or protected by a password, so Leaf cannot convert it.", true)
        }) { convertSource = ConvertSource(file, tools.pageCount(file)); convertRange = ""; picturesDone = null; textDone = null; convertTextSurvey = null; message = null }
    }

    /** The pages typed in the range box, or a plain-words problem. */
    fun convertPages(): leaf.pdf.RangeResult? = convertSource?.let { leaf.pdf.parsePageRange(convertRange, it.pages) }

    /** The folder the pictures go in: next to the original, named after it, never one that already exists. */
    fun picturesFolder(): File? {
        val s = convertSource ?: return null
        val base = s.file.name.removeSuffix(".pdf").removeSuffix(".PDF") + " (pictures)"
        var f = File(s.file.parentFile, base); var n = 2
        while (f.exists()) f = File(s.file.parentFile, "$base $n").also { n++ }
        return f
    }
    val convertUnsaved: Boolean get() = convertSource?.let { s -> tabs.any { it.doc.dirty && sameFile(it.file, s.file) } } == true

    /** Saves the chosen pages as pictures in the background. */
    fun pagesToPictures(wait: Boolean = false, folder: File? = picturesFolder()) {
        val s = convertSource ?: return
        val to = folder ?: return
        val pages = (convertPages() as? leaf.pdf.RangeResult.Pages)?.pages?.takeIf { it.isNotEmpty() } ?: return
        val format = pictureFormat; val detail = pictureDetail
        convertStop.set(false); convertProgress = 0 to pages.size; picturesDone = null
        background("Saving pages from ${s.file.name} as pictures", wait, onError = {
            convertProgress = null
            message = if (it is java.util.concurrent.CancellationException) Message("Stopped", "Nothing was saved and the original was not changed.", false)
                      else Message("Could not make the pictures", it.message ?: "Unknown problem", true)
        }) {
            val r = tools.pdfToPictures(s.file, pages, format, detail, to, onProgress = { d, t -> convertProgress = d to t }, cancelled = { convertStop.get() }, ownerPassword = copyLimits.passwordFor(s.file))
            picturesDone = PicturesDone(r); convertProgress = null; message = null
        }
    }

    // ---- Convert: PDF to text, Markdown, web page (F054) ----
    /** Words saved from a PDF: the new [file], its [format] and what it holds. */
    class TextDone(val file: File, val format: leaf.pdf.TextFormat, val result: leaf.pdf.TextExportResult)
    var textFormat by mutableStateOf(leaf.pdf.TextFormat.Text)
    var textMarkers by mutableStateOf(true)
    var textDropRunning by mutableStateOf(true)
    var textKeepLines by mutableStateOf(false)
    var textDone by mutableStateOf<TextDone?>(null)
        private set
    /** How many pages of the chosen PDF have words of their own, read when the text mode is shown; null until then. */
    var convertTextSurvey by mutableStateOf<leaf.pdf.OcrSurvey?>(null)
        private set
    /** True when the chosen PDF's owner turned off copying: the words are only saved after the owner password is typed in [textOwnerPassword]. Null until read. */
    val convertCopyLimited: Boolean? get() = convertSource?.let { copyLimits.of(it.file) }
    var textOwnerPassword: String
        get() = convertSource?.let { copyLimits.password(it.file) }.orEmpty()
        set(v) { convertSource?.let { copyLimits.setPassword(it.file, v) } }

    /** Reads how many pages of the chosen PDF have text (for the warning about scans). Off the UI thread; harmless to repeat. */
    suspend fun loadConvertTextSurvey() {
        val s = convertSource ?: return
        copyLimits.load(s.file)
        if (convertTextSurvey != null) return
        try { val sv = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tools.ocrSurvey(s.file) }; if (convertSource === s) convertTextSurvey = sv } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
    }

    /** The file the words go in: next to the original, named after it with the format's ending, never one that already exists. */
    fun textTarget(): File? {
        val s = convertSource ?: return null
        val base = s.file.name.removeSuffix(".pdf").removeSuffix(".PDF"); val ext = textFormat.extension
        var f = File(s.file.parentFile, "$base.$ext"); var n = 2
        while (f.exists()) f = File(s.file.parentFile, "$base $n.$ext").also { n++ }
        return f
    }

    /** Saves the words of the chosen pages in the background. */
    fun pdfToText(wait: Boolean = false, target: File? = textTarget()) {
        val s = convertSource ?: return
        val to = target ?: return
        val pages = (convertPages() as? leaf.pdf.RangeResult.Pages)?.pages?.takeIf { it.isNotEmpty() } ?: return
        val format = textFormat
        val options = leaf.pdf.TextExportOptions(textMarkers, textDropRunning, textKeepLines && format == leaf.pdf.TextFormat.Text)
        convertStop.set(false); convertProgress = 0 to pages.size; textDone = null
        background("Saving the words of ${s.file.name}", wait, onError = {
            convertProgress = null
            message = if (it is java.util.concurrent.CancellationException) Message("Stopped", "Nothing was saved and the original was not changed.", false)
                      else Message("Could not save the words", it.message ?: "Unknown problem", true)
        }) {
            val r = tools.pdfToText(s.file, pages, format, options, to, onProgress = { d, t -> convertProgress = d to t }, cancelled = { convertStop.get() }, ownerPassword = textOwnerPassword.takeIf { it.isNotEmpty() })
            textDone = TextDone(to, format, r); convertProgress = null; message = null
        }
    }

    // ---- Other files to PDF (F056 Office, F009 XPS/DjVu/e-books), a mode of the Convert page ----
    var docSource by mutableStateOf<File?>(null)
    var docDone by mutableStateOf<Pair<File, String>?>(null)
    var docError by mutableStateOf<String?>(null)
    var docWorking by mutableStateOf(false)
    /** What can be converted and whether each program is there. Read when the page opens. */
    var docKinds by mutableStateOf<List<leaf.pdf.DocumentKind>>(emptyList())
    fun chooseDocSource(f: File) { docSource = f; docDone = null; docError = null }
    fun docTarget(): File? = docSource?.let { BatchRunner.freeName(it.parentFile, it.nameWithoutExtension, ".pdf") }
    fun convertDocument(wait: Boolean = false) {
        val src = docSource ?: return; val target = docTarget() ?: return
        docDone = null; docError = null; docWorking = true
        background("Making a PDF from ${src.name}", wait, onError = { docWorking = false; docError = it.message ?: "Leaf could not make a PDF from this file." }) {
            val tool = tools.convertDocument(src, target, cancelled = { false })
            docDone = target to tool; docWorking = false
        }
    }

    /** Opens a comic book file (.cbz) and adds its page pictures, in reading order, to the list. Off the UI thread. */
    fun addComic(cbz: File, wait: Boolean = false) {
        if (convertProgress != null) return
        background("Taking the pages out of the comic book", wait, onError = { message = Message("That did not work", it.message ?: "Leaf could not open the comic book.", true) }) {
            val pages = Comics.extract(cbz, File(leaf.pdf.jvm.PdfBoxTools.dataDir, "comic pages"))
            convertPictures += pages; pdfFromPicturesDone = null
            message = Message("Added ${pages.size} page${if (pages.size == 1) "" else "s"} from \"${cbz.name}\"", "They are in reading order. Check the order below, then make the PDF.", false)
        }
    }

    /** Adds picture files to the list (ignoring other kinds with a plain message, and ones already in it). */
    fun addPictures(files: List<File>) {
        val ok = files.filter { it.isFile && it.extension.lowercase() in leaf.pdf.PICTURE_EXTENSIONS }
        val bad = files.size - ok.size
        convertPictures += ok.filter { f -> convertPictures.none { sameFile(it, f) } }
        pdfFromPicturesDone = null
        message = if (bad > 0) Message("Some files were left out", "$bad file${if (bad == 1) " was" else "s were"} not a picture Leaf can use. Leaf reads PNG, JPG, BMP, GIF and TIFF pictures.", false) else null
    }
    fun movePicture(from: Int, to: Int) { if (from in convertPictures.indices && to in convertPictures.indices) convertPictures.add(to, convertPictures.removeAt(from)) }
    fun removePicture(index: Int) { if (index in convertPictures.indices) convertPictures.removeAt(index) }

    /** The PDF made from the pictures: next to the first picture, named after it, never over a file that exists. */
    fun picturesPdfTarget(): File? {
        val first = convertPictures.firstOrNull() ?: return null
        var f = File(first.parentFile, first.nameWithoutExtension + ".pdf"); var n = 2
        while (f.exists()) f = File(first.parentFile, "${first.nameWithoutExtension} $n.pdf").also { n++ }
        return f
    }

    /** Makes one PDF with a page per picture, in the background. */
    fun picturesToPdf(wait: Boolean = false, target: File? = picturesPdfTarget()) {
        val to = target ?: return
        val list = convertPictures.toList().ifEmpty { return }
        val fit = pageFit
        convertStop.set(false); convertProgress = 0 to list.size; pdfFromPicturesDone = null
        background("Making a PDF from ${list.size} picture${if (list.size == 1) "" else "s"}", wait, onError = {
            convertProgress = null
            message = if (it is java.util.concurrent.CancellationException) Message("Stopped", "Nothing was saved.", false)
                      else Message("Could not make the PDF", it.message ?: "Unknown problem", true)
        }) {
            val n = tools.picturesToPdf(list, fit, to, onProgress = { d, t -> convertProgress = d to t }, cancelled = { convertStop.get() })
            pdfFromPicturesDone = PdfMadeFromPictures(to, n); convertProgress = null; message = null
        }
    }

    // ---- Scan paper (F057): pages go onto the Pictures to PDF list ----
    var scanNote by mutableStateOf<String?>(null)
        private set
    var scanning by mutableStateOf(false)
        private set
    /** Where scanned pages are kept: a "Leaf scans" folder in Documents, so the PDF made from them lands there too. */
    internal fun scanFolder(): File {
        System.getenv("LEAF_SCAN_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }  // checks keep scans out of Documents
        val home = File(System.getProperty("user.home"))
        return File(File(home, "Documents").takeIf { it.isDirectory } ?: home, "Leaf scans")
    }
    /** Opens Convert on Pictures to PDF, ready to scan. */
    fun openScan() { openConvert(1); scanNote = null }
    /** Asks Windows to scan one page (its own scan window opens) and adds it to the end of the list. */
    fun scanPage(wait: Boolean = false, folder: File = scanFolder()) {
        if (scanning || convertProgress != null) return
        scanNote = null; message = null
        val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"))
        var target = File(folder, "Scan $stamp.png"); var n = 2
        while (target.exists()) target = File(folder, "Scan $stamp $n.png").also { n++ }
        scanning = true
        val t = target
        background("Scanning a page", wait, onError = { scanning = false; message = Message("Could not scan", it.message ?: "Unknown problem", true) }) {
            val r = scanner.scan(t)
            scanning = false
            when (r) {
                is ScanResult.Saved -> { convertPictures += r.file; pdfFromPicturesDone = null; scanNote = "Scanned page ${convertPictures.size}. Put the next page on the scanner and press Scan another page, or make the PDF." }
                ScanResult.Cancelled -> scanNote = "No page was scanned. The list is as it was."
                ScanResult.NoScanner -> message = Message("Windows cannot find a scanner", "Check it is switched on and connected with its cable, then try again. Some older scanners only work with their own program: scan there, save the pages as pictures, and add them here with Choose pictures.", true)
                is ScanResult.Failed -> message = Message("Could not scan", r.why, true)
            }
        }
    }

    // ---- New PDFs from nothing or from the clipboard (F057) ----
    /** Where new PDFs go: the Documents folder when there is one (else the home folder), under a name that is not taken. */
    internal fun newFileTarget(baseName: String, folder: File? = null): File {
        val home = File(System.getProperty("user.home"))
        val dir = folder ?: File(home, "Documents").takeIf { it.isDirectory } ?: home
        var f = File(dir, "$baseName.pdf"); var n = 2
        while (f.exists()) f = File(dir, "$baseName $n.pdf").also { n++ }
        return f
    }

    /** Makes a new PDF with one empty page of [paper], saves it in Documents and opens it. Pages can be added in Organise. */
    fun newBlankPdf(paper: leaf.pdf.BlankPaper = leaf.pdf.BlankPaper.A4, wait: Boolean = false, folder: File? = null) {
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val target = newFileTarget("New blank ${paper.label} PDF", folder)
        background("Making a new PDF", wait, onError = { message = Message("Could not make a new PDF", it.message ?: "Unknown problem", true) }) {
            tools.blankPdf(paper, 1, target)
            message = Message("New blank PDF made", "It has one empty ${paper.label} page and is saved as ${target.name} in ${target.parentFile.name}. Use Organise pages to add more pages.", false)
            runWhenIdle { open(target) }
        }
    }

    /** True when the clipboard holds a picture (a screenshot or a copied image). */
    fun clipboardHasPicture(): Boolean = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor) }.getOrDefault(false)

    /** Makes a one-page A4 PDF from the picture on the clipboard, saves it in Documents and opens it. [picture] is for checks, which have no real clipboard. */
    fun pdfFromClipboard(wait: Boolean = false, folder: File? = null, picture: java.awt.Image? = null) {
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val image = picture ?: runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.imageFlavor) as? java.awt.Image }.getOrNull()
        if (image == null) { message = Message("There is no picture on the clipboard", "Copy a picture or take a screenshot first (for example Win + Shift + S), then try again.", false); return }
        val target = newFileTarget("Clipboard picture", folder)
        background("Making a PDF from the clipboard picture", wait, onError = { message = Message("Could not make the PDF", it.message ?: "Unknown problem", true) }) {
            val w = image.getWidth(null); val h = image.getHeight(null)
            require(w > 0 && h > 0) { "The picture on the clipboard is empty." }
            val tmp = File.createTempFile("leaf-clipboard-", ".png")
            try {
                val bmp = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
                bmp.createGraphics().also { it.color = java.awt.Color.WHITE; it.fillRect(0, 0, w, h); it.drawImage(image, 0, 0, null); it.dispose() }
                javax.imageio.ImageIO.write(bmp, "png", tmp)
                tools.picturesToPdf(listOf(tmp), leaf.pdf.PageFit.A4, target)
            } finally { tmp.delete() }
            message = Message("PDF made from the clipboard", "It is saved as ${target.name} in ${target.parentFile.name}.", false)
            runWhenIdle { open(target) }
        }
    }

    /** Shows the working card without running a conversion (used by the screenshot check only). */
    internal fun previewConvertProgress(done: Int, total: Int) { convertProgress = done to total }
    internal fun previewPicturesDone(r: leaf.pdf.PicturesResult) { picturesDone = PicturesDone(r) }
    internal fun previewPdfDone(f: File, pages: Int) { pdfFromPicturesDone = PdfMadeFromPictures(f, pages) }
    internal suspend fun previewTextSurvey() = loadConvertTextSurvey()

    // ---- Scan to text / OCR (F062) ----
    class OcrSource(val file: File, val survey: leaf.pdf.OcrSurvey)
    /** What a scan to text did: the [result], and the new [file] (when one was written). [allSkipped] is true when every page already had text. */
    class OcrDone(val result: leaf.pdf.OcrResult, val file: File, val allSkipped: Boolean)
    var ocrOpen by mutableStateOf(false)
    var ocrSource by mutableStateOf<OcrSource?>(null)
        private set
    var ocrLanguages by mutableStateOf<List<leaf.pdf.OcrLanguage>>(emptyList())
        private set
    var ocrChosen by mutableStateOf(setOf("eng"))
    var ocrQuality by mutableStateOf(leaf.pdf.OcrQuality.Standard)
    var ocrSkipText by mutableStateOf(true)
    /** (pages done, pages to do) while a scan is running, else null. */
    var ocrProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var ocrDone by mutableStateOf<OcrDone?>(null)
        private set
    private val ocrStop = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Opens the Scan to text page, starting with the file in the tab being shown (if any). */
    fun openOcr() {
        settingsOpen = false; mergeOpen = false; organiseOpen = false; splitOpen = false; compressOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; ocrOpen = true; ocrDone = null
        if (ocrLanguages.isEmpty()) ocrLanguages = try { tools.ocrLanguages() } catch (_: Exception) { emptyList() }
        val f = active?.file
        if (f != null && ocrSource?.file != f) setOcrSource(f)
    }
    fun closeOcr() { if (ocrProgress == null) ocrOpen = false }

    fun toggleOcrLanguage(code: String) { ocrChosen = if (code in ocrChosen) ocrChosen - code else ocrChosen + code }

    /** The folder where language files live (and where the user can add more). */
    fun ocrLanguageFolder(): File = File(leaf.pdf.jvm.PdfBoxTools.dataDir, "tessdata").also { it.mkdirs() }

    /** Chooses the PDF to scan; the pages that already have text are counted in the background. */
    fun setOcrSource(file: File, wait: Boolean = false) {
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so it cannot be scanned.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Reading ${file.name}", wait, onError = {
            message = Message("Could not read this file", "${file.name} is damaged or protected by a password, so Leaf cannot scan it.", true)
        }) { ocrSource = OcrSource(file, tools.ocrSurvey(file)); ocrDone = null; message = null }
    }

    /** The searchable copy: next to the original, named after it, and never a file that already exists. */
    fun ocrTarget(): File? {
        val s = ocrSource ?: return null
        val base = s.file.name.removeSuffix(".pdf").removeSuffix(".PDF") + " (searchable)"
        var f = File(s.file.parentFile, "$base.pdf"); var n = 2
        while (f.exists()) f = File(s.file.parentFile, "$base $n.pdf").also { n++ }
        return f
    }
    /** Open tabs whose unsaved changes the scan will not see (it reads the saved file). */
    val ocrUnsaved: Boolean get() = ocrSource?.let { s -> tabs.any { it.doc.dirty && sameFile(it.file, s.file) } } == true

    fun stopOcr() { ocrStop.set(true) }
    /** Shows the working card without running a scan (used by the screenshot check only). */
    internal fun previewOcrProgress(done: Int, total: Int) { ocrProgress = done to total }

    /** Reads the pages in the background and writes the searchable copy. The original is never changed. */
    fun ocr(wait: Boolean = false, target: File? = ocrTarget()) {
        val s = ocrSource ?: return
        val to = target ?: return
        val languages = ocrLanguages.map { it.code }.filter { it in ocrChosen }
        if (languages.isEmpty()) return
        val quality = ocrQuality; val skip = ocrSkipText
        ocrStop.set(false)
        ocrProgress = 0 to maxOf(1, if (skip) s.survey.pages - s.survey.pagesWithText else s.survey.pages)
        background("Reading ${s.file.name}", wait, onError = {
            ocrProgress = null
            message = if (it is java.util.concurrent.CancellationException) Message("Stopped", "Scan to text was stopped. Nothing was saved and the original was not changed.", false)
                      else Message("Could not scan", it.message ?: "Unknown problem", true)
        }) {
            val r = tools.ocr(s.file, languages, quality, skip, to, onProgress = { done, total -> ocrProgress = done to total }, cancelled = { ocrStop.get() }, ownerPassword = copyLimits.passwordFor(s.file))
            ocrDone = OcrDone(r, to, allSkipped = r.pagesSkipped == s.survey.pages); ocrProgress = null; message = null
        }
    }

    // ---- Organise pages (F037, F038, F040) ----
    /** The Organise page (a grid of every page) covers the reader while true. */
    var organiseOpen by mutableStateOf(false)
    /** Set by the Home card when no file is open yet: the Organise page opens as soon as the chosen file is open. */
    var organiseAfterOpen = false
    val selection: Set<Int> get() = active?.let { t -> val n = t.doc.view.pageCount; t.selection.filter { it in 0 until n }.toSet() } ?: emptySet()

    /** Opens the Organise page for the shown file; with no file open, [organiseAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openOrganise(): Boolean {
        if (active == null) { organiseAfterOpen = true; return false }
        flushInk()
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = true
        return true
    }
    /** Opens Organise with page [i] chosen (from the right-click menu). */
    fun openOrganiseWith(i: Int) { if (openOrganise()) selectPage(i) }
    /** Opens Print with only page [i] chosen (from the right-click menu). */
    fun printOnePage(i: Int) { val t = active ?: return; t.currentPage = i; if (openPrint()) printPagesMode = 1 }
    fun closeOrganise() { organiseOpen = false; organiseAfterOpen = false }

    /** Click = just that page; Ctrl-click = add or remove it; Shift-click = everything from the last clicked page. */
    fun selectPage(i: Int, ctrl: Boolean = false, shift: Boolean = false) {
        val t = active ?: return
        if (i !in 0 until t.doc.view.pageCount) return
        t.selection = when {
            shift -> (minOf(t.selectAnchor, i)..maxOf(t.selectAnchor, i)).toSet().let { if (ctrl) t.selection + it else it }
            ctrl -> if (i in t.selection) t.selection - i else t.selection + i
            else -> setOf(i)
        }
        if (!shift) t.selectAnchor = i
        t.cursor = i
    }
    fun selectAllPages() { val t = active ?: return; t.selection = (0 until t.doc.view.pageCount).toSet() }
    fun clearSelection() { active?.selection = emptySet() }

    private fun arrange(what: String, label: String, plan: leaf.pdf.ArrangePlan?, tooFew: String? = null) {
        if (plan == null) { message = Message("Could not $what", tooFew ?: "That would leave no pages.", false); return }
        guarded(what, label) { t ->
            t.doc.arrange(plan.specs)
            t.selection = plan.selectAfter
            t.currentPage = t.currentPage.coerceAtMost(t.doc.view.pageCount - 1)
        }
    }
    fun pageCountNow() = doc?.view?.pageCount ?: 0
    fun turnSelection(degrees: Int, s: Set<Int> = selection) { if (s.isNotEmpty()) arrange("turn the pages", "Turning ${s.size} page${if (s.size == 1) "" else "s"}", leaf.pdf.Arrange.rotate(pageCountNow(), s, degrees)) }
    fun deleteSelection(s: Set<Int> = selection) {
        if (s.isEmpty()) return
        arrange("delete the pages", "Deleting ${s.size} page${if (s.size == 1) "" else "s"}", leaf.pdf.Arrange.delete(pageCountNow(), s), "A PDF needs at least one page, so not every page can be deleted. Keep one, or close the file instead.")
    }
    /**
     * Looks at every page as drawn and chooses the ones that show only paper, so the person can look at them and press Delete.
     * Nothing is deleted here. A page with very faint writing could count as blank, which is why the pages are chosen, not removed.
     */
    fun findBlankPages(wait: Boolean = false) {
        val t = active ?: return
        background("Looking for blank pages", wait, onError = { message = Message("Could not look for blank pages", it.message ?: "Unknown problem", true) }) {
            val found = t.doc.blankPages { done, total -> busy = "Looking for blank pages ($done of $total)" }
            t.selection = found.toSet()
            message = when {
                found.isEmpty() -> Message("No blank pages found", "Every page has something printed or drawn on it.", false)
                found.size == t.doc.view.pageCount -> Message("Every page looks blank", "Nothing is chosen to delete, because a PDF needs at least one page. If this file is a scan, the pages may be very faint.", false)
                else -> Message("Found ${found.size} blank page${if (found.size == 1) "" else "s"}", "${if (found.size == 1) "It is" else "They are"} chosen: ${found.sortedBy { it }.joinToString(", ") { (it + 1).toString() }}. Look at ${if (found.size == 1) "it" else "them"}, then press Delete. Delete can be undone.", false)
            }
            if (found.size == t.doc.view.pageCount) t.selection = emptySet()
        }
    }
    /**
     * F042: looks at every page and chooses the ones that show sideways or upside down, saying which and how they would turn.
     * Nothing turns until the person presses "Turn them upright" (one undoable step).
     */
    fun findSidewaysPages(wait: Boolean = false) {
        val t = active ?: return
        background("Looking for sideways pages", wait, onError = { message = Message("Could not look for sideways pages", it.message ?: "Unknown problem", true) }) {
            val found = t.doc.sidewaysPages({ done, total -> busy = "Looking for sideways or upside-down pages ($done of $total)" })
            t.uprightTurns = found.associate { it.page to it.degrees }; t.uprightFor = t.doc.revision
            t.selection = found.map { it.page }.toSet()
            fun how(deg: Int) = when (deg) { 90 -> "a quarter turn right"; 180 -> "upside down"; else -> "a quarter turn left" }
            message = if (found.isEmpty()) Message("Every page is the right way up", "Leaf found no sideways or upside-down pages. Pages with very little on them cannot be judged and are left as they are.", false)
            else Message("Found ${found.size} page${if (found.size == 1) "" else "s"} to turn",
                found.groupBy { it.degrees }.entries.sortedBy { it.key }.joinToString("; ") { (deg, l) -> "${how(deg)}: ${if (l.size == 1) "page" else "pages"} ${l.joinToString(", ") { (it.page + 1).toString() }}" }.replaceFirstChar { it.uppercase() } +
                    ". ${if (found.size == 1) "It is" else "They are"} chosen. Look, then press \"Turn them upright\". It can be undone.", false)
        }
    }
    /** F042: turns each found page by its own amount, as one undoable step. */
    fun turnFoundUpright() {
        val t = active ?: return
        val turns = t.uprightTurns.takeIf { t.uprightFor == t.doc.revision && it.isNotEmpty() } ?: return
        t.uprightTurns = emptyMap()
        arrange("turn the pages", "Turning ${turns.size} page${if (turns.size == 1) "" else "s"} upright", leaf.pdf.Arrange.turnEach(pageCountNow(), turns))
    }
    /** Replaces the contents list (bookmarks) of the open file as one undoable step; the file on disk changes only when saved. */
    fun setContents(items: List<leaf.pdf.OutlineItem>) { guarded("change the contents list", "Changing the contents list") { t -> t.doc.setOutline(items) } }
    fun duplicateSelection(s: Set<Int> = selection) { if (s.isNotEmpty()) arrange("copy the pages", "Copying ${s.size} page${if (s.size == 1) "" else "s"}", leaf.pdf.Arrange.duplicate(pageCountNow(), s)) }
    fun nudgeSelection(step: Int, s: Set<Int> = selection) { if (s.isNotEmpty()) arrange("move the pages", "Moving pages", leaf.pdf.Arrange.nudge(pageCountNow(), s, step)) }
    /** Moves the selected pages so they sit just before page [before] (the page count puts them last). Used by dragging. */
    fun moveSelectionBefore(before: Int) { val s = selection; if (s.isNotEmpty()) arrange("move the pages", "Moving pages", leaf.pdf.Arrange.move(pageCountNow(), s, before)) }
    fun reversePages() { if (pageCountNow() > 1) arrange("reverse the pages", "Reversing the page order", leaf.pdf.Arrange.reverse(pageCountNow())) }
    /** A blank page after the last selected page, or at the end when nothing is selected. */
    fun insertBlank() { val n = pageCountNow(); if (n > 0) arrange("add a blank page", "Adding a blank page", leaf.pdf.Arrange.blankAfter(n, selection.maxOrNull() ?: (n - 1))) }

    /** A question for the owner password of [file], whose owner turned off copying; [retry] runs the tool again once it is typed. */
    class OwnerPrompt(val file: File, val action: String, val wrong: Boolean, val retry: () -> Unit)
    var ownerPrompt by mutableStateOf<OwnerPrompt?>(null)
        private set
    private fun askOwnerPassword(file: File, action: String, wrong: Boolean, retry: () -> Unit) {
        if (wrong) copyLimits.setPassword(file, "")
        ownerPrompt = OwnerPrompt(file, action, wrong, retry)
    }
    /** F034: the question asked before the first change to a signed file in a tab. */
    class SignedAsk(val tab: DocTab, val name: String, val go: () -> Unit)
    var askSignedEdit by mutableStateOf<SignedAsk?>(null)
        private set
    /** True when [t] is a signed file not yet agreed to change: asks, and [go] makes the change once the person agrees. */
    private fun signedGate(t: DocTab, go: () -> Unit): Boolean {
        if (!t.signedFile || t.signedEditAgreed) return false
        askSignedEdit = SignedAsk(t, t.doc.sourceName, go)
        return true
    }
    fun answerSignedEdit(change: Boolean) {
        val a = askSignedEdit ?: return
        askSignedEdit = null
        if (change) { a.tab.signedEditAgreed = true; a.go() } else { a.tab.pendingNotes.clear(); a.tab.formPending.clear(); a.tab.refresh() }
    }

    /** B005: a file with limits is changed only after its owner password; the changed versions keep the same limits. [retry] makes the change again. */
    private fun askToUnlock(t: DocTab, file: File, wrong: Boolean, retry: () -> Unit) {
        askOwnerPassword(file, "change", wrong) {
            val pw = copyLimits.password(file)
            if (t.doc.unlockForEditing(pw)) retry() else askToUnlock(t, file, true, retry)
        }
    }

    /** Keeps [password] for this session and runs the waiting tool again. */
    fun answerOwnerPrompt(password: String) { val p = ownerPrompt ?: return; if (password.isEmpty()) return; copyLimits.setPassword(p.file, password); ownerPrompt = null; p.retry() }
    fun cancelOwnerPrompt() { ownerPrompt = null }

    /** Saves the selected pages as a new PDF (the open file is not changed). */
    fun extractSelection(target: File, wait: Boolean = false) {
        val t = active ?: return
        val pages = t.selection.sorted(); if (pages.isEmpty()) return
        val src = t.file
        background("Saving ${pages.size} page${if (pages.size == 1) "" else "s"}", wait, onError = {
            if (src != null && it.message == WRONG_PASSWORD) askOwnerPassword(src, "save pages from", true) { extractSelection(target, wait) }
            else message = Message("Could not save the pages", it.message ?: "Unknown problem", true)
        }) {
            if (src != null && copyLimits.loadNow(src) && copyLimits.password(src).isEmpty()) { askOwnerPassword(src, "save pages from", false) { extractSelection(target, wait) }; return@background }
            t.doc.extractPages(pages, target, src?.let { copyLimits.passwordFor(it) })
            message = Message("Saved ${pages.size} page${if (pages.size == 1) "" else "s"}", "They are in ${target.name}. This file was not changed.", false)
        }
    }

    // ---- Add pages from another PDF: which pages and where (F047) ----
    /** [replacing]: the pages of this file (zero-based) the new ones take the place of (F038); null when adding. */
    class InsertAsk(val file: File, val pages: Int, val replacing: List<Int>? = null)
    /** The question shown after choosing the PDF to take pages from; null when none. */
    var insertAsk by mutableStateOf<InsertAsk?>(null)
        private set
    var insertRange by mutableStateOf("")
    /** 0 = after the chosen pages (or at the end), 1 = after a typed page, 2 = after every few pages. */
    var insertWhere by mutableStateOf(0)
    var insertAfterPage by mutableStateOf("")
    var insertEvery by mutableStateOf("")

    /** Reads how many pages [file] has and asks which of them to add, and where. */
    fun askInsert(file: File, wait: Boolean = false) = askFor(file, null, wait)

    /** F038: reads how many pages [file] has and asks which of them take the place of the chosen pages. */
    fun askReplace(file: File, wait: Boolean = false) {
        val chosen = active?.selection?.sorted().orEmpty()
        if (chosen.isEmpty()) { message = Message("Choose the pages to replace", "Click the pages that should go, then choose Replace with pages from a PDF.", false); return }
        askFor(file, chosen, wait)
    }

    private fun askFor(file: File, replacing: List<Int>?, wait: Boolean) {
        val t = active ?: return
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so its pages were not added.", false); return }
        if (sameFile(t.file, file)) { message = Message("That is this file", "Choose a different PDF to take pages from.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        background("Reading ${file.name}", wait, onError = { message = Message("Could not read that PDF", "${file.name} is damaged or protected by a password. (${it.message ?: "no detail"})", true) }) {
            val n = tools.pageCount(file)
            insertRange = ""; insertWhere = 0; insertAfterPage = ""; insertEvery = ""
            insertAsk = InsertAsk(file, n, replacing); message = null
        }
    }
    fun cancelInsert() { insertAsk = null }

    /** The pages to take and the places to put them, or a plain-words problem. */
    fun insertChoice(): Result<Pair<List<Int>, List<Int>>> {
        val a = insertAsk ?: return Result.failure(IllegalStateException("Nothing to add."))
        val t = active ?: return Result.failure(IllegalStateException("No file is open."))
        val n = t.doc.view.pageCount
        val pages = when (val r = leaf.pdf.parsePageRange(insertRange, a.pages)) {
            is leaf.pdf.RangeResult.Pages -> r.pages.takeIf { it.isNotEmpty() } ?: return Result.failure(IllegalArgumentException("Choose at least one page."))
            is leaf.pdf.RangeResult.Problem -> return Result.failure(IllegalArgumentException(r.message))
        }
        a.replacing?.let { return Result.success(pages to listOf(it.first())) } // replacing: the new pages go where the first chosen page was
        val place = when (insertWhere) {
            1 -> leaf.pdf.InsertPlace.At(insertAfterPage.trim().toIntOrNull() ?: return Result.failure(IllegalArgumentException("Type the page number to add them after (0 puts them first).")))
            2 -> leaf.pdf.InsertPlace.Every(insertEvery.trim().toIntOrNull() ?: return Result.failure(IllegalArgumentException("Type how many pages go between each copy.")))
            else -> leaf.pdf.InsertPlace.At((t.selection.maxOrNull() ?: (n - 1)) + 1)
        }
        return leaf.pdf.insertPlaces(n, place).map { pages to it }
    }

    /** Adds the chosen pages at the chosen places as one undoable step. */
    fun confirmInsert(wait: Boolean = false) {
        val a = insertAsk ?: return
        val t = active ?: return
        val (pages, places) = insertChoice().getOrElse { return }
        val file = a.file
        insertAsk = null
        background("${if (a.replacing != null) "Replacing pages with pages from" else "Adding pages from"} ${file.name}", wait, onError = {
            if (it.message == WRONG_PASSWORD) askOwnerPassword(file, "take pages from", true) { insertAsk = a; confirmInsert(wait) }
            else message = Message(if (a.replacing != null) "Could not replace the pages" else "Could not add the pages", "${file.name}: ${it.message ?: "no detail"}", true)
        }) {
            if (copyLimits.loadNow(file) && copyLimits.password(file).isEmpty()) { askOwnerPassword(file, "take pages from", false) { insertAsk = a; confirmInsert(wait) }; return@background }
            val before = t.doc.revision
            val out = a.replacing
            if (out != null) t.doc.replacePages(out, file, pages, copyLimits.passwordFor(file))
            else t.doc.insertPagesAt(file, pages, places, copyLimits.passwordFor(file))
            if (t.doc.revision != before) { t.cache.clear(); t.linkCache.clear() }
            t.selection = if (places.size == 1) (places[0] until places[0] + pages.size).toSet() else emptySet()
            message = if (out != null) Message("Replaced ${out.size} page${if (out.size == 1) "" else "s"}", "${pages.size} page${if (pages.size == 1) "" else "s"} from ${file.name} took their place. Undo with Ctrl+Z.", false)
            else if (places.size > 1) Message("Added ${pages.size} page${if (pages.size == 1) "" else "s"} ${places.size} times", "A copy goes after every ${insertEvery.trim()} pages. Undo with Ctrl+Z.", false) else null
            t.refresh()
            if (t.doc.revision != before) researchAfterEdit(t)
        }
    }

    /** Adds every page of another PDF after the last selected page (or at the end). */
    fun insertFromFile(file: File, wait: Boolean = false) {
        val t = active ?: return
        if (!file.isFile || !file.name.endsWith(".pdf", ignoreCase = true)) { message = Message("That is not a PDF", "${file.name} is not a PDF file, so its pages were not added.", false); return }
        if (sameFile(t.file, file)) { message = Message("That is this file", "Choose a different PDF to take pages from.", false); return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val at = (t.selection.maxOrNull() ?: (t.doc.view.pageCount - 1)) + 1
        background("Adding pages from ${file.name}", wait, onError = {
            if (it.message == WRONG_PASSWORD) askOwnerPassword(file, "take pages from", true) { insertFromFile(file, wait) }
            else message = Message("Could not add the pages", "${file.name} is damaged or protected by a password. (${it.message ?: "no detail"})", true)
        }) {
            if (copyLimits.loadNow(file) && copyLimits.password(file).isEmpty()) { askOwnerPassword(file, "take pages from", false) { insertFromFile(file, wait) }; return@background }
            val before = t.doc.revision
            val count = tools.pageCount(file)
            t.doc.insertPagesFrom(file, (0 until count).toList(), at, copyLimits.passwordFor(file))
            if (t.doc.revision != before) { t.cache.clear(); t.linkCache.clear() }
            t.selection = (at until at + count).toSet(); message = null; t.refresh()
            if (t.doc.revision != before) researchAfterEdit(t)
        }
    }

    /** The Ctrl+K command window. */
    var paletteOpen by mutableStateOf(false)
        private set
    fun openPalette() { paletteOpen = true }
    fun closePalette() { paletteOpen = false }

    // ---- Find in this document (F005): the results live in each tab, these act on the tab being shown ----
    class Hit(val page: Int, val match: TextMatch)
    val searchOpen: Boolean get() = active?.searchOpen ?: false
    val query: String get() = active?.query ?: ""
    val hits: List<Hit> get() = active?.hits ?: emptyList()
    val hitsByPage: Map<Int, List<Pair<Int, TextMatch>>> get() = active?.hitsByPage ?: emptyMap()
    val currentHit: Int get() = active?.currentHit ?: -1
    val searching: Boolean get() = active?.searching ?: false
    val searchNote: String? get() = active?.searchNote
    val searchFocusTick: Int get() = active?.searchFocusTick ?: 0

    /**
     * Makes room for [next] in the right-hand panel of [t]: the panel now shown runs its own close step (saving pen strokes, putting
     * the chosen signature down and so on). False when it refused, which today only happens while a redaction is running.
     */
    private fun makeRoomFor(t: DocTab, next: ToolPanel): Boolean {
        readingView = false // a tool that needs its panel ends the reading view
        if (t.panel == next) { t.panelHidden = false; return true }
        closeCurrentPanel(t)
        return t.panel == null
    }

    /** Runs the close step of whichever panel [t] shows (saving pen strokes, putting a chosen signature down...). */
    private fun closeCurrentPanel(t: DocTab) {
        when (t.panel) {
            ToolPanel.Find -> closeSearch()
            ToolPanel.Notes -> closeNotes()
            ToolPanel.Form -> closeForm()
            ToolPanel.Sign -> closeSign()
            ToolPanel.Redact -> closeRedact()
            ToolPanel.EditText -> closeEditText()
            ToolPanel.Picture -> closeAddPicture()
            ToolPanel.Details -> closeDetails()
            ToolPanel.Sanitise -> closeSanitise()
            ToolPanel.Flatten -> closeFlatten()
            ToolPanel.Marks -> closeMarks()
            ToolPanel.Size -> closeSize()
            ToolPanel.Links -> closeLinks()
            ToolPanel.Stamps -> closeStamps()
            ToolPanel.Erase -> closeErase()
            ToolPanel.Images -> closeImages()
            ToolPanel.FormBuild -> closeFormBuild()
            ToolPanel.ReadBox -> closeReadBox()
            ToolPanel.Compare -> closeCompare()
            ToolPanel.Attach -> closeAttach()
            ToolPanel.Summary -> closeSummary()
            ToolPanel.Measure -> closeMeasure()
            ToolPanel.Access -> closeAccess()
            ToolPanel.Speech -> closeSpeech()
            ToolPanel.Combine -> closeCombine()
            ToolPanel.Certify -> closeCert()
            null -> {}
        }
    }

    /**
     * Esc with a right-hand panel open: the first press puts down what is chosen (a notes tool, a signature to place, a picked picture),
     * the next closes the panel. False when no panel is open. A running redaction keeps its panel (see [closeRedact]).
     */
    fun escapePanel(): Boolean {
        if (readingView) { exitReadingView(); return true }
        val t = active ?: return false
        when (t.panel) {
            ToolPanel.Find -> closeSearch()
            ToolPanel.Notes -> if (t.noteTool != null) chooseTool(null) else closeNotes()
            ToolPanel.Form -> closeForm()
            ToolPanel.Sign -> if (t.signChosen != null) chooseSignature(null) else if (t.pictureSelected != null) selectPicture(null) else closeSign()
            ToolPanel.Redact -> closeRedact()
            ToolPanel.EditText -> if (t.pickedRun != null) pickRun(null) else closeEditText()
            ToolPanel.Picture -> if (t.pictureChosen != null) t.pictureChosen = null else if (t.cropKeep != null) cancelCrop() else if (t.pictureSelected != null) selectPicture(null) else closeAddPicture()
            ToolPanel.Details -> closeDetails()
            ToolPanel.Sanitise -> closeSanitise()
            ToolPanel.Flatten -> closeFlatten()
            ToolPanel.Marks -> closeMarks()
            ToolPanel.Size -> closeSize()
            ToolPanel.Links -> closeLinks()
            ToolPanel.Stamps -> if (t.stampChosen != null) t.stampChosen = null else if (t.pictureSelected != null) selectPicture(null) else closeStamps()
            ToolPanel.Erase -> closeErase()
            ToolPanel.Images -> if (t.imagePicked != null) pickImage(null) else closeImages()
            ToolPanel.ReadBox -> if (t.boxWords != null) { t.boxWords = null; t.boxRect = null } else closeReadBox()
            ToolPanel.Compare -> closeCompare()
            ToolPanel.Attach -> closeAttach()
            ToolPanel.Summary -> closeSummary()
            ToolPanel.Access -> closeAccess()
            ToolPanel.Speech -> if (t.speechSpeaking) stopSpeaking() else closeSpeech()
            ToolPanel.Measure -> if (t.measureDrag != null) { t.measureDrag = null; t.measureText = null; t.measureImage = null } else closeMeasure()
            ToolPanel.Combine -> closeCombine()
            ToolPanel.Certify -> closeCert()
            ToolPanel.FormBuild -> if (t.buildKind != null) chooseBuildKind(null) else if (t.buildPicked != null) pickBuildField(null) else closeFormBuild()
            null -> return false
        }
        return true
    }

    fun openSearch() { val t = active ?: return; if (!makeRoomFor(t, ToolPanel.Find)) return; t.searchOpen = true; t.searchFocusTick++ }
    fun closeSearch() { val t = active ?: return; t.searchOpen = false; t.searchToken.incrementAndGet(); t.searching = false }

    /** Typing: waits a quarter of a second after the last key so every letter does not start a new scan of the document. */
    fun typeQuery(q: String) {
        val t = active ?: return
        t.query = q
        val token = t.searchToken.incrementAndGet()
        if (q.isBlank()) { clearHits(t); return }
        t.searching = true
        Thread { Thread.sleep(250); if (t.searchToken.get() == token) runSearch(t, token, q, jump = true) }.apply { isDaemon = true; name = "leaf-search-wait" }.start()
    }

    private fun clearHits(t: DocTab) { t.hits = emptyList(); t.hitsByPage = emptyMap(); t.currentHit = -1; t.searchNote = null; t.searching = false }

    /** Scans the pages one by one on its own thread (PDFium still handles one request at a time), showing hits as they are found. */
    private fun runSearch(t: DocTab, token: Int, q: String, jump: Boolean) {
        val d = t.doc
        val startRevision = d.revision
        t.searching = true; t.searchNote = null
        if (jump) t.currentHit = -1
        val found = ArrayList<Hit>()
        var anyText = false
        var capped = false
        try {
            val view = d.view
            for (page in 0 until view.pageCount) {
                if (t.searchToken.get() != token || d.revision != startRevision) return
                val r = view.search(page, q)
                if (r.hasText) anyText = true
                for (m in r.matches) { if (found.size >= MAX_HITS) { capped = true; break }; found += Hit(page, m) }
                if (r.matches.isNotEmpty() && (found.size <= 3 || page % 10 == 0)) publish(t, token, found)
                if (capped) break
            }
            if (t.searchToken.get() != token) return
            publish(t, token, found)
            t.searchNote = when {
                !anyText -> "This PDF has no text Leaf can search. It may be a scan. Use Scan to text on the Home screen to make a copy you can search."
                found.isEmpty() -> "No matches for \"$q\"."
                capped -> "Showing the first $MAX_HITS matches. Type more of the word to narrow it down."
                else -> null
            }
        } catch (e: Exception) {
            // The document was closed or replaced while scanning: whoever did that starts a new search if one is needed.
        } finally {
            if (t.searchToken.get() == token) t.searching = false
        }
    }

    private fun publish(t: DocTab, token: Int, found: List<Hit>) {
        if (t.searchToken.get() != token) return
        val list = found.toList()
        t.hits = list
        t.hitsByPage = list.mapIndexed { i, h -> Triple(h.page, i, h.match) }.groupBy({ it.first }, { it.second to it.third })
        if (list.isEmpty()) t.currentHit = -1
        else if (t.currentHit < 0) select(t, 0)
        else t.currentHit = t.currentHit.coerceAtMost(list.size - 1)
    }

    private fun select(t: DocTab, i: Int) {
        val h = t.hits.getOrNull(i) ?: return
        t.currentHit = i
        t.scrollFraction = h.match.rects.firstOrNull()?.top ?: 0f
        t.scrollRequest = h.page
    }
    fun selectHit(i: Int) { active?.let { select(it, i) } }
    fun nextHit() { val t = active ?: return; if (t.hits.isNotEmpty()) select(t, (t.currentHit + 1) % t.hits.size) }
    fun previousHit() { val t = active ?: return; if (t.hits.isNotEmpty()) select(t, (t.currentHit - 1 + t.hits.size) % t.hits.size) }

    /** After an edit or undo the pages may have changed, so scan again (keeping the chosen hit's place where possible). */
    private fun researchAfterEdit(t: DocTab) {
        if (!t.searchOpen || t.query.isBlank()) return
        val token = t.searchToken.incrementAndGet()
        t.searching = true // set here, not on the new thread, so a caller never sees a gap between the edit and the new scan
        Thread { runSearch(t, token, t.query, jump = false) }.apply { isDaemon = true; name = "leaf-search" }.start()
    }

    /** Files dropped on the window. One PDF opens (through [open], so unsaved edits still get the discard prompt); anything else gets a plain message. */
    fun openDropped(files: List<File>) {
        if (mergeOpen) { addMergeFiles(files); return }
        if (printOpen) { message = Message("Printing works on the open file", "Leaf prints the file that is open. Close Print and open the file you want first.", false); return }
        if (batchOpen) { addBatchFiles(files); return }
        if (protectOpen) { if (files.size > 1) message = Message("Drop one PDF at a time", "Protect works on one PDF at a time. Drop just the one you want.", false) else files.firstOrNull()?.let { setProtectSource(it) }; return }
        if (convertOpen) {
            if (convertMode == 1) addPictures(files)
            else if (files.size > 1) message = Message("Drop one PDF at a time", "Convert works on one PDF at a time. Drop just the one you want.", false)
            else files.firstOrNull()?.let { setConvertSource(it) }
            return
        }
        if (ocrOpen) { if (files.size > 1) message = Message("Drop one PDF at a time", "Scan to text works on one PDF. Drop just the one you want to read.", false) else files.firstOrNull()?.let { setOcrSource(it) }; return }
        if (compressOpen) { if (files.size > 1) message = Message("Drop one PDF at a time", "Compress works on one PDF. Drop just the one you want to shrink.", false) else files.firstOrNull()?.let { setCompressSource(it) }; return }
        if (splitOpen) { if (files.size > 1) message = Message("Drop one PDF at a time", "Split works on one PDF. Drop just the one you want to split.", false) else files.firstOrNull()?.let { setSplitSource(it) }; return }
        when {
            files.isEmpty() -> return
            files.size > 1 -> message = Message("Drop one PDF at a time", "You dropped ${files.size} files. Leaf opens one PDF at a time, so drop just the one you want to read.", false)
            !files[0].isFile || (!files[0].name.endsWith(".pdf", ignoreCase = true) && !convertibleForOpening(files[0])) ->
                message = Message("That is not a PDF", "${files[0].name} is not a PDF file or a kind Leaf can turn into one, so Leaf did not open it.", false)
            else -> open(files[0])
        }
    }

    /** Opens a file from the Home list; a file that was moved or deleted gets a plain message and leaves the list. */
    fun openRecent(entry: RecentFiles.Entry) {
        val f = File(entry.path)
        if (f.isFile) { open(f); return }
        recent?.let { it.remove(entry.path); recentList = it.list() }
        message = Message("Leaf cannot find this file", "${f.name} was moved, renamed or deleted, so it was taken off the recent list.", true)
    }

    /**
     * Saves a small picture of page 1 for the Home screen. It waits a moment so the page the user is waiting for is drawn first
     * (PDFium handles one request at a time), and skips work when a picture for this exact file version already exists.
     */
    private fun saveThumbnailLater(file: File, d: PdfDocument) {
        val r = recent ?: return
        Thread {
            try {
                val target = r.thumbnailFile(file)
                if (target.isFile) return@Thread
                Thread.sleep(1500)
                if (tabs.none { it.doc === d } || d.revision != 0) return@Thread
                val png = d.view.render(0, 300).toPng()
                if (d.revision != 0) return@Thread
                target.parentFile.mkdirs()
                val tmp = File(target.path + ".tmp")
                tmp.writeBytes(png)
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                r.tidyThumbnails()
            } catch (_: Exception) { /* the document was closed or edited meanwhile: Home just shows its placeholder */ }
        }.apply { isDaemon = true; name = "leaf-thumbnail" }.start()
    }

    /** Settings > Privacy: empties the recent list and deletes the page pictures. */
    fun clearRecent() { recent?.let { it.clear(); recentList = it.list() } }

    fun thumbnailFor(entry: RecentFiles.Entry): File? = recent?.thumbnailFile(File(entry.path))?.takeIf { it.isFile }

    private fun guarded(what: String, label: String, soft: Boolean = false, tab: DocTab? = null, settled: Boolean = false, f: (DocTab) -> Unit) {
        val t = tab ?: active ?: return
        if (signedGate(t) { guarded(what, label, soft, t, settled, f) }) return
        if (!settled && hasLiveText(t)) { settleDraft(t, keep = true) { javax.swing.SwingUtilities.invokeLater { guarded(what, label, soft, t, settled = true, f = f) } }; return }
        // Pen strokes still waiting are written first, so this edit (a turn, an Undo, a Save) sees them and does not leave them behind.
        if (t.inkBuffer.isNotEmpty()) { flushInk(t) { guarded(what, label, soft, t, settled, f) }; return }
        val d = t.doc
        background(label, onError = {
            t.pendingNotes.clear(); t.formPending.clear(); t.softFrom = -1
            val file = t.file
            if (it.message == leaf.pdf.EDIT_LIMITED && file != null) askToUnlock(t, file, false) { guarded(what, label, soft, t, settled, f) }
            else message = Message("Could not $what", it.message ?: "Unknown problem", true)
        }) {
            val before = d.revision
            t.softFrom = if (soft) before else -1
            f(t)
            if (d.revision != before) { t.cache.clear(); t.linkCache.clear(); t.imageSpots.clear(); t.imagePicked = null; t.imageWords = null }
            message = null; t.refresh()
            if (d.revision != before) researchAfterEdit(t)
        }
    }

    // ---- Edit text (F019) ----
    val editTextOpen: Boolean get() = active?.editTextOpen ?: false
    /** Set by the Home card when no file is open yet: the panel opens as soon as the chosen file is open. */
    var editAfterOpen = false

    /**
     * Turns Edit text on for the shown file. It starts "on the page": the side panel is folded away and the words are changed in a small box
     * under the line, so the page gets the room. A second call (the button, the palette) shows the panel; [cycleEditText] is the button's three
     * clicks. With no file open, [editAfterOpen] is set and the caller asks for a file; returns false when a file must be chosen first.
     */
    fun openEditText(): Boolean {
        loadSpellLanguages()
        val t = active ?: run { editAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        val already = t.panel == ToolPanel.EditText
        if (!makeRoomFor(t, ToolPanel.EditText)) return true
        t.editTextOpen = true
        if (!already) { t.panelHidden = true; t.pickedRun = null; t.editCheck = null; t.editCheckFor = null; t.editNote = null }
        return true
    }

    /** The toolbar button: first click edits on the page, the second brings the panel (live result and the explanations), the third turns it off. */
    /** Set while middle-button autoscroll runs in the reader: Esc calls it to stop (see ReaderScroll.kt). Not saved. */
    var stopAutoScroll: (() -> Unit)? = null

    fun cycleEditText() {
        val t = active
        // The T button is on and off, like the other tools: a second click goes back to plain reading. The panel that explains
        // each change is the strip on the right of the page (or the palette).
        if (t == null || t.panel != ToolPanel.EditText) openEditText() else closeEditText()
    }

    /** Which of the three the button is in now, for its tooltip and the screen reader. */
    val editTextStage: EditTextStage get() {
        val t = active
        return when { t == null || t.panel != ToolPanel.EditText -> EditTextStage.Off; t.panelHidden -> EditTextStage.OnPage; else -> EditTextStage.Panel }
    }
    fun closeEditText() {
        val t = active
        if (t != null) {
            keepLiveText(t) // closing the panel keeps what the page shows; Cancel or Esc is the way to take it back
            t.editTextOpen = false; t.pickedRun = null; t.editCheck = null; t.editNote = null; t.editToken.incrementAndGet()
        }
        editAfterOpen = false
    }

    /** Reads the lines of text of [page] for the page layer; the cache is dropped whenever the document changed. */
    suspend fun loadRuns(tab: DocTab, page: Int) {
        val rev = tab.doc.revision
        if (tab.runsRevision != rev) { tab.textRuns.clear(); tab.runsRevision = rev }
        if (page in tab.textRuns) return
        val runs = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.view.textRuns(page) } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        if (tab.doc.revision == rev) tab.textRuns[page] = runs
    }

    /**
     * Picks a line (or lets go with null). The text box starts with the line's words. Picking another line keeps the live preview of the
     * one before; letting go (Cancel, Esc) takes it away.
     */
    fun pickRun(run: leaf.pdf.TextRun?) {
        val t = active ?: return
        val was = t.pickedRun
        val typed = t.editedText // the words in the box now, before the box is given the new line's words
        t.editToken.incrementAndGet()
        t.pickedRun = run; t.editedText = run?.text ?: ""; t.editCheck = null; t.editCheckFor = null; t.editNote = null
        if (run != null && run.editable) t.editFocusTick++
        if (!hasLiveText(t, was, typed)) return
        if (run == null) settleDraft(t, keep = false, was, typed)
        else settleDraft(t, keep = true, was, typed) { kept ->
            // The preview may have changed the numbering of the lines: find the picked one again by its words and place.
            if (kept) t.pickedRun = runBackIn(t, run)
        }
    }

    /** The line that was edited, as it is now with the kept words: on the same line of the page (the width may have changed, so only the height is compared). */
    private fun lineAfterKeep(t: DocTab, run: leaf.pdf.TextRun, typed: String): leaf.pdf.TextRun? = try {
        t.doc.view.textRuns(run.page)
            .filter { it.text == typed && it.rect.top < run.rect.bottom && it.rect.bottom > run.rect.top }
            .minByOrNull { Math.abs((it.rect.top + it.rect.bottom) / 2f - (run.rect.top + run.rect.bottom) / 2f) }
    } catch (e: Exception) { null }

    /** The picked line as it is in the document now, or null when it cannot be found (then nothing is picked, never a wrong line). */
    private fun runBackIn(t: DocTab, run: leaf.pdf.TextRun): leaf.pdf.TextRun? = try {
        t.doc.view.textRuns(run.page).firstOrNull { it.text == run.text && Math.abs(it.rect.left - run.rect.left) < 0.002f && Math.abs(it.rect.top - run.rect.top) < 0.002f }
    } catch (e: Exception) { null }

    /** How long Leaf waits after the last key before it shows the change on the page. */
    private val draftWaitMs = 150L

    /**
     * Typing in the panel: after a short pause the page shows the new words (a live preview, always made from the version before the
     * first keystroke, so each preview replaces the last and Undo takes back all of them at once). The same step finds out how the change
     * can be made. A change that needs the line drawn again is not shown until the user agrees with the button.
     */
    // ---- Spell check while editing (F026): words not in the chosen dictionary are listed under the box; nothing is changed for you ----
    var spellOn by mutableStateOf(true)
    var spellLanguage by mutableStateOf("en_GB")
    var spellLanguages by mutableStateOf<List<leaf.pdf.SpellLanguage>?>(null)
    /** The unknown words found in [spellFor], the text last checked. */
    var spellWords by mutableStateOf<List<String>>(emptyList())
    var spellFor by mutableStateOf<String?>(null)
    var spellError by mutableStateOf<String?>(null)
    private val spellGeneration = java.util.concurrent.atomic.AtomicInteger()
    fun loadSpellLanguages() {
        if (spellLanguages != null) return
        Thread {
            val l = runCatching { tools.spellLanguages() }.getOrDefault(emptyList())
            javax.swing.SwingUtilities.invokeLater { spellLanguages = l; if (l.isNotEmpty() && l.none { it.code == spellLanguage }) spellLanguage = l.first().code }
        }.also { it.isDaemon = true }.start()
    }
    fun chooseSpellLanguage(code: String) { spellLanguage = code; active?.editedText?.let { checkSpelling(it) } }
    fun toggleSpell(on: Boolean) { spellOn = on; if (!on) { spellWords = emptyList(); spellFor = null } else active?.editedText?.let { checkSpelling(it) } }
    /** Checks [text] in the background; only the newest answer is kept. */
    fun checkSpelling(text: String, wait: Boolean = false) {
        if (!spellOn || spellLanguages.isNullOrEmpty()) return
        val gen = spellGeneration.incrementAndGet(); val lang = spellLanguage
        val th = Thread {
            val r = runCatching { tools.misspelledWords(text, lang) }
            javax.swing.SwingUtilities.invokeLater {
                if (gen == spellGeneration.get()) { r.onSuccess { spellWords = it; spellFor = text; spellError = null }; r.onFailure { spellWords = emptyList(); spellFor = null; spellError = it.message } }
            }
        }.also { it.isDaemon = true; it.start() }
        if (wait) { th.join(); javax.swing.SwingUtilities.invokeAndWait { } }
    }

    fun typeEditedText(text: String) {
        val t = active ?: return
        val run = t.pickedRun ?: return
        t.editedText = text; t.editNote = null
        checkSpelling(text)
        val token = t.editToken.incrementAndGet()
        if (!run.editable) return
        if (text == run.text) { t.editCheck = null; t.editCheckFor = null; settleDraft(t, keep = false, run, text); return }
        Thread {
            Thread.sleep(draftWaitMs)
            if (t.editToken.get() != token) return@Thread
            t.draftWant.set(DraftRequest(run.page, run.id, text, token))
            worker.execute { runDraft(t) }
        }.apply { isDaemon = true; name = "leaf-edit-preview" }.start()
    }

    /** On the worker: shows the newest requested preview, if there is one. */
    private fun runDraft(t: DocTab) {
        val req = t.draftWant.getAndSet(null) ?: return
        try {
            val before = t.doc.revision
            t.softFrom = before // the last picture stays up until the new one is ready, so the page does not blink
            val chk = t.doc.draftText(req.page, req.id, req.text, false)
            if (t.doc.revision != before) { t.cache.clear(); t.linkCache.clear() }
            t.draftOn = t.doc.hasDraft; t.draftShows = if (t.doc.hasDraft) req.text else null
            if (t.editToken.get() == req.token) { t.editCheck = chk; t.editCheckFor = req.text }
            t.refresh()
        } catch (e: Exception) {
            t.draftOn = t.doc.hasDraft; t.draftShows = null
            message = Message("Could not show the change", e.message ?: "Unknown problem", true)
        }
    }

    /** True while there is a live preview showing, waiting, or typed but not shown yet. */
    private fun hasLiveText(t: DocTab, run: leaf.pdf.TextRun? = t.pickedRun, typed: String = t.editedText): Boolean =
        t.draftOn || t.draftWant.get() != null || (run != null && run.editable && typed != run.text && t.draftShows != typed && t.editCheckFor != typed)

    /**
     * Ends the live preview, in order after the previews already waiting: [keep] makes the last one a normal change (one Undo step; any
     * words typed but not shown yet are shown first), otherwise the page goes back to how it was. [then] gets whether a change was kept.
     */
    private fun settleDraft(t: DocTab, keep: Boolean, run: leaf.pdf.TextRun? = t.pickedRun, typed: String = t.editedText, then: ((Boolean) -> Unit)? = null) {
        if (keep) {
            if (run != null && run.editable && typed != run.text && t.draftShows != typed) t.draftWant.set(DraftRequest(run.page, run.id, typed, t.editToken.get()))
        } else t.draftWant.set(null)
        // Always goes to the worker, even when nothing seems to be showing: a preview may be in the middle of being made (its request is
        // already taken and it is not "on" yet), and the worker is the one place that can tell. With nothing to end it does nothing.
        worker.execute {
            try {
                val before = t.doc.revision
                if (keep) runDraft(t)
                val kept = keep && t.doc.hasDraft
                if (keep) t.doc.commitDraft() else t.doc.cancelDraft()
                t.draftOn = false; t.draftShows = null
                if (t.doc.revision != before) { t.cache.clear(); t.linkCache.clear() }
                // Still on the same line after a kept preview (Save, another edit, leaving the tab): the numbering of lines may have changed and
                // the line now says the kept words, so it is found again; if it cannot be found nothing stays picked, never a wrong line.
                if (kept && run != null && t.pickedRun === run) {
                    t.pickedRun = lineAfterKeep(t, run, typed)
                    t.editCheck = null; t.editCheckFor = null
                    if (t.pickedRun == null) t.editedText = ""
                }
                t.refresh()
                if (kept) researchAfterEdit(t)
                then?.invoke(kept)
            } catch (e: Exception) {
                t.draftOn = t.doc.hasDraft
                message = Message("Could not finish the change", e.message ?: "Unknown problem", true)
            }
        }
    }

    private fun keepLiveText(t: DocTab) { if (hasLiveText(t)) settleDraft(t, keep = true) }

    /** Undo while the preview shows: the page goes back, the box shows the line's words again. */
    private fun cancelLiveText(t: DocTab) {
        val run = t.pickedRun
        t.editToken.incrementAndGet()
        if (run != null) t.editedText = run.text
        t.editCheck = null; t.editCheckFor = null; t.editNote = null
        settleDraft(t, keep = false, run)
    }

    /** True when the panel's button may be pressed: the text differs, Leaf found a way for these very words, and nothing else is running. */
    val canApplyTextEdit: Boolean get() {
        val t = active ?: return false
        val run = t.pickedRun ?: return false
        val c = t.editCheck ?: return false
        return busy == null && run.editable && t.editedText != run.text && t.editCheckFor == t.editedText && c.kind != leaf.pdf.TextEditKind.Impossible
    }

    /**
     * The button. A change in the line's own font is already on the page as a preview, so this keeps it (one undoable step). A redraw only
     * happens because the user pressed the button that says so.
     */
    fun applyTextEdit() {
        val t = active ?: return
        if (!canApplyTextEdit) return
        val run = t.pickedRun ?: return
        val text = t.editedText
        val chk = t.editCheck ?: return
        val redraw = chk.kind == leaf.pdf.TextEditKind.Redraw
        t.editToken.incrementAndGet()
        t.pickedRun = null; t.editCheck = null; t.editCheckFor = null
        if (!redraw) {
            settleDraft(t, keep = true, run, text) { kept -> t.editNote = if (kept) "Line changed. Undo with Ctrl+Z." else "Leaf could not make that change." }
            return
        }
        t.draftWant.set(null)
        guarded("change the text", "Changing the text") {
            it.doc.editText(run.page, run.id, text, redraw)
            it.editNote = "Line drawn again in ${chk.replacementFont}. Undo with Ctrl+Z."
        }
    }

    // ---- Document details (F028) ----
    val detailsOpen: Boolean get() = active?.detailsOpen ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var detailsAfterOpen = false

    /** Opens the Document details panel for the shown file; with no file open, [detailsAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openDetails(): Boolean {
        val t = active ?: run { detailsAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Details)) return true
        t.detailsOpen = true; t.detailsNote = null; t.detailsTyped = false
        return true
    }
    fun closeDetails() { val t = active; if (t != null) { t.detailsOpen = false; t.detailsTyped = false; t.detailsNote = null }; detailsAfterOpen = false }

    /** Reads the details of [tab] again (after every edit). Typed-in boxes are kept while [DocTab.detailsTyped]. */
    suspend fun loadDetails(tab: DocTab) {
        try {
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.properties() }
            tab.details = p; tab.detailsError = null
            if (!tab.detailsTyped) { tab.detailTitle = p.title; tab.detailAuthor = p.author; tab.detailSubject = p.subject; tab.detailKeywords = p.keywords }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            tab.detailsError = "Leaf could not read the details of this PDF."
        }
    }

    /** True when a box in the Document details panel differs from what the file says. */
    fun detailsChanged(t: DocTab): Boolean {
        val p = t.details ?: return false
        return t.detailTitle != p.title || t.detailAuthor != p.author || t.detailSubject != p.subject || t.detailKeywords != p.keywords
    }

    fun applyDetails() {
        val t = active ?: return
        if (!detailsChanged(t)) return
        val title = t.detailTitle; val author = t.detailAuthor; val subject = t.detailSubject; val keywords = t.detailKeywords
        guarded("change the details", "Changing the details", tab = t) {
            val note = it.doc.setProperties(title, author, subject, keywords)
            it.detailsTyped = false
            it.detailsNote = note ?: "Details changed. Undo with Ctrl+Z, or use Save to keep them in the file."
        }
    }

    // ---- Remove hidden details (F066) ----
    val sanitiseOpen: Boolean get() = active?.sanitiseOpen ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var sanitiseAfterOpen = false

    /** Opens the Remove hidden details panel for the shown file; with no file open, [sanitiseAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openSanitise(): Boolean {
        val t = active ?: run { sanitiseAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Sanitise)) return true
        t.sanitiseOpen = true; t.sanitiseResult = null
        return true
    }
    fun closeSanitise() { val t = active; if (t != null) { t.sanitiseOpen = false; t.sanitiseResult = null }; sanitiseAfterOpen = false }

    /** Looks for hidden details in [tab] again (after every edit). */
    suspend fun loadSanitise(tab: DocTab) {
        try {
            tab.sanitiseFound = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.sanitiseSurvey() }
            tab.sanitiseError = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            tab.sanitiseError = "Leaf could not look through this PDF for hidden details."
        }
    }

    fun toggleSanitise(item: leaf.pdf.SanitiseItem, on: Boolean) { val t = active ?: return; t.sanitiseChosen = if (on) t.sanitiseChosen + item else t.sanitiseChosen - item }

    /** The kinds that are ticked and also present in the file: what a press of the button would remove. */
    fun sanitiseWillRemove(t: DocTab): Set<leaf.pdf.SanitiseItem> { val f = t.sanitiseFound ?: return emptySet(); return t.sanitiseChosen.filter { f.count(it) > 0 }.toSet() }

    fun applySanitise() {
        val t = active ?: return
        val items = sanitiseWillRemove(t)
        if (items.isEmpty()) return
        guarded("remove the hidden details", "Removing hidden details", tab = t) { it.sanitiseResult = it.doc.sanitise(items) }
    }

    // ---- Make part of the page / flatten (F018) ----
    val flattenOpen: Boolean get() = active?.flattenOpen ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var flattenAfterOpen = false

    /** Opens the Make part of the page panel for the shown file; with no file open, [flattenAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openFlatten(notes: Boolean = true, forms: Boolean = true): Boolean {
        val t = active ?: run { flattenAfterOpen = true; return false }
        t.flattenNotes = notes; t.flattenForms = forms // from the Notes panel only notes are ticked, from the form panel only the answers
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Flatten)) return true
        t.flattenOpen = true; t.flattenResult = null
        return true
    }
    fun closeFlatten() { val t = active; if (t != null) { t.flattenOpen = false; t.flattenResult = null }; flattenAfterOpen = false }

    /** Counts the notes and form fields of [tab] again (after every edit). */
    suspend fun loadFlatten(tab: DocTab) {
        try {
            tab.flattenFound = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.flattenSurvey() }
            tab.flattenError = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            tab.flattenError = "Leaf could not look through this PDF for notes and form fields."
        }
    }

    /** Whether a press of the button would do something: a ticked kind that is present. */
    fun flattenCanRun(t: DocTab): Boolean { val f = t.flattenFound ?: return false; return (t.flattenNotes && f.notes > 0) || (t.flattenForms && f.formFields > 0) }

    fun applyFlatten() {
        val t = active ?: return
        if (!flattenCanRun(t)) return
        val notes = t.flattenNotes; val forms = t.flattenForms
        guarded("make the notes and answers part of the page", "Making notes and answers part of the page", tab = t) { it.flattenResult = it.doc.flatten(notes, forms) }
    }

    // ---- Watermark, header and footer, page numbers (F024) ----
    val marksOpen: Boolean get() = active?.marksOpen ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var marksAfterOpen = false

    /** Opens the Watermark, header and footer panel for the shown file; with no file open, [marksAfterOpen] is set and the caller asks for a file. [part]: 0 watermark, 1 header and footer, 2 page numbers. Returns false when a file must be chosen first. */
    fun openMarks(part: Int? = null): Boolean {
        val t = active ?: run { marksAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Marks)) return true
        t.marksOpen = true; t.marksNote = null
        if (part != null) t.marks.part = part
        return true
    }
    fun closeMarks() { val t = active; if (t != null) { t.marksOpen = false; t.marksNote = null }; marksAfterOpen = false }

    /** Looks for the marks Leaf added to [tab] again (after every edit). */
    suspend fun loadMarks(tab: DocTab) {
        try { tab.marksFound = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.pageMarks() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { tab.marksFound = null }
    }

    /** The pages a panel's "Which pages" choice stands for (zero-based): 0 all, 1 odd, 2 even, 3 the pages typed in [text]; or a plain-words problem. */
    fun pageChoice(t: DocTab, mode: Int, text: String): leaf.pdf.RangeResult {
        val n = t.doc.view.pageCount
        return when (mode) {
            1 -> leaf.pdf.RangeResult.Pages((0 until n step 2).toList())
            2 -> leaf.pdf.RangeResult.Pages((1 until n step 2).toList())
            3 -> if (text.isBlank()) leaf.pdf.RangeResult.Problem("Type the pages, for example 2-5, 8.") else leaf.pdf.parsePageRange(text, n)
            else -> leaf.pdf.RangeResult.Pages((0 until n).toList())
        }
    }
    fun marksPages(t: DocTab): leaf.pdf.RangeResult = pageChoice(t, t.marks.rangeMode, t.marks.rangeText)

    private fun applyMark(what: String, label: String, done: (Int) -> String, run: (DocTab, List<Int>) -> Unit) {
        val t = active ?: return
        val pages = (marksPages(t) as? leaf.pdf.RangeResult.Pages)?.pages ?: return
        if (pages.isEmpty()) return
        guarded(what, label, tab = t) { run(it, pages); it.marksNote = done(pages.size) + " Undo with Ctrl+Z, or use Save to keep it in the file." }
    }
    private fun pagesWord(n: Int) = if (n == 1) "1 page" else "$n pages"
    fun addWatermark() { val t = active ?: return; val spec = t.marks.watermark; applyMark("add the watermark", "Adding the watermark", { "Watermark added to ${pagesWord(it)}." }) { tab, p -> tab.doc.addWatermark(spec, p) } }
    fun addHeaderFooter() { val t = active ?: return; val spec = t.marks.headerFooter; applyMark("add the header and footer", "Adding the header and footer", { "Header and footer added to ${pagesWord(it)}." }) { tab, p -> tab.doc.addHeaderFooter(spec, p) } }
    fun addNumbers() { val t = active ?: return; val spec = t.marks.numbers ?: return; applyMark("add the page numbers", "Adding page numbers", { "Page numbers added to ${pagesWord(it)}." }) { tab, p -> tab.doc.addPageNumbers(spec, p) } }
    fun addBates() { val t = active ?: return; val spec = t.marks.bates ?: return; applyMark("add the Bates numbers", "Adding Bates numbers", { "Bates numbers ${spec.label(0)} onwards added to ${pagesWord(it)}." }) { tab, p -> tab.doc.addBatesNumbers(spec, p) } }
    fun changeColours() { val t = active ?: return; val ch = leaf.pdf.ColourChange.entries[t.marks.colourChoice]; applyMark("change the colours", "Changing the colours", { "Colours changed (${ch.label.lowercase()}) on ${pagesWord(it)}." }) { tab, p -> tab.doc.changeColours(ch, p) } }
    fun removeMarks(kinds: Set<leaf.pdf.PageMarkKind>) {
        val t = active ?: return
        guarded("take the marks off", "Taking the marks off", tab = t) { val n = it.doc.removePageMarks(kinds); it.marksNote = (if (n == 1) "1 mark taken off." else "$n marks taken off.") + " Undo with Ctrl+Z, or use Save to keep it in the file." }
    }

    // ---- Read aloud (F007) ----
    val speechOpen: Boolean get() = active?.speechOpen ?: false
    var speechAfterOpen = false
    fun openSpeech(): Boolean {
        val t = active ?: run { speechAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Speech)) return true
        t.speechOpen = true; t.speechNote = null; t.speechError = null
        loadVoices(t)
        return true
    }
    /** Stops any reading and puts the panel away. */
    fun closeSpeech() { val t = active; if (t != null) { stopSpeakingOf(t); t.speechOpen = false; t.speechNote = null; t.speechError = null }; speechAfterOpen = false }
    private fun loadVoices(t: DocTab) {
        if (t.speechVoices != null) return
        Thread {
            val v = runCatching { speech.voices() }.getOrDefault(emptyList())
            javax.swing.SwingUtilities.invokeLater { t.speechVoices = v; if (t.speechVoice == null || t.speechVoice !in v) t.speechVoice = v.firstOrNull() }
        }.also { it.isDaemon = true }.start()
    }
    fun chooseVoice(name: String) { active?.speechVoice = name }
    fun chooseSpeed(i: Int) { active?.speechSpeed = i }
    fun stopSpeaking() { active?.let { stopSpeakingOf(it) } }
    private fun stopSpeakingOf(t: DocTab) { val h = t.speechHandle; t.speechHandle = null; t.speechSpeaking = false; t.speechWhat = null; h?.stop() }

    /** Reads page [from] (zero-based) aloud, and with [toEnd] the pages after it too, up to about 60,000 letters. Works out the words off the UI thread. */
    fun readAloud(from: Int, toEnd: Boolean, wait: Boolean = false) {
        val t = active ?: return
        t.speechNote = null; t.speechError = null
        stopSpeakingOf(t)
        val rate = when (t.speechSpeed) { 0 -> -3; 2 -> 3; else -> 0 }; val voice = t.speechVoice
        t.speechSpeaking = true; t.speechWhat = if (toEnd) "from page ${from + 1}" else "page ${from + 1}"
        background("Getting the words to read", wait, onError = { t.speechSpeaking = false; t.speechWhat = null; t.speechError = it.message ?: "Leaf could not get the words of this page." }) {
            val view = t.doc.view; val sb = StringBuilder(); var last = from; var capped = false
            val end = if (toEnd) view.pageCount - 1 else from
            for (p in from..end) {
                val txt = pageSpeechText(view.chars(p))
                if (sb.length + txt.length > 60_000 && sb.isNotEmpty()) { capped = true; break }
                if (txt.isNotBlank()) sb.append(txt).append("\n\n"); last = p
            }
            if (sb.isBlank()) { t.speechSpeaking = false; t.speechWhat = null; t.speechError = "This page has no real words to read. If it is a scan, use Make scans searchable (OCR) first."; return@background }
            if (capped) t.speechNote = "That is a lot of text, so Leaf is reading pages ${from + 1} to ${last + 1}. Start again from page ${last + 2} for the rest."
            t.speechHandle = speech.speak(sb.toString(), voice, rate) { why ->
                javax.swing.SwingUtilities.invokeLater { t.speechSpeaking = false; t.speechWhat = null; t.speechHandle = null; if (why != null) t.speechError = why }
            }
        }
    }
    private fun pageSpeechText(ch: leaf.pdf.PageChars): String {
        val sb = StringBuilder(); var lastLine = Int.MIN_VALUE
        for (i in 0 until ch.count) {
            val code = ch.codes[i]
            if (Character.isWhitespace(code)) { if (sb.isNotEmpty() && sb.last() != ' ' && sb.last() != '\n') sb.append(' '); continue }
            if (ch.lines[i] != lastLine && lastLine != Int.MIN_VALUE && sb.isNotEmpty() && sb.last() != ' ' && sb.last() != '\n') sb.append(' ')
            lastLine = ch.lines[i]; sb.appendCodePoint(code)
        }
        return sb.toString().trim()
    }

    // ---- Accessibility check (F072) ----
    val accessOpen: Boolean get() = active?.accessOpen ?: false
    var accessAfterOpen = false
    fun openAccess(): Boolean {
        val t = active ?: run { accessAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Access)) return true
        t.accessOpen = true; t.accessNote = null; t.accessError = null
        loadAccess(t)
        return true
    }
    fun closeAccess() { val t = active; if (t != null) { t.accessOpen = false; t.accessNote = null; t.accessError = null; t.accessResults = null; t.tagList = null; t.tagChosen = null; t.tableMarking = false; t.tableArea = null; t.tableGrid = null }; accessAfterOpen = false }
    /** Runs the checks off the UI thread. */
    fun loadAccess(t: DocTab, wait: Boolean = false) {
        t.accessResults = null; t.accessError = null
        val th = Thread {
            val r = runCatching { t.doc.checkAccessibility() }
            javax.swing.SwingUtilities.invokeLater {
                r.onSuccess { t.accessResults = it }
                r.onFailure { t.accessError = "Leaf could not check this file. It may be damaged." }
            }
        }.also { it.isDaemon = true; it.start() }
        if (wait) { th.join(); javax.swing.SwingUtilities.invokeAndWait { } }
    }
    // ---- Tags (F072) ----
    /** True while a drag on a page marks a table. */
    val tableMarking: Boolean get() = active?.let { it.accessOpen && !it.panelHidden && it.accessTab == 1 && it.tableMarking } ?: false
    fun showTags(tab: DocTab? = active) { val t = tab ?: return; t.accessTab = 1; loadTags(t) }
    fun showChecks(tab: DocTab? = active) { val t = tab ?: return; t.accessTab = 0; t.tableMarking = false; loadAccess(t) }
    /** Reads the tags off the UI thread. */
    fun loadTags(t: DocTab, wait: Boolean = false) {
        val th = Thread {
            val r = runCatching { t.doc.tags() }
            javax.swing.SwingUtilities.invokeLater {
                r.onSuccess { l -> t.tagList = l; if (t.tagChosen != null && l.none { it.id == t.tagChosen }) t.tagChosen = null; syncChosen(t) }
                r.onFailure { t.accessError = "Leaf could not read the tags of this file." }
            }
        }.also { it.isDaemon = true; it.start() }
        if (wait) { th.join(); javax.swing.SwingUtilities.invokeAndWait { } }
    }
    private fun syncChosen(t: DocTab) { val n = t.tagList?.firstOrNull { it.id == t.tagChosen }; t.tagAlt = n?.alt ?: ""; t.tagLang = n?.language ?: "" }
    /** Chooses a tag: it is outlined on its page, which is brought into view. */
    fun chooseTag(id: String?) {
        val t = active ?: return
        t.tagChosen = id; syncChosen(t)
        val n = t.tagList?.firstOrNull { it.id == id } ?: return
        val p = n.page ?: return
        goToPage(p); t.scrollFraction = (n.bounds?.top ?: 0f)
    }
    /** From a check: show the tag it points at. */
    fun showTag(id: String) { val t = active ?: return; t.accessTab = 1; t.tagChosen = id; val th = Thread { val l = runCatching { t.doc.tags() }.getOrNull(); javax.swing.SwingUtilities.invokeLater { if (l != null) { t.tagList = l; chooseTag(id) } } }; th.isDaemon = true; th.start() }
    /** F072: tags the file (one undo step), then shows the list of tags. */
    fun autoTag(wait: Boolean = false) {
        val t = active ?: return; t.accessNote = null; t.accessError = null
        guarded("tag the file", "Adding tags (finding headings, paragraphs, lists and pictures)", tab = t) {
            try {
                val n = it.doc.autoTag(it.accessLanguage.trim().ifEmpty { "en" })
                it.accessNote = "Leaf tagged $n parts. Look through the list: give each picture a description, mark tables, and fix anything Leaf guessed wrong. Undo with Ctrl+Z takes the tags away."
                it.accessTab = 1; it.tagChosen = null; loadTags(it, wait); loadAccess(it, wait)
            } catch (e: IllegalArgumentException) { it.accessError = e.message }
        }
    }
    /** One change to the tags; the list and the checks are read again afterwards. */
    fun editTag(edit: leaf.pdf.TagEdit, wait: Boolean = false) {
        val t = active ?: return; t.accessNote = null; t.accessError = null
        val keep = edit is leaf.pdf.TagEdit.Retype || edit is leaf.pdf.TagEdit.Describe || edit is leaf.pdf.TagEdit.Language
        guarded("change the tags", "Changing the tags", tab = t) {
            try {
                it.doc.editTags(edit)
                if (!keep) it.tagChosen = null
                it.accessNote = when (edit) {
                    is leaf.pdf.TagEdit.Describe -> if (edit.text.isBlank()) "The description is taken away." else "The picture now has a description."
                    is leaf.pdf.TagEdit.Decoration -> "That part is now decoration: a screen reader skips it."
                    is leaf.pdf.TagEdit.Table -> "The table is tagged with its rows, columns and header cells."
                    else -> "Done. Undo with Ctrl+Z puts it back."
                }
                loadTags(it, wait); loadAccess(it, wait)
            } catch (e: IllegalArgumentException) { it.accessError = e.message }
        }
    }
    fun startTable() { val t = active ?: return; t.tableMarking = true; t.tableArea = null; t.tableGrid = null; t.tablePage = -1; t.tableHeaderRows = 1; t.tableHeaderColumns = 0 }
    fun cancelTable() { val t = active ?: return; t.tableMarking = false; t.tableArea = null; t.tableGrid = null; t.tablePage = -1 }
    /** A box was dragged on page [page]: Leaf suggests the rows and columns from where the words sit. */
    fun tableBox(page: Int, area: leaf.pdf.PageRect, wait: Boolean = false) {
        val t = active ?: return
        t.tablePage = page; t.tableArea = area; t.tableGrid = null
        val th = Thread {
            val g = runCatching { t.doc.tableGrid(page, area) }
            javax.swing.SwingUtilities.invokeLater { g.onSuccess { t.tableGrid = it }; g.onFailure { t.accessError = it.message ?: "Leaf could not read that part of the page." } }
        }.also { it.isDaemon = true; it.start() }
        if (wait) { th.join(); javax.swing.SwingUtilities.invokeAndWait { } }
    }
    fun confirmTable(wait: Boolean = false) {
        val t = active ?: return
        val area = t.tableArea ?: return; val g = t.tableGrid ?: return
        val edit = leaf.pdf.TagEdit.Table(t.tablePage, area, g.rows, g.columns, t.tableHeaderRows, t.tableHeaderColumns)
        t.tableMarking = false; t.tableArea = null; t.tableGrid = null
        editTag(edit, wait)
    }

    fun fixAccess(fix: leaf.pdf.AccessFix, value: String = "") {
        val t = active ?: return; t.accessNote = null; t.accessError = null
        guarded("improve accessibility", "Making the change", tab = t) {
            try { it.doc.fixAccessibility(fix, value); it.accessNote = "Done. Undo with Ctrl+Z puts it back."; loadAccess(it) }
            catch (e: IllegalArgumentException) { it.accessError = e.message }
        }
    }

    // ---- Snapshot, magnifier and measure (F008) ----
    val measureOpen: Boolean get() = active?.measureOpen ?: false
    /** True while a drag on a page measures or snaps (the panel is shown, not folded away). */
    val measureEditing: Boolean get() = active?.let { it.measureOpen && !it.panelHidden } ?: false
    var measureAfterOpen = false
    fun openMeasure(mode: Int? = null): Boolean {
        val t = active ?: run { measureAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Measure)) return true
        t.measureOpen = true; clearMeasure(t); if (mode != null) t.measureMode = mode
        checkMeasureLimit(t)
        return true
    }
    fun closeMeasure() { val t = active; if (t != null) { t.measureOpen = false; clearMeasure(t) }; measureAfterOpen = false }
    private fun clearMeasure(t: DocTab) { t.measureText = null; t.measureImage = null; t.measureDrag = null; t.measureNote = null; t.measureError = null }
    fun chooseMeasureMode(m: Int) { val t = active ?: return; t.measureMode = m; clearMeasure(t) }
    fun chooseMeasureUnit(u: leaf.pdf.MeasureUnit) { val t = active ?: return; t.measureUnit = u; t.measureDrag?.let { measureDrag(t.measurePage, it[0], it[1], it[2], it[3]) } }
    private fun checkMeasureLimit(t: DocTab) {
        t.measureLimited = null
        val file = t.file
        Thread {
            val limited = t.doc.copyLimited || (file != null && runCatching { tools.copyLimited(file) }.getOrDefault(false))
            javax.swing.SwingUtilities.invokeLater { t.measureLimited = limited }
        }.also { it.isDaemon = true }.start()
    }

    /** A drag on [page] from (x1, y1) to (x2, y2), as fractions of the page as shown. What it does depends on the mode. */
    fun measureDrag(page: Int, x1: Float, y1: Float, x2: Float, y2: Float, wait: Boolean = false) {
        val t = active ?: return
        t.measureNote = null; t.measureError = null; t.measurePage = page
        val f = listOf(x1.coerceIn(0f, 1f), y1.coerceIn(0f, 1f), x2.coerceIn(0f, 1f), y2.coerceIn(0f, 1f)); t.measureDrag = f
        val sz = t.doc.view.pageSize(page); val u = t.measureUnit
        when (t.measureMode) {
            2 -> { t.measureImage = null; t.measureText = "Distance: " + u.length(leaf.pdf.distancePoints(f[0], f[1], f[2], f[3], sz.widthPt, sz.heightPt)) }
            3 -> {
                val w = Math.abs(f[2] - f[0]) * sz.widthPt.toDouble(); val h = Math.abs(f[3] - f[1]) * sz.heightPt.toDouble()
                t.measureImage = null; t.measureText = "Width " + u.length(w) + ", height " + u.length(h) + ", area " + u.area(w * h)
            }
            else -> {
                if (t.measureMode == 0 && (t.measureLimited == true || t.doc.copyLimited)) { t.measureError = limitedSentence; return }
                if (t.measureBusy) return
                t.measureBusy = true; t.measureText = null
                val magnify = t.measureMode == 1
                background(if (magnify) "Magnifying" else "Taking the snapshot", wait, onError = { t.measureBusy = false; t.measureError = it.message ?: "Leaf could not draw that part of the page." }) {
                    t.measureImage = cropPage(t.doc.view, page, Math.min(f[0], f[2]), Math.min(f[1], f[3]), Math.max(f[0], f[2]), Math.max(f[1], f[3]), if (magnify) 600 else 300)
                    t.measureBusy = false
                }
            }
        }
    }
    /** Draws the part of page [page] inside the box (page fractions) at [dpi]; never wider than 4000 px. */
    private fun cropPage(view: leaf.pdf.PdfView, page: Int, l: Float, t: Float, r: Float, b: Float, dpi: Int): java.awt.image.BufferedImage {
        val sz = view.pageSize(page)
        val px = (sz.widthPt / 72f * dpi).toInt().coerceIn(600, 8000)
        val bmp = view.render(page, px)
        val x0 = (l * bmp.width).toInt().coerceIn(0, bmp.width - 1); val y0 = (t * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val w = ((r - l) * bmp.width).toInt().coerceIn(1, minOf(4000, bmp.width - x0)); val h = ((b - t) * bmp.height).toInt().coerceIn(1, minOf(4000, bmp.height - y0))
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) { val o = ((y0 + y) * bmp.width + (x0 + x)) * 4; img.setRGB(x, y, ((bmp.bgra[o].toInt() and 255) shl 16) or ((bmp.bgra[o + 1].toInt() and 255) shl 8) or (bmp.bgra[o + 2].toInt() and 255)) }
        return img
    }
    fun saveSnapshot(target: File) {
        val t = active ?: return; val img = t.measureImage ?: return
        try { if (!javax.imageio.ImageIO.write(img, "png", target)) throw java.io.IOException("no writer"); t.measureNote = "Saved \"${target.name}\". The PDF was not changed." }
        catch (e: java.io.IOException) { t.measureError = "Leaf could not write \"${target.name}\". Choose a folder you can save to." }
    }
    fun copySnapshot() {
        val t = active ?: return; val img = t.measureImage ?: return
        val data = object : java.awt.datatransfer.Transferable {
            override fun getTransferDataFlavors() = arrayOf(java.awt.datatransfer.DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(f: java.awt.datatransfer.DataFlavor) = f == java.awt.datatransfer.DataFlavor.imageFlavor
            override fun getTransferData(f: java.awt.datatransfer.DataFlavor): Any = if (isDataFlavorSupported(f)) img else throw java.awt.datatransfer.UnsupportedFlavorException(f)
        }
        try { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(data, null); t.measureNote = "Copied the picture. You can paste it into a document or an email." }
        catch (_: Exception) { t.measureError = "Windows would not let Leaf use the clipboard. Save the picture as a file instead." }
    }

    // ---- Notes summary (F017) ----
    val summaryOpen: Boolean get() = active?.summaryOpen ?: false
    var summaryAfterOpen = false
    fun openSummary(): Boolean {
        val t = active ?: run { summaryAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Summary)) return true
        t.summaryOpen = true; t.summaryNote = null; t.summaryError = null
        loadSummary(t)
        return true
    }
    fun closeSummary() { val t = active; if (t != null) { t.summaryOpen = false; t.summaryNote = null; t.summaryError = null; t.summaryText = null }; summaryAfterOpen = false }
    /** Reads every note and builds the summary text. Off the UI thread. */
    fun loadSummary(t: DocTab, wait: Boolean = false) {
        t.summaryText = null; t.summaryError = null
        val title = t.file?.name ?: "this PDF"
        Thread {
            val r = runCatching { t.doc.view.allNotes() }
            javax.swing.SwingUtilities.invokeLater {
                r.onSuccess { t.summaryCount = it.size; t.summaryText = leaf.pdf.summariseNotes(title, it) }
                r.onFailure { t.summaryError = "Leaf could not read the notes of this PDF." }
            }
        }.also { it.isDaemon = true; it.start(); if (wait) it.join() }
        if (wait) javax.swing.SwingUtilities.invokeAndWait { }
    }
    fun copySummary() {
        val t = active ?: return; val w = t.summaryText ?: return
        try { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(w), null); t.summaryNote = "Copied. You can paste it into an email or a document." }
        catch (_: Exception) { t.summaryError = "Windows would not let Leaf use the clipboard. Save it as a file instead." }
    }
    fun saveSummary(target: File) {
        val t = active ?: return; val w = t.summaryText ?: return
        try { target.writeText(w, Charsets.UTF_8); t.summaryNote = "Saved \"${target.name}\". The PDF was not changed." }
        catch (e: java.io.IOException) { t.summaryError = "Leaf could not write \"${target.name}\". Choose a folder you can save to." }
    }

    // ---- Attached files (F016) ----
    val attachOpen: Boolean get() = active?.attachOpen ?: false
    var attachAfterOpen = false
    fun openAttach(): Boolean {
        val t = active ?: run { attachAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Attach)) return true
        t.attachOpen = true; t.attachNote = null; t.attachError = null
        loadAttach(t)
        return true
    }
    fun closeAttach() { val t = active; if (t != null) { t.attachOpen = false; t.attachNote = null; t.attachError = null; t.attachList = null }; attachAfterOpen = false }
    private fun loadAttach(t: DocTab) {
        t.attachLimited = null; t.attachList = null
        val file = t.file
        Thread {
            val limited = t.doc.copyLimited || (file != null && runCatching { tools.copyLimited(file) }.getOrDefault(false))
            val list = runCatching { t.doc.attachments() }
            javax.swing.SwingUtilities.invokeLater { t.attachLimited = limited; t.attachList = list.getOrDefault(emptyList()); if (list.isFailure) t.attachError = "Leaf could not read the attached files of this PDF." }
        }.also { it.isDaemon = true }.start()
    }
    private fun refreshAttach(t: DocTab) { t.attachList = runCatching { t.doc.attachments() }.getOrDefault(emptyList()) }
    fun saveAttachment(a: leaf.pdf.AttachmentInfo, target: File, wait: Boolean = false) {
        val t = active ?: return; t.attachNote = null; t.attachError = null
        if (t.attachLimited == true || t.doc.copyLimited) { t.attachError = limitedSentence; return }
        background("Saving the attached file", wait, onError = { t.attachError = it.message ?: "Leaf could not save the file." }) {
            target.writeBytes(t.doc.attachmentBytes(a.key)); t.attachNote = "Saved \"${target.name}\". The PDF was not changed."
        }
    }
    fun attachFile(f: File) {
        val t = active ?: return; t.attachNote = null; t.attachError = null
        if (f.length() > 200L * 1024 * 1024) { t.attachError = "That file is over 200 MB. Leaf keeps the whole PDF in memory while editing, so attach something smaller."; return }
        guarded("attach the file", "Attaching the file", tab = t) {
            try { it.doc.addAttachment(f.name, f.readBytes()); refreshAttach(it); it.attachNote = "\"${f.name}\" is now carried inside this PDF. Undo with Ctrl+Z takes it out." }
            catch (e: IllegalArgumentException) { it.attachError = e.message } catch (e: java.io.IOException) { it.attachError = "Leaf could not read \"${f.name}\"." }
        }
    }
    /** F016: pins [f] to the page being read as a paperclip in its top right corner. */
    fun pinFile(f: File) {
        val t = active ?: return; t.attachNote = null; t.attachError = null
        if (f.length() > 200L * 1024 * 1024) { t.attachError = "That file is over 200 MB. Leaf keeps the whole PDF in memory while editing, so attach something smaller."; return }
        val page = t.currentPage
        guarded("pin the file", "Pinning the file to the page", tab = t) {
            try {
                val w = 16f / it.doc.view.pageSize(page).widthPt
                it.doc.pinAttachment(page, 1f - w - 0.04f, 0.03f, f.name, f.readBytes()); refreshAttach(it)
                it.attachNote = "\"${f.name}\" is pinned to page ${page + 1} as a paperclip in its top right corner. Other PDF readers open it from there. Undo with Ctrl+Z takes it off."
            } catch (e: IllegalArgumentException) { it.attachError = e.message } catch (e: java.io.IOException) { it.attachError = "Leaf could not read \"${f.name}\"." }
        }
    }
    fun removeAttachment(a: leaf.pdf.AttachmentInfo) {
        val t = active ?: return; t.attachNote = null; t.attachError = null
        guarded("take the file out", "Taking the file out", tab = t) {
            try { it.doc.removeAttachment(a.key); refreshAttach(it); it.attachNote = "\"${a.name}\" is no longer inside this PDF. Undo with Ctrl+Z puts it back." }
            catch (e: IllegalArgumentException) { it.attachError = e.message }
        }
    }

    // ---- Compare with another PDF (F067) ----
    val compareOpen: Boolean get() = active?.compareOpen ?: false
    var compareAfterOpen = false
    fun openCompare(): Boolean {
        val t = active ?: run { compareAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Compare)) return true
        t.compareOpen = true; t.compareError = null
        return true
    }
    fun closeCompare() { val t = active; if (t != null) { t.compareOpen = false; t.compareError = null; t.compareResult = null; t.compareOther = null }; compareAfterOpen = false }
    fun chooseCompareFile(f: File) { val t = active ?: return; t.compareOther = f; t.compareResult = null; t.compareError = null }
    fun runCompare(wait: Boolean = false) {
        val t = active ?: return; val other = t.compareOther ?: return; val mine = t.file
        t.compareError = null; t.compareResult = null
        if (mine == null) { t.compareError = "Save this file first so Leaf has something to compare."; return }
        background("Comparing the two PDFs", wait, onError = { t.compareError = it.message ?: "Leaf could not compare these files." }) {
            t.compareResult = tools.comparePdfs(mine, other)
        }
    }

    // ---- Read words in a box (F063) ----
    val readBoxOpen: Boolean get() = active?.readBoxOpen ?: false
    /** True while a drag on a page chooses a box to read (the panel is shown, not folded away). */
    val readBoxEditing: Boolean get() = active?.let { it.readBoxOpen && !it.panelHidden } ?: false
    var readBoxAfterOpen = false
    fun openReadBox(): Boolean {
        val t = active ?: run { readBoxAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.ReadBox)) return true
        t.readBoxOpen = true; t.boxWords = null; t.boxRect = null; t.boxNote = null; t.boxError = null; t.boxSource = null
        checkBoxLimit(t)
        return true
    }
    fun closeReadBox() { val t = active; if (t != null) { t.readBoxOpen = false; t.boxWords = null; t.boxRect = null; t.boxNote = null; t.boxError = null; t.boxSource = null }; readBoxAfterOpen = false }
    private fun checkBoxLimit(t: DocTab) {
        t.boxLimited = null
        val file = t.file
        Thread {
            val limited = t.doc.copyLimited || (file != null && runCatching { tools.copyLimited(file) }.getOrDefault(false))
            javax.swing.SwingUtilities.invokeLater { t.boxLimited = limited }
        }.also { it.isDaemon = true }.start()
    }

    /** The words inside a box dragged on [page] (fractions of the page as shown): the page's own words when it has them there, otherwise Leaf reads the picture of the page (OCR). */
    fun readBox(page: Int, left: Float, top: Float, right: Float, bottom: Float, wait: Boolean = false) {
        val t = active ?: return
        t.boxNote = null; t.boxError = null; t.boxWords = null; t.boxSource = null
        if (t.boxLimited == true || t.doc.copyLimited) { t.boxError = limitedSentence; return }
        if (t.boxReading) return
        val rect = leaf.pdf.PageRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))
        t.boxRect = rect; t.boxPage = page; t.boxReading = true
        background("Reading the words in the box", wait, onError = { t.boxReading = false; t.boxError = it.message ?: "Leaf could not read the words in that box." }) {
            val view = t.doc.view
            val ch = view.chars(page)
            val sb = StringBuilder(); var lastLine = Int.MIN_VALUE; var any = false
            for (i in 0 until ch.count) {
                val b = ch.boxes[i]; val cx = (b.left + b.right) / 2; val cy = (b.top + b.bottom) / 2
                val inside = cx in rect.left..rect.right && cy in rect.top..rect.bottom
                val code = ch.codes[i]
                if (!inside) continue
                if (Character.isWhitespace(code)) { if (sb.isNotEmpty() && sb.last() != ' ' && sb.last() != '\n') sb.append(' '); continue }
                if (ch.lines[i] != lastLine && lastLine != Int.MIN_VALUE) { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append('\n') }
                lastLine = ch.lines[i]; sb.appendCodePoint(code); any = true
            }
            if (any) { t.boxWords = sb.toString().trim(); t.boxSource = "the page's own words" }
            else {
                val sz = view.pageSize(page)
                val px = (sz.widthPt / 72f * 300f).toInt().coerceIn(900, 3600)
                val bmp = view.render(page, px)
                val x0 = (rect.left * bmp.width).toInt().coerceIn(0, bmp.width - 1); val y0 = (rect.top * bmp.height).toInt().coerceIn(0, bmp.height - 1)
                val w = ((rect.right - rect.left) * bmp.width).toInt().coerceIn(1, bmp.width - x0); val h = ((rect.bottom - rect.top) * bmp.height).toInt().coerceIn(1, bmp.height - y0)
                val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) { val o = ((y0 + y) * bmp.width + (x0 + x)) * 4; img.setRGB(x, y, ((bmp.bgra[o].toInt() and 255) shl 16) or ((bmp.bgra[o + 1].toInt() and 255) shl 8) or (bmp.bgra[o + 2].toInt() and 255)) }
                val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
                val said = tools.readPictureText(png, listOf("eng")).trim()
                if (said.isNotEmpty()) { t.boxWords = said; t.boxSource = "reading the picture of the page (OCR)" }
            }
            t.boxReading = false
            if (t.boxWords == null) t.boxNote = "Leaf found no words in that box. Drag a box that holds some, a little bigger than the words."
        }
    }
    fun copyBoxWords() {
        val t = active ?: return; val w = t.boxWords?.takeIf { it.isNotBlank() } ?: return
        try { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(w), null); t.boxNote = "Copied. You can paste it anywhere." }
        catch (_: Exception) { t.boxError = "Windows would not let Leaf use the clipboard. Select the words below and copy them yourself." }
    }

    // ---- Answers files (F032) ----
    /** Saves every answer in the form to [file] (an .fdf file as FDF, anything else as XFDF text), in the background. */
    fun saveFormAnswers(file: File, wait: Boolean = false) {
        val t = active ?: return
        t.formDataNote = null
        val format = if (file.extension.equals("fdf", true)) leaf.pdf.FormDataFormat.Fdf else leaf.pdf.FormDataFormat.Xfdf
        val target = if (file.extension.isEmpty()) File(file.path + "." + format.extension) else file
        background("Saving the answers", wait, onError = { message = Message("Could not save the answers", it.message ?: "Unknown problem", true) }) {
            t.doc.exportFormData(target, format); message = null
            t.formDataNote = "Saved the answers to \"${target.name}\". Fill another copy of this form from it with \"Fill in from a file\"."
        }
    }
    /** Fills the form from an FDF or XFDF file, in one undoable step; says how many answers went in and what did not. */
    fun fillFormFrom(file: File) {
        val t = active ?: return
        t.formDataNote = null
        guarded("fill in the form from the file", "Filling in the form", tab = t) {
            val r = it.doc.importFormData(file)
            val sb = StringBuilder("Filled in ${r.filled} answer${if (r.filled == 1) "" else "s"} from \"${file.name}\".")
            if (r.missing.isNotEmpty()) sb.append(" ${r.missing.size} had no matching field here (${r.missing.take(3).joinToString(", ")}${if (r.missing.size > 3) ", ..." else ""}).")
            if (r.refused.isNotEmpty()) sb.append(" ${r.refused.size} could not be used: ${r.refused.take(2).joinToString("; ")}${if (r.refused.size > 2) "; ..." else ""}.")
            sb.append(" Undo with Ctrl+Z.")
            it.formDataNote = sb.toString()
        }
    }

    // ---- Combine pages (F043, F048) ----
    val combineEditing: Boolean get() = active?.combineOpen ?: false
    var combineAfterOpen = false
    fun openCombine(part: Int? = null): Boolean {
        val t = active ?: run { combineAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Combine)) return true
        t.combineOpen = true; t.combineNote = null; t.combineError = null
        if (part != null) t.combinePart = part
        return true
    }
    fun closeCombine() { val t = active; if (t != null) { t.combineOpen = false; t.combineNote = null; t.combineError = null }; combineAfterOpen = false }
    fun combineSpec(t: DocTab): leaf.pdf.SheetSpec { val l = COMBINE_LAYOUTS[t.combineLayout]; return leaf.pdf.SheetSpec(l.cols, l.rows, leaf.pdf.SheetPaper.entries[t.combinePaper], l.landscape, border = t.combineBorder) }
    fun combineSheets() {
        val t = active ?: return; t.combineNote = null; t.combineError = null
        val spec = combineSpec(t); val before = t.doc.view.pageCount
        guarded("put several pages on each sheet", "Putting pages on sheets", tab = t) {
            try { it.doc.arrangeSheets(spec); it.combineNote = "$before pages are now ${it.doc.view.pageCount} sheets of ${spec.cols * spec.rows}. Links, bookmarks and form fields of these pages are not kept. Undo with Ctrl+Z." } catch (e: IllegalArgumentException) { it.combineError = e.message }
        }
    }
    fun combineBooklet() {
        val t = active ?: return; t.combineNote = null; t.combineError = null
        val paper = leaf.pdf.SheetPaper.entries[t.combinePaper]; val before = t.doc.view.pageCount
        guarded("make a booklet", "Making the booklet", tab = t) {
            try { it.doc.makeBooklet(paper); it.combineNote = "$before pages are now a booklet of ${it.doc.view.pageCount} sides. Print on both sides, flipping on the short edge, then fold the pile in half. Links, bookmarks and form fields are not kept. Undo with Ctrl+Z." } catch (e: IllegalArgumentException) { it.combineError = e.message }
        }
    }
    /** F043: every page on one long page. */
    fun combineOnePage() {
        val t = active ?: return; t.combineNote = null; t.combineError = null
        val before = t.doc.view.pageCount; val gap = if (t.combineBorder) 12f else 0f
        guarded("join the pages into one", "Joining the pages into one long page", tab = t) {
            try {
                it.doc.joinIntoOnePage(gap)
                val sz = it.doc.view.pageSize(0)
                it.combineNote = "$before pages are now one long page (${(sz.widthPt / 72f * 25.4f).toInt()} by ${(sz.heightPt / 72f * 25.4f).toInt()} mm)." +
                    (if (sz.heightPt >= 14399f) " It was shrunk to fit the 5-metre limit that PDF readers keep to." else "") + " Links, bookmarks and form fields are not kept. Undo with Ctrl+Z."
            } catch (e: IllegalArgumentException) { it.combineError = e.message }
        }
    }
    fun chooseOverlayFile(f: File) { val t = active ?: return; t.combineOver = f; t.combineError = null; t.combineNote = null }
    fun combineOverlay() {
        val t = active ?: return; val f = t.combineOver ?: return; t.combineNote = null; t.combineError = null
        val pages = if (t.combineOnlyHere) listOf(t.currentPage) else (0 until t.doc.view.pageCount).toList()
        val behind = t.combineBehind; val repeat = t.combineRepeat
        guarded("put the other PDF on the pages", "Putting the other PDF on the pages", tab = t) {
            try { it.doc.overlayPdf(f, behind, pages, repeat); it.combineNote = "Put \"${f.name}\" ${if (behind) "behind" else "on top of"} ${if (pages.size == 1) "page ${pages[0] + 1}" else "${pages.size} pages"}. Undo with Ctrl+Z." } catch (e: IllegalArgumentException) { it.combineError = e.message }
        }
    }

    // ---- Sign with a certificate (F034) and check signatures (F035) ----
    val certOpen: Boolean get() = active?.certOpen ?: false
    /** True while a drag on a page chooses where the visible signature goes. */
    val certPlacing: Boolean get() = active?.let { it.certOpen && it.certWhere == 1 && !it.panelHidden } ?: false
    var certAfterOpen = false

    fun openCert(): Boolean {
        val t = active ?: run { certAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Certify)) return true
        t.certOpen = true; t.certNote = null; t.certError = null; t.certDone = null
        checkCert(t)
        return true
    }
    fun closeCert() { val t = active; if (t != null) { t.certOpen = false; t.certNote = null; t.certError = null; t.certDone = null; t.certPassword = ""; t.certMakePassword = "" }; certAfterOpen = false }

    /** Looks at the signatures in the file as it is now (changes not yet saved included). Off the UI thread. */
    fun checkCert(t: DocTab) {
        t.certChecks = null; t.certCheckError = null
        Thread {
            try {
                val tmp = File.createTempFile("leaf-cert-check", ".pdf"); tmp.deleteOnExit()
                try {
                    t.doc.saveCopy(tmp)
                    val found = tools.checkSignatures(tmp)
                    val boxes = runCatching { t.doc.view.signatureBoxes() }.getOrDefault(emptyList())
                    javax.swing.SwingUtilities.invokeLater {
                        t.certChecks = found; t.signatureBoxes = boxes
                        if (t.certField != null && boxes.none { it.name == t.certField && it.values.isEmpty() }) t.certField = null
                    }
                } finally { tmp.delete() }
            } catch (e: Exception) { javax.swing.SwingUtilities.invokeLater { t.certCheckError = e.message ?: "Leaf could not look at the signatures." } }
        }.apply { isDaemon = true; name = "leaf-cert-check" }.start()
    }

    /** Chooses the certificate file; shows who it belongs to once the password is typed. */
    fun chooseCertFile(f: File) { val t = active ?: return; t.certPfx = f; t.certOwner = null; t.certError = null; t.certNote = null; t.certDone = null; if (t.certPassword.isNotEmpty()) readCertOwner() }

    fun readCertOwner() {
        val t = active ?: return; val f = t.certPfx ?: return
        t.certError = null
        try { t.certOwner = tools.certificateOwner(f, t.certPassword) } catch (e: IllegalArgumentException) { t.certOwner = null; t.certError = e.message }
    }

    /** Makes a certificate that only Leaf vouches for, saves it in Leaf's own folder, and chooses it. */
    fun makeCert() {
        val t = active ?: return
        t.certError = null; t.certNote = null
        val name = t.certMakeName.trim(); val pw = t.certMakePassword
        val folder = File(leaf.pdf.jvm.PdfBoxTools.dataDir, "certificates")
        var f = File(folder, "${name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "certificate" }}.pfx"); var n = 2
        while (f.exists()) f = File(folder, "${f.nameWithoutExtension.removeSuffix(" ${n - 1}")} $n.pfx").also { n++ }
        try { tools.makeCertificate(name, pw, f) } catch (e: IllegalArgumentException) { t.certError = e.message; return }
        t.certPfx = f; t.certPassword = pw; t.certMakePassword = ""; readCertOwner()
        t.certNote = "Made a certificate for \"$name\" and chose it. It is kept in ${folder.path}. Other people's readers will not know who made it, so they will say the signer is unknown."
    }

    /** A box dragged on [page] for the visible signature (fractions of the page as shown). */
    fun placeCertBox(page: Int, l: Float, t0: Float, r: Float, b: Float) {
        val t = active ?: return
        t.certBox = leaf.pdf.PageRect(l.coerceIn(0f, 1f), t0.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f)); t.certBoxPage = page; t.certError = null
    }

    fun certTarget(t: DocTab): File {
        val src = t.file; val dir = src?.parentFile ?: File(System.getProperty("user.home"), "Documents")
        val base = (src?.nameWithoutExtension ?: "Signed") + " (signed)"
        var f = File(dir, "$base.pdf"); var n = 2
        while (f.exists()) f = File(dir, "$base $n.pdf").also { n++ }
        return f
    }

    /** Signs what is on screen (changes not yet saved included) into a new file next to the original, and opens it. */
    fun signWithCert(wait: Boolean = false) {
        val t = active ?: return; val pfx = t.certPfx ?: return
        t.certError = null; t.certNote = null; t.certDone = null
        if (t.certWhere == 1 && t.certBox == null) { t.certError = "Drag a box on the page where the signature should show, or choose \"Hidden\"."; return }
        if (t.certWhere == 2 && t.certField == null) { t.certError = "Choose which signature box to sign."; return }
        val target = certTarget(t); val pw = t.certPassword; val reason = t.certReason; val place = t.certPlace
        val rect = if (t.certWhere == 1) t.certBox else null; val page = if (t.certWhere == 1) t.certBoxPage else 0
        val field = if (t.certWhere == 2) t.certField else null
        background("Signing ${t.file?.name ?: "the file"}", wait, onError = { t.certError = (it as? IllegalArgumentException)?.message ?: "Could not sign: ${it.message ?: "unknown problem"}" }) {
            val tmp = File.createTempFile("leaf-cert-sign", ".pdf")
            try {
                t.doc.saveCopy(tmp)
                tools.signFile(tmp, target, pfx, pw, page, rect, reason, place, field)
            } finally { tmp.delete() }
            t.certDone = target; t.certPassword = ""
            javax.swing.SwingUtilities.invokeLater { }
        }
    }

    /** Opens "Sign with a certificate" with the empty signature box [name] chosen (a click on the box, or the Fill in form panel). */
    fun signIntoBox(name: String) {
        val t = active ?: return
        t.certWhere = 2; t.certField = name
        if (!t.certOpen) openCert() else t.certError = null
    }

    /** Scrolls the reader so [s] is near the top of the window. */
    fun goToSpot(s: leaf.pdf.FormSpot) { scrollFraction = (s.bounds.top - 0.05f).coerceAtLeast(0f); scrollRequest = s.page }

    /** Opens the signed copy in its own tab. */
    fun openSigned() { val t = active ?: return; val f = t.certDone ?: return; open(f) }

    // ---- Build a form (F030) ----
    val formBuildOpen: Boolean get() = active?.formBuildOpen ?: false
    /** True while a drag on a page makes or moves a field (the panel is shown, not folded away). */
    val formBuilding: Boolean get() = active?.let { it.formBuildOpen && !it.panelHidden } ?: false
    var formBuildAfterOpen = false

    /** Opens the Build a form panel for the shown file. Returns false when a file must be chosen first. */
    fun openFormBuild(): Boolean {
        val t = active ?: run { formBuildAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.FormBuild)) return true
        t.formBuildOpen = true; t.buildNote = null; t.buildError = null; t.buildPicked = null; t.buildKind = null
        return true
    }
    fun closeFormBuild() { val t = active; if (t != null) { t.buildFound = null; t.buildFinding = false; t.formBuildOpen = false; t.buildNote = null; t.buildError = null; t.buildPicked = null; t.buildKind = null }; formBuildAfterOpen = false }

    /** The name a new field of [kind] gets unless the person types another: "Text 1", "Text 2" and so on, skipping names the file already has. */
    private fun suggestName(t: DocTab, kind: leaf.pdf.FieldKind): String {
        val word = when (kind) { leaf.pdf.FieldKind.Text -> "Text"; leaf.pdf.FieldKind.Check -> "Tick box"; leaf.pdf.FieldKind.Radio -> "Choice"; leaf.pdf.FieldKind.Dropdown -> "Drop-down"; leaf.pdf.FieldKind.List -> "List"; leaf.pdf.FieldKind.Signature -> "Signature" }
        val taken = t.formFields.orEmpty().map { it.name }.toSet()
        var n = 1
        while ("$word $n" in taken) n++
        return "$word $n"
    }

    /** Chooses what the next dragged box makes (null puts the tool down). */
    fun chooseBuildKind(kind: leaf.pdf.FieldKind?) {
        val t = active ?: return
        t.buildKind = if (t.buildKind == kind) null else kind
        t.buildPicked = null; t.buildNote = null; t.buildError = null
        val k = t.buildKind
        if (k != null) { t.buildName = suggestName(t, k); t.buildChoice = ""; t.buildOptions = if (k == leaf.pdf.FieldKind.Dropdown || k == leaf.pdf.FieldKind.List) "Option 1\nOption 2\nOption 3" else ""; t.buildMultiline = false; t.buildRequired = false; t.buildMultiSelect = false; t.buildDefault = "" }
    }

    private fun optionList(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** A box dragged on [page] (fractions of the page as shown) with a field kind chosen: makes the field there. */
    fun placeField(page: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val t = active ?: return; val kind = t.buildKind ?: return
        t.buildNote = null; t.buildError = null
        val rect = leaf.pdf.PageRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))
        val name = t.buildName.trim()
        val spec = leaf.pdf.FieldSpec(
            kind, name, page, rect,
            options = when (kind) { leaf.pdf.FieldKind.Radio -> listOf(t.buildChoice.trim().ifEmpty { "Choice ${(t.formFields.orEmpty().firstOrNull { it.name == name }?.spots?.size ?: 0) + 1}" }); leaf.pdf.FieldKind.Dropdown, leaf.pdf.FieldKind.List -> optionList(t.buildOptions); else -> emptyList() },
            multiline = t.buildMultiline, multiSelect = t.buildMultiSelect, required = t.buildRequired, defaultValue = t.buildDefault,
        )
        guarded("add the form field", "Adding the form field", tab = t) {
            try {
                it.doc.addFormField(spec)
                it.buildNote = "Added \"$name\" on page ${page + 1}. Click it to change it. Undo with Ctrl+Z."
                it.buildPicked = null
                if (kind == leaf.pdf.FieldKind.Radio) it.buildChoice = ""
                else it.buildName = ""  // the next one is named when the tool is chosen again; keeps a stale name from clashing
            } catch (e: IllegalArgumentException) { it.buildError = e.message }
        }
    }

    /** Looks at every page for blanks that seem meant to be filled in. Nothing is added until the person says so. */
    fun findFormSpots(wait: Boolean = false) {
        val t = active ?: return
        if (t.buildFinding || busy != null) return
        t.buildNote = null; t.buildError = null; t.buildFound = null; t.buildFinding = true
        background("Looking for places to fill in", wait, onError = { t.buildFinding = false; t.buildError = it.message ?: "Leaf could not look at this file." }) {
            val found = t.doc.detectFormFields()
            t.buildFound = found; t.buildFinding = false
            t.buildNote = if (found.isEmpty()) "Leaf found no blanks that look meant to be filled in. You can still drag boxes yourself." else null
        }
    }
    fun addFoundFields() {
        val t = active ?: return; val found = t.buildFound?.takeIf { it.isNotEmpty() } ?: return
        t.buildNote = null; t.buildError = null
        guarded("add the form fields", "Adding the form fields", tab = t) {
            try { it.doc.addFormFields(found); it.buildNote = "Added ${found.size} box${if (found.size == 1) "" else "es"}. Check them on the page and fix any that are wrong. Undo with Ctrl+Z takes them all off."; it.buildFound = null }
            catch (e: IllegalArgumentException) { it.buildError = e.message }
        }
    }
    fun clearFoundFields() { active?.buildFound = null }

    /** Reads the fields (and the page's tab order) again after a change. Off the UI thread. */
    suspend fun loadBuild(tab: DocTab, page: Int) {
        try {
            val fields = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.view.formFields() + tab.doc.view.signatureBoxes() }
            val order = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.formTabOrder(page) }
            tab.formFields = fields; tab.buildOrder = order; tab.buildOrderPage = page
            if (tab.buildKind != null && tab.buildName.isEmpty()) tab.buildName = suggestName(tab, tab.buildKind!!)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
    }

    /** Chooses a field by clicking it on the page or in the list, and shows its settings. */
    fun pickBuildField(name: String?, spot: Int = 0, goTo: Boolean = false) {
        val t = active ?: return
        t.buildNote = null; t.buildError = null
        val f = name?.let { n -> t.formFields?.firstOrNull { it.name == n } }
        if (f == null) { t.buildPicked = null; return }
        t.buildKind = null
        t.buildPicked = f.name to spot.coerceIn(0, f.spots.lastIndex)
        t.buildName = f.name; t.buildRequired = f.required; t.buildMultiline = f.multiline; t.buildMultiSelect = f.multiSelect
        t.buildOptions = if (f.kind == leaf.pdf.FieldKind.Dropdown || f.kind == leaf.pdf.FieldKind.List) f.options.joinToString("\n") else ""
        t.buildDefault = if (f.kind == leaf.pdf.FieldKind.Check || f.kind == leaf.pdf.FieldKind.Radio) f.values.firstOrNull().orEmpty() else f.values.firstOrNull().orEmpty()
        if (goTo) f.spots.getOrNull(spot)?.let { goToPage(it.page) }
    }

    /** Applies the settings typed in the panel to the chosen field. */
    fun applyBuildChange() {
        val t = active ?: return; val (name, _) = t.buildPicked ?: return
        val f = t.formFields?.firstOrNull { it.name == name } ?: return
        t.buildNote = null; t.buildError = null
        val choice = f.kind == leaf.pdf.FieldKind.Dropdown || f.kind == leaf.pdf.FieldKind.List
        val change = leaf.pdf.FieldChange(
            newName = t.buildName.trim().takeIf { it != name }, required = t.buildRequired,
            options = if (choice) optionList(t.buildOptions) else null,
            multiline = if (f.kind == leaf.pdf.FieldKind.Text) t.buildMultiline else null,
            multiSelect = if (f.kind == leaf.pdf.FieldKind.List) t.buildMultiSelect else null,
            defaultValue = t.buildDefault,
        )
        guarded("change the form field", "Changing the form field", tab = t) {
            try {
                it.doc.changeFormField(name, change)
                it.buildNote = "Changed \"${change.newName ?: name}\". Undo with Ctrl+Z."
                it.buildPicked = (change.newName ?: name) to (it.buildPicked?.second ?: 0)
            } catch (e: IllegalArgumentException) { it.buildError = e.message }
        }
    }

    fun deleteBuildField() {
        val t = active ?: return; val (name, _) = t.buildPicked ?: return
        t.buildNote = null; t.buildError = null
        guarded("take the form field off", "Taking the form field off", tab = t) {
            try { it.doc.deleteFormField(name); it.buildNote = "Took \"$name\" out of the form. Undo with Ctrl+Z."; it.buildPicked = null }
            catch (e: IllegalArgumentException) { it.buildError = e.message }
        }
    }

    /** Moves or resizes the chosen field's box to [rect] (fractions of its page). */
    fun moveBuildField(rect: leaf.pdf.PageRect) {
        val t = active ?: return; val (name, spot) = t.buildPicked ?: return
        t.buildNote = null; t.buildError = null
        guarded("move the form field", "Moving the form field", tab = t) {
            try { it.doc.moveFormField(name, spot, rect) } catch (e: IllegalArgumentException) { it.buildError = e.message }
        }
    }

    /** Moves field [name] one place earlier ([delta] -1) or later (+1) in the Tab order of the page being read. */
    fun moveBuildOrder(name: String, delta: Int) {
        val t = active ?: return
        val order = t.buildOrder.toMutableList(); val i = order.indexOf(name)
        val j = i + delta
        if (i < 0 || j !in order.indices) return
        order.add(j, order.removeAt(i))
        val page = t.buildOrderPage
        guarded("change the tab order", "Changing the tab order", tab = t) { it.doc.setFormTabOrder(page, order) }
    }

    // ---- Pictures on the page (F021) ----
    val imagesOpen: Boolean get() = active?.imagesOpen ?: false
    /** True while the pictures on the pages are outlined and a click chooses one (the panel is shown, not folded away). */
    val imagesEditing: Boolean get() = active?.let { it.imagesOpen && !it.panelHidden } ?: false
    var imagesAfterOpen = false

    /** Opens the Pictures on the page panel for the shown file. Returns false when a file must be chosen first. */
    fun openImages(): Boolean {
        val t = active ?: run { imagesAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Images)) return true
        t.imagesOpen = true; t.imageNote = null; t.imageError = null; t.imagePicked = null; t.imageWords = null; t.imageSpots.clear()
        checkImageLimit(t)
        return true
    }
    fun closeImages() { val t = active; if (t != null) { t.imagesOpen = false; t.imageNote = null; t.imageError = null; t.imagePicked = null; t.imageWords = null; t.imageSpots.clear() }; imagesAfterOpen = false }

    /** Finds out (off the UI thread) whether the file's owner turned off copying, which also covers saving and reading its pictures. */
    private fun checkImageLimit(t: DocTab) {
        t.imageLimited = null
        val file = t.file
        Thread {
            val limited = t.doc.copyLimited || (file != null && runCatching { tools.copyLimited(file) }.getOrDefault(false))
            javax.swing.SwingUtilities.invokeLater { t.imageLimited = limited }
        }.also { it.isDaemon = true }.start()
    }

    /** Reads the pictures page [page] draws (once, until the next change). Off the UI thread. */
    suspend fun loadImages(tab: DocTab, page: Int) {
        if (tab.imageSpots.containsKey(page)) return
        try {
            val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.pageImages(page) }
            tab.imageSpots[page] = list
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { tab.imageSpots[page] = emptyList() }
    }

    fun pickImage(page: Int?, id: String? = null, goTo: Boolean = false) {
        val t = active ?: return
        val now = if (page != null && id != null) page to id else null
        t.imagePicked = if (t.imagePicked == now) null else now
        t.imageNote = null; t.imageError = null; t.imageWords = null
        if (goTo && now != null) goToPage(now.first)
    }

    internal val limitedSentence = "The person who made this file turned off copying, so its pictures cannot be saved or read. Open the file with its owner password to do that."

    /** Saves the chosen picture as [file] (a JPEG stays the page's own JPEG, anything else becomes a PNG). */
    fun saveImageAs(file: File) {
        val t = active ?: return; val pick = t.imagePicked ?: return
        t.imageNote = null; t.imageError = null
        if (t.imageLimited == true) { t.imageError = limitedSentence; return }
        background("Saving the picture", onError = { t.imageError = it.message ?: "Leaf could not save the picture." }) {
            val out = t.doc.extractImage(pick.first, pick.second)
            val target = if (file.extension.equals(out.extension, true)) file else File(file.parentFile, file.nameWithoutExtension + "." + out.extension)
            target.writeBytes(out.bytes)
            t.imageNote = "Saved the picture as \"${target.name}\". The PDF was not changed."
        }
    }

    /** Swaps the chosen picture for the picture in [file] (fitted inside the same box). */
    fun swapImage(file: File) {
        val t = active ?: return; val pick = t.imagePicked ?: return
        t.imageNote = null; t.imageError = null
        // a JPEG goes in as it is (the engine keeps it a JPEG when its shape fits); other kinds are read and kept sharp as PNG
        val raw = if (file.extension.lowercase() in setOf("jpg", "jpeg")) runCatching { file.readBytes() }.getOrNull() else null
        val png = raw ?: PictureFiles.fromFile(file)
        if (png == null) { t.imageError = "Leaf cannot use that file. Leaf reads PNG, JPG, BMP, GIF and TIFF pictures."; return }
        guarded("swap the picture", "Swapping the picture", tab = t) {
            try { it.doc.replaceImage(pick.first, pick.second, png); it.imageNote = "Swapped the picture on page ${pick.first + 1}. It sits inside the same box. Undo with Ctrl+Z." }
            catch (e: IllegalArgumentException) { it.imageError = e.message }
        }
    }

    fun takeOffImage() {
        val t = active ?: return; val pick = t.imagePicked ?: return
        t.imageNote = null; t.imageError = null
        guarded("take the picture off", "Taking the picture off", tab = t) {
            try { it.doc.deleteImage(pick.first, pick.second); it.imageNote = "Took the picture off page ${pick.first + 1}. Undo with Ctrl+Z." }
            catch (e: IllegalArgumentException) { it.imageError = e.message }
        }
    }

    /** Reads the words in the chosen picture (Tesseract, English), in the background. */
    fun readImageWords() {
        val t = active ?: return; val pick = t.imagePicked ?: return
        t.imageNote = null; t.imageError = null; t.imageWords = null
        if (t.imageLimited == true) { t.imageError = limitedSentence; return }
        t.imageReading = true
        background("Reading the words in the picture", onError = { t.imageReading = false; t.imageError = it.message ?: "Leaf could not read the picture." }) {
            val pic = t.doc.extractImage(pick.first, pick.second)
            val said = tools.readPictureText(pic.bytes, listOf("eng"))
            t.imageWords = said; t.imageReading = false
            if (said.isBlank()) t.imageNote = "Leaf found no words in this picture."
        }
    }

    fun copyImageWords() {
        val t = active ?: return; val w = t.imageWords?.takeIf { it.isNotBlank() } ?: return
        try { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(w), null) } catch (_: Exception) { t.imageError = "Windows would not let Leaf use the clipboard just now. Try again." }
    }

    // ---- Erase text and whiteout (F022) ----
    val eraseOpen: Boolean get() = active?.eraseOpen ?: false
    /** True while a drag on a page erases or covers (the panel is shown, not folded away); the pages' own links do not open then. */
    val eraseEditing: Boolean get() = active?.let { it.eraseOpen && !it.panelHidden } ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var eraseAfterOpen = false

    /** Opens the Erase text or whiteout panel for the shown file. Returns false when a file must be chosen first. */
    fun openErase(mode: Int? = null): Boolean {
        val t = active ?: run { eraseAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Erase)) return true
        t.eraseOpen = true; t.eraseNote = null; t.eraseError = null
        if (mode != null) t.eraseMode = mode
        return true
    }
    fun closeErase() { val t = active; if (t != null) { t.eraseOpen = false; t.eraseNote = null; t.eraseError = null }; eraseAfterOpen = false }

    /** A box dragged on [page] (fractions of the page as shown): takes the words under it out, or covers it, by the panel's choice. */
    fun eraseBox(page: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val t = active ?: return
        t.eraseNote = null; t.eraseError = null
        val rect = leaf.pdf.PageRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))
        val words = t.eraseMode == 0; val white = t.eraseWhite
        guarded(if (words) "erase the words" else "cover the box", if (words) "Erasing the words" else "Covering the box", tab = t) {
            try {
                if (words) {
                    val said = it.doc.eraseText(page, rect)
                    val shown = if (said.length > 50) said.take(47) + "..." else said
                    it.eraseNote = "Took out \"$shown\" on page ${page + 1}. Undo with Ctrl+Z."
                } else {
                    it.doc.whiteout(page, rect, if (white) 0xFFFFFF else null)
                    it.eraseNote = "Covered a box on page ${page + 1}. The words under it are still in the file. Undo with Ctrl+Z."
                }
            } catch (e: IllegalArgumentException) { it.eraseError = e.message }
        }
    }

    // ---- Add or edit links (F023) ----
    val linksOpen: Boolean get() = active?.linksOpen ?: false
    /** True while link boxes are drawn on the pages and a click picks one (the panel is shown, not folded away); the pages' own links do not open then. */
    val linksEditing: Boolean get() = active?.let { it.linksOpen && !it.panelHidden } ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var linksAfterOpen = false

    /** Opens the Add or edit links panel for the shown file. Returns false when a file must be chosen first. */
    fun openLinks(): Boolean {
        val t = active ?: run { linksAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Links)) return true
        t.linksOpen = true; t.linkNote = null; t.linkError = null; t.linkPicked = null
        return true
    }
    fun closeLinks() { val t = active; if (t != null) { t.linksOpen = false; t.linkNote = null; t.linkError = null; t.linkPicked = null }; linksAfterOpen = false }

    /** Reads the real link boxes (after every edit). */
    suspend fun loadLinks(tab: DocTab) {
        try { tab.linkSpots = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.linkSpots() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { tab.linkSpots = null }
    }

    /** The place a link will go to, as typed: an address or a page number (1-based). Null with [DocTab.linkError] set when it is not usable yet. */
    private fun linkTarget(t: DocTab): Pair<String?, Int?>? {
        if (t.linkKind == 0) {
            if (t.linkAddress.isBlank()) { t.linkError = "Type the web or email address first."; return null }
            return t.linkAddress to null
        }
        val n = pageCountNow()
        val p = t.linkPage.trim().toIntOrNull()
        if (p == null || p !in 1..n) { t.linkError = if (t.linkPage.isBlank()) "Type the page number to jump to first." else "Type a page number from 1 to $n."; return null }
        return null to (p - 1)
    }

    fun linkPageHere() { val t = active ?: return; t.linkKind = 1; t.linkPage = "${t.currentPage + 1}"; t.linkError = null }

    /** A box dragged on [page] (fractions of the page as shown): makes a link there to the target in the panel. */
    fun addLinkBox(page: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val t = active ?: return
        t.linkNote = null; t.linkError = null
        val (uri, dest) = linkTarget(t) ?: return
        guarded("add the link", "Adding the link", tab = t) {
            try {
                it.doc.addLink(page, leaf.pdf.PageRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f)), uri, dest)
                it.linkPicked = null
                it.linkNote = "Link added on page ${page + 1}. Click it to change where it goes. Undo with Ctrl+Z."
            } catch (e: IllegalArgumentException) { it.linkError = e.message }
        }
    }

    fun pickLink(id: String?, goTo: Boolean = false) {
        val t = active ?: return
        t.linkPicked = if (t.linkPicked == id) null else id; t.linkError = null
        val spot = t.linkSpots?.firstOrNull { it.id == id }
        if (t.linkPicked != null && spot != null) {
            // show where it goes in the form, so changing it is a small edit
            if (spot.uri != null) { t.linkKind = 0; t.linkAddress = spot.uri!! } else if (spot.destPage != null) { t.linkKind = 1; t.linkPage = "${spot.destPage!! + 1}" }
            if (goTo) goToPage(spot.page)
        }
    }

    /** Points the chosen link at the target in the panel. */
    fun changePickedLink() {
        val t = active ?: return
        val id = t.linkPicked ?: return
        t.linkNote = null; t.linkError = null
        val (uri, dest) = linkTarget(t) ?: return
        guarded("change the link", "Changing the link", tab = t) {
            try { it.doc.changeLink(id, uri, dest); it.linkPicked = null; it.linkNote = "Link changed. Undo with Ctrl+Z." }
            catch (e: IllegalArgumentException) { it.linkError = e.message }
        }
    }

    fun deletePickedLink() {
        val t = active ?: return
        val id = t.linkPicked ?: return
        t.linkNote = null; t.linkError = null
        guarded("take the link off", "Taking the link off", tab = t) {
            try { it.doc.deleteLink(id); it.linkPicked = null; it.linkNote = "Link taken off. The words under it are untouched. Undo with Ctrl+Z." }
            catch (e: IllegalArgumentException) { it.linkError = e.message }
        }
    }

    // ---- Crop and resize pages (F039) ----
    val sizeOpen: Boolean get() = active?.sizeOpen ?: false
    /** Set when the command is used with no file open: the panel opens as soon as the chosen file is open. */
    var sizeAfterOpen = false

    /** Opens the Crop and resize pages panel for the shown file; [part] 0 crop, 1 resize. Returns false when a file must be chosen first. */
    fun openSize(part: Int? = null): Boolean {
        val t = active ?: run { sizeAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Size)) return true
        t.sizeOpen = true; t.sizeNote = null
        if (part != null) t.sizeForm.part = part
        return true
    }
    /** Opens the panel with only [pages] (zero-based) chosen, from a page's right-click menu or the Organise screen. */
    fun openSizeFor(pages: Collection<Int>) {
        if (pages.isEmpty() || !openSize(0)) return
        val t = active ?: return
        t.sizeForm.rangeMode = 3
        t.sizeForm.rangeText = pages.sorted().joinToString(", ") { "${it + 1}" }
    }
    fun closeSize() { val t = active; if (t != null) { t.sizeOpen = false; t.sizeNote = null }; sizeAfterOpen = false }

    /** Reads which pages have hidden edges (after every edit). */
    suspend fun loadSize(tab: DocTab) {
        try { tab.sizeFound = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.croppedPages() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { tab.sizeFound = null }
    }

    fun sizePages(t: DocTab): leaf.pdf.RangeResult = pageChoice(t, t.sizeForm.rangeMode, t.sizeForm.rangeText)

    private fun applySize(what: String, label: String, done: (Int) -> String, run: (DocTab, List<Int>) -> Int) {
        val t = active ?: return
        val pages = (sizePages(t) as? leaf.pdf.RangeResult.Pages)?.pages ?: return
        if (pages.isEmpty()) return
        guarded(what, label, tab = t) { val n = run(it, pages); it.sizeNote = done(n) + " Undo with Ctrl+Z, or use Save to keep it in the file." }
    }
    fun cropByMargins() {
        val t = active ?: return; val m = t.sizeForm.margins() ?: return
        applySize("crop the pages", "Cropping the pages", { "Cut the edges of ${pagesWord(it)}. Nothing was deleted: Bring the edges back undoes it, even after saving." }) { tab, p -> tab.doc.cropPages(m, p); p.size }
    }
    fun cropToContent() {
        val t = active ?: return; val pad = leaf.pdf.mmToPoints(t.sizeForm.padding() ?: return)
        applySize("trim the empty edges", "Trimming the empty edges", { if (it == 0) "Nothing to trim: every chosen page is empty or already fits its contents." else "Trimmed the empty edges of ${pagesWord(it)}. Nothing was deleted: Bring the edges back undoes it, even after saving." }) { tab, p -> tab.doc.cropToContent(p, pad) }
    }
    fun resetEdges() {
        applySize("bring the edges back", "Bringing the edges back", { if (it == 0) "None of the chosen pages was cropped." else "Brought the edges back on ${pagesWord(it)}." }) { tab, p -> tab.doc.resetCrop(p) }
    }
    fun resizeChosen() {
        val t = active ?: return; val spec = t.sizeForm.resizeSpec() ?: return
        applySize("change the paper size", "Changing the paper size", { "Changed the paper size of ${pagesWord(it)}." }) { tab, p -> tab.doc.resizePages(spec, p); p.size }
    }

    // ---- Redact (F065) ----
    val redactOpen: Boolean get() = active?.redactOpen ?: false
    var redactAfterOpen = false
    private var nextMarkId = 1
    private val redactStop = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Opens the Redact panel for the shown file; with no file open, [redactAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openRedact(): Boolean {
        val t = active ?: run { redactAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Redact)) return true
        t.redactOpen = true; t.redactDone = null
        if (ocrLanguages.isEmpty()) ocrLanguages = try { tools.ocrLanguages() } catch (_: Exception) { emptyList() }
        return true
    }
    /** Closes the panel. The marked areas are kept in the tab until the copy is made or they are cleared. */
    fun closeRedact() { val t = active; if (t != null && t.redactProgress == null) t.redactOpen = false; redactAfterOpen = false }

    /** Marks a box on [page] (page fractions). A click or a speck smaller than a few points is ignored. */
    fun addRedaction(page: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val t = active ?: return; val d = doc ?: return
        val size = d.view.pageSize(page)
        if ((right - left) * size.widthPt < 3f || (bottom - top) * size.heightPt < 3f) return
        if (t.redactMarks.isEmpty() || t.redactRevision != revision) { t.redactMarks.clear(); t.redactRevision = revision }
        t.redactDone = null; t.redactNote = null
        t.redactMarks += RedactMark(nextMarkId++, page, left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))
    }
    fun removeRedaction(id: Int) { active?.redactMarks?.removeAll { it.id == id } }
    /** Takes every marked area off one page. */
    fun removePageRedactions(page: Int) { active?.redactMarks?.removeAll { it.page == page } }
    fun clearRedactions() { val t = active ?: return; t.redactMarks.clear(); t.redactNote = null }

    /** Finds [DocTab.redactFind] on every page and marks each match. */
    fun markMatches(wait: Boolean = false) {
        val t = active ?: return; val d = t.doc
        val q = t.redactFind.trim().ifEmpty { return }
        if (t.redactMarks.isEmpty() || t.redactRevision != revision) { t.redactMarks.clear(); t.redactRevision = revision }
        background("Looking for \"$q\"", wait, onError = { message = Message("Could not search", it.message ?: "Unknown problem", true) }) {
            var matches = 0; val pages = java.util.TreeSet<Int>(); val found = ArrayList<RedactMark>()
            for (p in 0 until d.view.pageCount) {
                for (m in d.view.search(p, q).matches) {
                    matches++; pages += p
                    for (r in mergeRects(m.rects.map { floatArrayOf(it.left, it.top, it.right, it.bottom) })) found += RedactMark(nextMarkId++, p, r[0].coerceIn(0f, 1f), r[1].coerceIn(0f, 1f), r[2].coerceIn(0f, 1f), r[3].coerceIn(0f, 1f))
                }
            }
            // a second press must not stack the same boxes on top of the first
            found.removeAll { f -> t.redactMarks.any { e -> e.page == f.page && e.left <= f.left + 0.002f && e.top <= f.top + 0.002f && e.right >= f.right - 0.002f && e.bottom >= f.bottom - 0.002f } }
            t.redactMarks += found; t.redactDone = null
            t.redactNote = if (matches == 0) "No matches. If this PDF is a scan (pictures of paper), run Scan to text first, or drag boxes by hand."
                           else "Marked $matches match${if (matches == 1) "" else "es"} on ${pages.size} page${if (pages.size == 1) "" else "s"}. Look at each box on the page before you make the copy."
            message = null
        }
    }

    /** Joins letter boxes that touch into one box per word or line, so a match is one mark and not one per letter. */
    private fun mergeRects(rects: List<FloatArray>): List<FloatArray> {
        val out = rects.map { it.copyOf() }.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            loop@ for (i in out.indices) for (j in i + 1 until out.size) {
                val a = out[i]; val b = out[j]
                val g = 0.08f * maxOf(a[2] - a[0], a[3] - a[1], b[2] - b[0], b[3] - b[1])
                if (a[0] - g <= b[2] && b[0] - g <= a[2] && a[1] - g <= b[3] && b[1] - g <= a[3]) {
                    out[i] = floatArrayOf(minOf(a[0], b[0]), minOf(a[1], b[1]), maxOf(a[2], b[2]), maxOf(a[3], b[3])); out.removeAt(j); changed = true; break@loop
                }
            }
        }
        return out
    }

    /** The languages used to read the redrawn pages again (the ones ticked on the Scan to text page, English at first). */
    fun redactLanguages(): List<String> = ocrLanguages.map { it.code }.filter { it in ocrChosen }.ifEmpty { listOf("eng") }
    fun redactLanguageNames(): String = redactLanguages().joinToString(", ") { c -> ocrLanguages.firstOrNull { it.code == c }?.name ?: c }

    /** The redacted copy: named after the file, next to it (or in Documents for a file-less working copy), never over a file that exists. */
    fun redactTarget(t: DocTab): File? {
        val dir = t.file?.parentFile ?: File(System.getProperty("user.home"), "Documents").takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        val base = t.doc.sourceName.removeSuffix(".pdf").removeSuffix(".PDF") + " (redacted)"
        var f = File(dir, "$base.pdf"); var n = 2
        while (f.exists()) f = File(dir, "$base $n.pdf").also { n++ }
        return f
    }

    fun stopRedact() { redactStop.set(true) }

    /** Makes the redacted copy in the background from the open document (including unsaved changes). The open document and its file are never changed. */
    fun applyRedactions(wait: Boolean = false, target: File? = null) {
        val t = active ?: return
        val marks = t.redactMarks.toList()
        if (marks.isEmpty() || t.redactRevision != revision) return
        val to = target ?: redactTarget(t) ?: return
        val boxes = marks.map { leaf.pdf.RedactBox(it.page, it.left, it.top, it.right, it.bottom) }
        val options = leaf.pdf.RedactOptions(200, t.redactKeepText, redactLanguages(), t.redactClear)
        redactStop.set(false); t.redactDone = null
        t.redactProgress = 0 to boxes.map { it.page }.distinct().size
        background("Blacking out ${boxes.size} area${if (boxes.size == 1) "" else "s"}", wait, onError = {
            t.redactProgress = null
            message = if (it is java.util.concurrent.CancellationException) Message("Stopped", "Nothing was saved and your file was not changed.", false)
                      else Message("Could not redact", it.message ?: "Unknown problem", true)
        }) {
            val dir = java.nio.file.Files.createTempDirectory("leaf-redact").toFile()
            try {
                val snapshot = File(dir, "source.pdf")
                t.doc.saveCopy(snapshot)
                val r = tools.redact(snapshot, boxes, options, to, onProgress = { d, n -> t.redactProgress = d to n }, cancelled = { redactStop.get() })
                t.redactDone = RedactDone(to, r); message = null
            } finally { t.redactProgress = null; dir.deleteRecursively() }
        }
    }

    /** Opens the redacted copy in a new tab and closes the panel on the one it came from. */
    fun openRedacted(file: File) { closeRedact(); open(file) }

    // ---- Sign (F033): signatures are kept on this PC (only the real app gives a store; tests keep them in memory) ----
    val signatures = androidx.compose.runtime.mutableStateListOf<SavedSignature>().also { l -> signStore?.list()?.let { l.addAll(it) } }
    val signOpen: Boolean get() = active?.signOpen ?: false
    var signAfterOpen = false

    /** Opens the Sign panel for the shown file; with no file open, [signAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openSign(): Boolean {
        val t = active ?: run { signAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Sign)) return true
        t.signOpen = true
        return true
    }
    fun closeSign() { val t = active; if (t != null) { t.signOpen = false; t.signChosen = null; t.pictureSelected = null; t.pictureGhost = null }; signAfterOpen = false }
    fun chooseSignature(id: String?) { val t = active ?: return; t.signChosen = id; if (id != null) { t.pictureSelected = null; t.cropKeep = null } }

    /** Reads the pictures of [tab] again (after every edit) so a placed signature can be picked up and moved. */
    suspend fun loadPictures(tab: DocTab) {
        try {
            tab.pictures = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.view.allNotes().filter { it.kind == leaf.pdf.NoteKind.Picture } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { tab.pictures = emptyList() }
    }
    fun selectPicture(id: String?) { val t = active ?: return; if (t.pictureSelected != id) t.cropKeep = null; t.pictureSelected = id; if (id != null) { t.signChosen = null; t.pictureChosen = null } }

    /** F020: moves the picked picture or text box by [dxPt], [dyPt] points (as shown on the page). False when nothing is picked. */
    fun nudgePicked(dxPt: Float, dyPt: Float): Boolean {
        val t = active ?: return false
        val id = t.pictureSelected ?: t.selectedNote ?: return false
        val n = t.doc.view.allNotes().firstOrNull { it.id == id } ?: return false
        if (n.kind != leaf.pdf.NoteKind.Picture && n.kind != leaf.pdf.NoteKind.Text) return false
        if (busy != null) return true // still moving: the key is used, nothing piles up
        val size = t.doc.view.pageSize(n.page)
        val r = n.bounds; val w = r.right - r.left; val h = r.bottom - r.top
        val left = (r.left + dxPt / size.widthPt).coerceIn(0f, 1f - w); val top = (r.top + dyPt / size.heightPt).coerceIn(0f, 1f - h)
        val to = leaf.pdf.PageRect(left, top, left + w, top + h)
        if (n.kind == leaf.pdf.NoteKind.Picture) movePicture(n, to, null) else moveTextBox(n, to)
        return true
    }

    /** F020: turns the picked picture by [degrees] (clockwise), at the same size. */
    fun tiltSelectedPicture(degrees: Float) {
        val t = active ?: return
        val id = t.pictureSelected ?: return
        t.cropKeep = null
        guarded("turn the picture", "Turning the picture") { it.doc.tiltPicture(id, degrees) }
    }

    /** Moves or resizes a placed picture to [rect] as one undoable edit; its new place is drawn at once, until the new page picture arrives. */
    fun movePicture(n: leaf.pdf.NoteInfo, rect: leaf.pdf.PageRect, png: ByteArray?) {
        val t = active ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        t.pictureGhost = PictureGhost(n.id, n.page, rect, png, t.doc.revision + 1)
        guarded("move the picture", "Moving the picture", soft = true) { it.doc.moveNote(n.id, rect) }
    }

    // ---- Default PDF app (F083) ----
    /** Whether Windows opens PDFs with Leaf; null until it has been read (Settings reads it when it opens and after each button). */
    var pdfAppStatus by androidx.compose.runtime.mutableStateOf<DefaultPdfStatus?>(null)
    /** A plain sentence about the last thing done or refused, or null. */
    var pdfAppNote by androidx.compose.runtime.mutableStateOf<String?>(null)

    suspend fun loadPdfAppStatus() {
        try { pdfAppStatus = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { pdfApp.status() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { pdfAppStatus = null }
    }

    /** Lists Leaf with Windows as a PDF program, then opens Windows' own page for the last click ("Set default"). */
    fun makePdfApp(wait: Boolean = false, openPage: Boolean = true) {
        pdfAppNote = null
        background("Adding Leaf to the programs Windows offers for PDFs", wait, onError = { pdfAppNote = it.message ?: "That did not work." }) {
            pdfApp.register()
            pdfAppStatus = pdfApp.status()
            pdfAppNote = if (pdfAppStatus == DefaultPdfStatus.Default) "Windows already opens PDFs with Leaf."
                else "Leaf is now in the list. Windows needs one click from you to make it the default: on the page that opened, find Leaf and press \"Set default\"."
            if (openPage && pdfAppStatus != DefaultPdfStatus.Default) {
                try { pdfApp.openWindowsPage() } catch (e: Exception) { pdfAppNote += " Windows' page could not be opened from here: open Settings, then Apps, then Default apps." }
            }
        }
    }

    /** Opens Windows' default apps page without changing anything. */
    fun openWindowsDefaultApps() {
        pdfAppNote = null
        try { pdfApp.openWindowsPage() } catch (e: Exception) { pdfAppNote = e.message }
    }

    /** Takes Leaf out of the list of PDF programs. Another program then becomes the default by itself, or Windows asks next time. */
    fun forgetPdfApp(wait: Boolean = false) {
        pdfAppNote = null
        background("Taking Leaf out of the PDF programs list", wait, onError = { pdfAppNote = it.message ?: "That did not work." }) {
            pdfApp.unregister()
            pdfAppStatus = pdfApp.status()
            pdfAppNote = "Leaf is no longer listed. Your PDF files and Leaf's settings were not touched."
        }
    }

    // ---- Stamps (F015): ready-made ones are drawn on demand, the person's own are kept on this PC (tests keep them in memory) ----
    val stamps = androidx.compose.runtime.mutableStateListOf<SavedStamp>().also { l -> stampStore?.list()?.let { l.addAll(it) } }
    val stampsOpen: Boolean get() = active?.stampsOpen ?: false
    var stampsAfterOpen = false

    /** Opens the Stamps panel for the shown file. Returns false when a file must be chosen first. */
    fun openStamps(): Boolean {
        val t = active ?: run { stampsAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Stamps)) return true
        t.stampsOpen = true
        return true
    }
    fun closeStamps() { val t = active; if (t != null) { t.stampsOpen = false; t.stampChosen = null; t.pictureSelected = null; t.pictureGhost = null }; stampsAfterOpen = false }
    fun chooseStamp(id: String?) { val t = active ?: return; t.stampChosen = if (t.stampChosen == id) null else id; if (t.stampChosen != null) { t.pictureSelected = null; t.cropKeep = null } }

    /** The picture of the chosen stamp now (so the date is today's), or null when nothing is chosen. */
    fun stampPng(t: DocTab): ByteArray? {
        val id = t.stampChosen ?: return null
        return when {
            id.startsWith("b:") -> StampImages.builtIn.getOrNull(id.drop(2).toIntOrNull() ?: -1)?.let { StampImages.make(it.words, it.rgb, t.stampDate) }
            id.startsWith("s:") -> stamps.firstOrNull { it.id == id.drop(2) }?.let { StampImages.make(it.words, it.rgb, t.stampDate) }
            else -> null
        }
    }

    /** Keeps the typed words as a stamp of one's own and chooses it. False (with a message) when it could not be kept. */
    fun saveStamp(): Boolean {
        val t = active ?: return false
        val words = t.stampWords.trim().replace(Regex("\\s+"), " ")
        if (words.isEmpty()) return false
        val s = try { stampStore?.add(words, t.stampInk) ?: SavedStamp("mem-" + System.nanoTime(), words, t.stampInk) }
        catch (e: Exception) { message = Message("Could not keep the stamp", e.message ?: "Leaf could not write to its data folder.", true); return false }
        stamps.add(s); t.stampChosen = "s:${s.id}"; t.stampWords = ""; t.pictureSelected = null
        return true
    }
    fun deleteStamp(id: String) {
        stampStore?.delete(id); stamps.removeAll { it.id == id }
        tabs.forEach { if (it.stampChosen == "s:$id") it.stampChosen = null }
    }

    // ---- Add picture (F020) ----
    val addPictureOpen: Boolean get() = active?.addPictureOpen ?: false
    var pictureAfterOpen = false

    /** Opens the Add picture panel for the shown file; with no file open, [pictureAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openAddPicture(): Boolean {
        val t = active ?: run { pictureAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Picture)) return true
        t.addPictureOpen = true; t.pictureNote = null
        return true
    }
    fun closeAddPicture() {
        val t = active
        if (t != null) { t.addPictureOpen = false; t.pictureChosen = null; t.pictureSelected = null; t.pictureGhost = null; t.cropKeep = null; t.pictureNote = null }
        pictureAfterOpen = false
    }

    /** Reads a picture file and gets it ready to place. Says in plain words when the file is not a picture Leaf can read. */
    fun chooseAddPicture(file: File) {
        val t = active ?: return
        val png = PictureFiles.fromFile(file)
        if (png == null) { t.pictureNote = "Leaf could not read ${file.name} as a picture. Try a PNG or JPEG file."; return }
        t.pictureNote = null; t.pictureSelected = null; t.cropKeep = null
        t.pictureChosen = ChosenPicture(png)
    }

    /** Turns the picked picture a quarter turn, right (clockwise) or left, as one undoable step. */
    fun turnSelectedPicture(right: Boolean) {
        val t = active ?: return
        val id = t.pictureSelected ?: return
        t.cropKeep = null
        guarded("turn the picture", "Turning the picture") { it.doc.changePicture(id, if (right) 1 else -1, null) }
    }

    /** Starts cropping the picked picture: nothing is trimmed yet. */
    fun startCrop() { val t = active ?: return; if (t.pictureSelected != null) t.cropKeep = leaf.pdf.PageRect(0f, 0f, 1f, 1f) }
    fun cancelCrop() { active?.cropKeep = null }

    /** Sets how much to trim from one side (0 to 80 per cent), keeping at least a tenth of the picture on each axis. */
    fun trimCrop(side: CropSide, percent: Float) {
        val t = active ?: return
        val k = t.cropKeep ?: return
        val f = (percent / 100f).coerceIn(0f, 0.8f)
        t.cropKeep = when (side) {
            CropSide.Left -> leaf.pdf.PageRect(f.coerceAtMost(k.right - 0.1f), k.top, k.right, k.bottom)
            CropSide.Right -> leaf.pdf.PageRect(k.left, k.top, (1f - f).coerceAtLeast(k.left + 0.1f), k.bottom)
            CropSide.Top -> leaf.pdf.PageRect(k.left, f.coerceAtMost(k.bottom - 0.1f), k.right, k.bottom)
            CropSide.Bottom -> leaf.pdf.PageRect(k.left, k.top, k.right, (1f - f).coerceAtLeast(k.top + 0.1f))
        }
    }

    /** F020: the crop outline after dragging [handle] by [dx], [dy] (fractions of the picture) from where it was when the drag began ([start]). */
    fun dragCrop(start: leaf.pdf.PageRect, handle: CropHandle, dx: Float, dy: Float) {
        val t = active ?: return
        if (t.cropKeep == null) return
        t.cropKeep = CropHandle.moved(start, handle, dx, dy)
    }

    /** Cuts the picked picture down to the part chosen, as one undoable step. */
    fun applyCrop() {
        val t = active ?: return
        val id = t.pictureSelected ?: return
        val keep = t.cropKeep ?: return
        t.cropKeep = null
        if (keep.left == 0f && keep.top == 0f && keep.right == 1f && keep.bottom == 1f) return
        guarded("crop the picture", "Cropping the picture") { it.doc.changePicture(id, 0, keep) }
    }

    /** Takes the picked signature off the page (one undoable step). */
    fun deleteSelectedPicture() {
        val t = active ?: return
        val n = t.pictures?.firstOrNull { it.id == t.pictureSelected } ?: return
        t.pictureSelected = null
        deleteNote(n)
    }

    /** Keeps a new signature picture and chooses it, ready to place. False (with a message) when it could not be kept. */
    fun saveSignature(png: ByteArray): Boolean {
        val s = try { signStore?.add(png) ?: SavedSignature("mem-" + System.nanoTime(), java.io.File.createTempFile("sig", ".png").also { it.writeBytes(png); it.deleteOnExit() }) }
        catch (e: Exception) { message = Message("Could not keep the signature", e.message ?: "Leaf could not write to its data folder.", true); return false }
        signatures.add(s); active?.signChosen = s.id
        return true
    }
    fun deleteSignature(id: String) {
        signStore?.delete(id); signatures.removeAll { it.id == id }
        tabs.forEach { if (it.signChosen == id) it.signChosen = null }
    }

    /** What a click on the page would put down now: the chosen signature (Sign panel) or the chosen picture (Add picture panel), or null. [key] changes when the choice does. */
    class Placing(val key: String, val png: ByteArray, val label: String)
    fun placing(t: DocTab): Placing? = when {
        t.signOpen -> signatures.firstOrNull { it.id == t.signChosen }?.let { Placing(it.id, it.png(), "Signature") }
        t.stampsOpen -> stampPng(t)?.let { Placing(t.stampChosen + (if (t.stampDate) "+date" else ""), it, "Stamp") }
        t.addPictureOpen -> t.pictureChosen?.let { Placing("picture-" + System.identityHashCode(it), it.png, "Picture") }
        else -> null
    }

    fun placeSignature(page: Int, rect: leaf.pdf.PageRect) = placeChosen(page, rect)

    /** Puts the chosen signature or picture at [rect] (page fractions) of [page] as one undoable edit; it shows at once until the new picture arrives. */
    fun placeChosen(page: Int, rect: leaf.pdf.PageRect) {
        val t = active ?: return
        val what = placing(t) ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val note = leaf.pdf.Note.Picture(page, rect, what.png, what.label)
        t.pendingNotes.add(PendingNote(note, t.doc.revision + 1))
        t.signChosen = null; t.pictureChosen = null; t.stampChosen = null // put down, so the next click picks it up to move it
        guarded("place the ${what.label.lowercase()}", "Adding the ${what.label.lowercase()}", soft = true) {
            it.doc.addNotes(listOf(note))
            it.pictureSelected = it.doc.view.allNotes().lastOrNull { n -> n.kind == leaf.pdf.NoteKind.Picture }?.id
        }
    }

    // ---- Fill in form (F029) ----
    val formOpen: Boolean get() = active?.formOpen ?: false
    /** Set by the Home card when no file is open yet: the panel opens as soon as the chosen file is open. */
    var formAfterOpen = false
    /** True while a form field is being typed or its choices are open, so tool letters and Esc are left to the field. */
    val formEditing: Boolean get() = active?.let { it.formEdit != null || it.formChoice != null } ?: false

    /** Opens the form panel for the shown file; with no file open, [formAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openForm(): Boolean {
        val t = active ?: run { formAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Form)) return true
        t.formOpen = true
        return true
    }
    fun closeForm() { val t = active; if (t != null) { t.formOpen = false; t.formEdit = null; t.formChoice = null; t.chosenField = null }; formAfterOpen = false }

    /** Reads the fields of [tab] again (after every edit) so the panel and the page tint are current. */
    suspend fun loadForm(tab: DocTab) {
        try {
            val all = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.view.formFields() }
            val boxes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tab.doc.view.signatureBoxes() }
            tab.formFields = all; tab.signatureBoxes = boxes; tab.formError = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            tab.formError = "Leaf could not read the form fields in this PDF."
        }
    }

    fun dropPendingField(p: PendingField) { active?.formPending?.remove(p) }

    /** What a click on place [spot] of [f] does: type in a text field, tick a box, pick a radio choice, or open the choices. */
    fun clickField(f: leaf.pdf.FormField, spot: Int) {
        val t = active ?: return
        if (f.readOnly) return
        t.chosenField = f.name
        t.formChoice = null
        when (f.kind) {
            leaf.pdf.FieldKind.Text -> t.formEdit = FormEdit(f.name, spot)
            leaf.pdf.FieldKind.Check -> fillField(f, if (f.values.isEmpty()) listOf(f.spots[spot].choice ?: "Yes") else emptyList())
            leaf.pdf.FieldKind.Radio -> f.spots[spot].choice?.let { fillField(f, listOf(it)) }
            leaf.pdf.FieldKind.Dropdown, leaf.pdf.FieldKind.List -> { t.formEdit = null; t.formChoice = FormEdit(f.name, spot) }
            leaf.pdf.FieldKind.Signature -> signIntoBox(f.name)
        }
    }

    /** The "Fill in form" panel's list: scroll to the field and, for a text field, start typing in it. */
    fun goToField(f: leaf.pdf.FormField) {
        val t = active ?: return
        val s = f.spots.first()
        t.chosenField = f.name; t.formChoice = null
        scrollFraction = (s.bounds.top - 0.05f).coerceAtLeast(0f); scrollRequest = s.page
        t.formEdit = if (f.kind == leaf.pdf.FieldKind.Text && !f.readOnly) FormEdit(f.name, 0) else null
    }

    fun cancelField() { active?.formEdit = null }
    fun closeChoice() { active?.formChoice = null }

    /** Picks [option] in a dropdown (closes the list) or toggles it in a multi-select list (stays open). */
    fun chooseOption(f: leaf.pdf.FormField, option: String) {
        val t = active ?: return
        if (f.kind == leaf.pdf.FieldKind.List && f.multiSelect) fillField(f, if (option in f.values) f.values - option else f.values + option)
        else { t.formChoice = null; fillField(f, listOf(option)) }
    }

    /**
     * Saves the typed text of [edit]. An unchanged field writes nothing. [moveBy] of 1 or -1 goes on to the next or previous field (Tab).
     * A refusal (a locked field, text the field's font cannot draw) leaves the box open and says why, so nothing typed is lost.
     */
    fun saveField(edit: FormEdit, text: String, moveBy: Int = 0) {
        val t = active ?: return
        if (t.formEdit !== edit) return
        val fields = t.formFields ?: return
        val f = fields.firstOrNull { it.name == edit.name } ?: run { t.formEdit = null; return }
        val clean = if (f.multiline) text.trimEnd() else text.trim()
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Click outside the box again in a moment.", false); return }
        val unchanged = clean == (f.values.firstOrNull() ?: "")
        if (!unchanged) {
            t.doc.formValueProblem(f.name, listOf(clean))?.let { message = Message("This text cannot go in the field", it, true); return }
        }
        t.formEdit = null
        if (!unchanged) fillField(f, if (clean.isEmpty()) emptyList() else listOf(clean))
        if (moveBy != 0) {
            val order = orderedFields(fields)
            val i = order.indexOfFirst { it.name == f.name }
            val next = order.getOrNull(if (i < 0) 0 else (i + moveBy + order.size) % order.size)
            if (next != null) { t.chosenField = next.name; if (next.kind == leaf.pdf.FieldKind.Text) { t.formEdit = FormEdit(next.name, 0); goToField(next) } else goToField(next) }
        }
    }

    /** Writes [values] into [f] as one undoable edit. The value is drawn over the page at once, until the new picture arrives. */
    private fun fillField(f: leaf.pdf.FormField, values: List<String>) {
        val t = active ?: return
        t.formPending.removeAll { it.name == f.name }
        t.formPending.add(PendingField(f.name, values, t.doc.revision + 1))
        guarded("fill in the field", "Filling in the form", soft = true) { it.doc.setFormValue(f.name, values) }
    }

    // ---- Add notes (F011-F014): the tool and colours live in each tab, these act on the tab being shown ----
    /** What the page layer shows as "still the last picture": see [DocTab.softFrom]. */
    val softFrom: Int get() = active?.softFrom ?: -1
    val notesOpen: Boolean get() = active?.notesOpen ?: false
    /** The chosen tool while the panel is open, else null. */
    val noteTool: NoteTool? get() = active?.takeIf { it.notesOpen }?.noteTool
    /** Set by the Home card when no file is open yet: the panel opens as soon as the chosen file is open. */
    var notesAfterOpen = false

    /** Opens the notes panel for the shown file; with no file open, [notesAfterOpen] is set and the caller asks for a file. Returns false when a file must be chosen first. */
    fun openNotes(): Boolean {
        val t = active ?: run { notesAfterOpen = true; return false }
        settingsOpen = false; mergeOpen = false; splitOpen = false; compressOpen = false; ocrOpen = false; convertOpen = false; protectOpen = false; batchOpen = false; printOpen = false; organiseOpen = false
        if (!makeRoomFor(t, ToolPanel.Notes)) return true
        t.notesOpen = true
        return true
    }
    fun closeNotes() { flushInk(); val t = active; if (t != null) { t.notesOpen = false; t.noteTool = null }; notesAfterOpen = false }
    /** Choosing the tool that is already chosen puts it down again. Tools that are not built are ignored. */
    fun chooseTool(tool: NoteTool?) {
        val t = active ?: return
        if (tool != null && !tool.built) return
        if (tool == NoteTool.Stamp) { openStamps(); return } // stamps have their own panel
        flushInk(t)
        t.noteTool = if (tool == t.noteTool) null else tool
    }

    /** The characters of page [index] of [tab], kept per document version. Null if the page cannot be read. */
    suspend fun charsFor(tab: DocTab, index: Int): leaf.pdf.PageChars? {
        val rev = tab.doc.revision
        val key = "$rev:$index"
        tab.charCache[key]?.let { return it }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try { tab.doc.view.chars(index).also { if (tab.doc.revision == rev) tab.charCache[key] = it } } catch (e: Exception) { null }
        }
    }

    fun noTextToMark() {
        message = Message("This page is a picture", "There are no words here to mark. Use Draw or Shapes instead, or turn it into searchable text with Scan to text later.", false)
    }

    /** Writes a highlight, underline or strikethrough over [rects] of [page]; it shows at once and is saved as one step you can undo. */
    fun addMarkup(page: Int, kind: leaf.pdf.MarkupKind, rects: List<leaf.pdf.PageRect>) {
        val t = active ?: return
        if (rects.isEmpty()) return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val tool = NoteTool.entries.first { it.markup == kind }
        val note = leaf.pdf.Note.Markup(page, noteColourFor(t, tool), kind, rects)
        t.pendingNotes.add(PendingNote(note, t.doc.revision + 1))
        guarded("add the note", "Adding the ${tool.label.lowercase()}", soft = true) { it.doc.addNotes(listOf(note)) }
    }

    fun dropPending(p: PendingNote) { active?.pendingNotes?.remove(p) }

    // ---- Pen and shapes (F013) ----
    /** How long the pen can rest before the strokes drawn so far are written into the file. */
    private val INK_PAUSE_MS = 1500L

    /** One finished pen stroke. It shows at once and is written with the others drawn in the same burst (one Undo takes them all back). */
    fun addInkStroke(page: Int, points: List<leaf.pdf.PagePoint>) {
        val t = active ?: return
        val size = t.doc.view.pageSize(page)
        val thin = leaf.pdf.simplifyStroke(points, size.widthPt, size.heightPt)
        if (thin.size < 2) return
        t.inkBuffer.add(InkStroke(page, t.penColour, t.penWidth, thin))
        val token = t.inkToken.incrementAndGet()
        Thread { Thread.sleep(INK_PAUSE_MS); if (t.inkToken.get() == token) javax.swing.SwingUtilities.invokeLater { flushInk(t) } }.apply { isDaemon = true; name = "leaf-ink-wait" }.start()
    }

    /**
     * Writes the waiting pen strokes (if any) as one step, then runs [then]. Waits for other work to finish first. The strokes move to
     * [DocTab.pendingNotes] so they stay on screen until the page shows them from the file.
     */
    fun flushInk(tab: DocTab? = active, then: () -> Unit = {}) {
        val t = tab
        if (t == null || t.inkBuffer.isEmpty()) { then(); return }
        runWhenIdle {
            val strokes = t.inkBuffer.toList(); t.inkBuffer.clear()
            if (strokes.isEmpty() || t !in tabs) { then(); return@runWhenIdle }
            val notes = strokes.groupBy { Triple(it.page, it.colour, it.widthPt) }.map { (k, v) -> leaf.pdf.Note.Ink(k.first, k.second, v.map { it.points }, k.third) }
            notes.forEach { t.pendingNotes.add(PendingNote(it, t.doc.revision + 1)) }
            guarded("add the drawing", "Adding the drawing", soft = true, tab = t) { it.doc.addNotes(notes) }
            runWhenIdle(then) // Leaf is busy writing now, so this waits for that to end
        }
    }

    /** A line, arrow, rectangle or ellipse from [from] to [to] (page fractions), in the chosen colour and thickness. */
    fun addShape(page: Int, kind: leaf.pdf.ShapeKind, from: leaf.pdf.PagePoint, to: leaf.pdf.PagePoint) {
        val t = active ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        val filled = t.fillShape && (kind == leaf.pdf.ShapeKind.Rectangle || kind == leaf.pdf.ShapeKind.Ellipse)
        val note = leaf.pdf.Note.Shape(page, t.penColour, kind, from, to, t.penWidth, filled)
        t.pendingNotes.add(PendingNote(note, t.doc.revision + 1))
        guarded("add the shape", "Adding the shape", soft = true) { it.doc.addNotes(listOf(note)) }
    }

    // ---- Comments (F012) ----
    val noteEditing: Boolean get() = active?.let { it.commentEdit != null || it.textEdit != null } ?: false
    fun startComment(page: Int, at: leaf.pdf.PagePoint) { active?.let { it.commentEdit = CommentEdit(page, at, null); it.selectedNote = null } }
    fun openComment(n: leaf.pdf.NoteInfo) { active?.let { it.commentEdit = CommentEdit(n.page, null, n); it.selectedNote = n.id } }
    fun cancelComment() { active?.commentEdit = null }

    // ---- Text boxes (F014) ----
    fun startTextBox(page: Int, rect: leaf.pdf.PageRect) { active?.let { it.commentEdit = null; it.textEdit = TextEdit(page, rect, null); it.selectedNote = null } }
    fun openTextBox(n: leaf.pdf.NoteInfo) { active?.let { it.commentEdit = null; it.textEdit = TextEdit(n.page, n.bounds, n); it.selectedNote = n.id } }
    fun cancelTextBox() { active?.textEdit = null }

    /**
     * Writes the text box being typed. Empty text just closes it. If the text cannot be written (a script Leaf has no font for) or Leaf is
     * busy, the box stays open with its words and a message says why, so nothing typed is lost.
     */
    fun saveTextBox(edit: TextEdit, text: String) {
        val t = active ?: return
        if (t.textEdit !== edit) return
        val clean = text.trim()
        if (clean.isEmpty()) { t.textEdit = null; return }
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Click outside the box again in a moment.", false); return }
        t.doc.noteTextProblem(clean)?.let { message = Message("This text cannot go in a text box", it, true); return }
        t.textEdit = null
        val old = edit.note
        if (old == null) {
            val note = leaf.pdf.Note.TextBox(edit.page, t.penColour, edit.rect, clean, t.textSize)
            t.pendingNotes.add(PendingNote(note, t.doc.revision + 1))
            guarded("add the text box", "Adding the text box", soft = true) { it.doc.addNotes(listOf(note)) }
        } else if (clean != old.text) guarded("change the text", "Saving the text", soft = true) { it.doc.updateNoteText(old.id, clean) }
    }

    /** Saves the comment box: a new comment is added, an existing one gets its words changed. Blank text is ignored. */
    fun saveComment(text: String) {
        val t = active ?: return
        val e = t.commentEdit ?: return
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        t.commentEdit = null
        val old = e.note
        if (old == null) {
            val note = leaf.pdf.Note.Comment(e.page, t.penColour, e.at!!, clean)
            t.pendingNotes.add(PendingNote(note, t.doc.revision + 1))
            guarded("add the comment", "Adding the comment", soft = true) { it.doc.addNotes(listOf(note)) }
        } else guarded("change the comment", "Saving the comment", soft = true) { it.doc.updateNoteText(old.id, clean) }
    }

    /** Moves or resizes a text box that is on the page to [rect] (page fractions) as one undoable edit. The box grows downwards if its words need more room. */
    fun moveTextBox(n: leaf.pdf.NoteInfo, rect: leaf.pdf.PageRect) {
        val t = active ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        t.selectedNote = n.id
        guarded("move the text box", "Moving the text box", soft = true) { it.doc.moveNote(n.id, rect) }
    }

    /** Changes the size and/or colour of a text box that is on the page, as one undoable edit. */
    fun styleTextBox(n: leaf.pdf.NoteInfo, sizePt: Float?, colour: Int?) {
        val t = active ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        t.selectedNote = n.id
        guarded("change the text box", "Changing the text box", soft = true) { it.doc.styleTextBox(n.id, sizePt, colour) }
    }

    /** F020: turns a text box that is on the page a quarter turn, right (clockwise) or left, as one undoable edit. */
    fun turnTextBox(n: leaf.pdf.NoteInfo, right: Boolean) {
        val t = active ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        t.selectedNote = n.id
        guarded("turn the text box", "Turning the text box", soft = true) { it.doc.turnTextBox(n.id, if (right) 1 else -1) }
    }

    /** Removes a note; Undo brings it back. */
    fun deleteNote(n: leaf.pdf.NoteInfo) {
        val t = active ?: return
        if (busy != null) { message = Message("Leaf is busy", "Leaf is still ${(busy ?: "working").replaceFirstChar { it.lowercase() }}. Try again in a moment.", false); return }
        t.commentEdit = null; t.selectedNote = null
        guarded("delete the note", "Deleting the note", soft = true) { it.doc.deleteNote(n.id) }
    }

    fun copyNoteText(n: leaf.pdf.NoteInfo) {
        try { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(n.text), null) }
        catch (e: Exception) { message = Message("Could not copy", "Windows did not let Leaf use the clipboard just now. Try again.", true) }
    }

    /** Scrolls to a note in the list so it is in view. */
    fun goToNote(n: leaf.pdf.NoteInfo) { scrollFraction = n.bounds.top; scrollRequest = n.page }

    /** The page the edit applies to is read now, on the UI thread, so a scroll while it runs cannot change the target. */
    fun rotate() { val page = currentPage; guarded("rotate the page", "Turning the page") { it.doc.rotatePage(page, 90) } }
    fun deletePage() {
        val page = currentPage
        guarded("delete the page", "Deleting the page") { it.doc.deletePage(page); it.currentPage = it.currentPage.coerceAtMost(it.doc.view.pageCount - 1) }
    }
    /** Undo while a live text preview shows takes the preview away and nothing else. */
    fun undo() {
        val t = active
        if (t != null && hasLiveText(t)) { cancelLiveText(t); return }
        undoStep()
    }
    private fun undoStep() = guarded("undo", "Undoing") { it.doc.undo(); it.currentPage = it.currentPage.coerceAtMost(it.doc.view.pageCount - 1) }
    fun redo() = guarded("redo", "Redoing") { it.doc.redo(); it.currentPage = it.currentPage.coerceAtMost(it.doc.view.pageCount - 1) }
    /** Saves over the file on disk, except a signed file: that would break its signature, so Leaf keeps the changes unsaved and points to Save a copy. */
    fun save() {
        if (active?.signedFile == true) { message = Message("This file is signed", "Saving over it would break its signature. Use Save a copy to keep your changes in a new file. The signed original stays as it is.", false); return }
        guarded("save", "Saving") { it.doc.save() }
    }
    fun saveCopy(f: File) = guarded("save a copy", "Saving a copy") { it.doc.saveCopy(f) }
    fun goToPage(i: Int) { scrollFraction = 0f; scrollRequest = i }

    /** True while the toolbar's page box has the keyboard: the reading keys (arrows, Space, Home, Page Down) then belong to it. */
    var pageBoxFocused by mutableStateOf(false)
    /** Goes up by one each time Ctrl+G asks for the page box; the toolbar focuses it. */
    var pageBoxAsk by mutableStateOf(0)
    fun askPageBox(): Boolean { if (doc == null || !readerVisible) return false; pageBoxAsk++; return true }

    /** Goes to the page number typed in the toolbar's box. Null when it went; otherwise a plain sentence saying why not. */
    fun goToTypedPage(text: String): String? {
        val t = leaf.pdf.parseTypedPage(text, active?.doc?.view?.pageCount ?: 0)
        t.index?.let { goToPage(it) }
        return t.problem
    }

    /** Only web and email addresses are ever opened, and only after the user confirms; other kinds are refused with a plain message. */
    fun followLink(l: PageLink) {
        l.destPage?.let { goToPage(it); return }
        val uri = l.uri?.trim() ?: return
        if (leaf.pdf.isOpenableAddress(uri)) askOpenLink = uri
        else message = Message("Leaf does not open this kind of link", "For your safety Leaf only opens web and email links. This one points to: $uri", false)
    }

    fun openLinkInBrowser(uri: String) {
        Thread {
            try {
                val u = java.net.URI(uri)
                if (u.scheme.equals("mailto", true)) java.awt.Desktop.getDesktop().mail(u) else java.awt.Desktop.getDesktop().browse(u)
            } catch (e: Exception) {
                message = Message("Could not open the link", "Your browser did not open $uri (${e.message ?: "no detail"}).", true)
            }
        }.start()
    }
}
