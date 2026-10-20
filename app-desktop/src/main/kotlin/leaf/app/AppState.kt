package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import leaf.pdf.PageBitmap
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

fun PageBitmap.toImageBitmap(): ImageBitmap {
    val bmp = Bitmap()
    bmp.allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE))
    bmp.installPixels(bgra)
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

class AppState(private val recent: RecentFiles? = null, private val settings: SettingsStore? = null) {
    var doc: PdfDocument? by mutableStateOf(null)
        private set
    /** Mirrors doc.revision; reading it in composables makes them refresh after an edit, undo or redo. */
    var revision by mutableStateOf(0)
        private set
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
    private fun persistSettings() { settings?.save(LeafSettings(themeState, reduceState, defaultZoomState)) }
    var settingsOpen by mutableStateOf(false)
    val dataFolder: File? get() = settings?.folder ?: recent?.folder
    var zoom by mutableStateOf(saved.defaultZoom)
    var currentPage by mutableStateOf(0)
    var scrollRequest by mutableStateOf<Int?>(null)
    /** With a scroll request: how far down the page (0..1) to bring into view, so a search hit is visible and not just its page. */
    var scrollFraction by mutableStateOf(0f)
    var message by mutableStateOf<Message?>(null)
    var askDiscard by mutableStateOf<(() -> Unit)?>(null)
    /** Web address waiting for the user to say yes before it is opened in the browser. */
    var askOpenLink by mutableStateOf<String?>(null)
    /** Recently opened files, newest first; empty unless a [RecentFiles] store was given (only the real app gives one). */
    var recentList by mutableStateOf<List<RecentFiles.Entry>>(recent?.list() ?: emptyList())
        private set
    val cache = PageCache()
    /** Links per "revision:page", loaded off the UI thread by the link layer; cleared with [cache]. */
    val linkCache = java.util.concurrent.ConcurrentHashMap<String, List<PageLink>>()

    /**
     * Renders pages for the reader and the thumbnails, most important first (see [RenderQueue]). A request belongs to the
     * document version in its key ("revision:page:width"); one for an older version than the current one is skipped.
     */
    val renderQueue = RenderQueue<ImageBitmap>(
        CoroutineScope(SupervisorJob()),
        cached = { cache.get(it) },
        work = { key, index, widthPx ->
            val d = doc
            if (d == null || key.substringBefore(':').toIntOrNull() != d.revision) null
            else d.view.render(index, widthPx).toImageBitmap().also { cache.put(key, it) }
        },
    )

    class Message(val title: String, val body: String, val danger: Boolean)

    fun refresh() { revision = doc?.revision ?: 0 }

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

    fun open(file: File, wait: Boolean = false) {
        if (busy != null) { // a click or drop during another job must say why nothing happened
            message = Message("Leaf is busy", "Leaf is still ${busy!!.replaceFirstChar { it.lowercase() }}. Try again in a moment.", false)
            return
        }
        val go = {
            background("Opening ${file.name}", wait, onError = {
                message = Message("Could not open this file", "${file.name} is not a PDF Leaf can read, or it is damaged. (${it.message ?: "no detail"})", true)
            }) {
                val d = Pdf.open(file)
                val old = doc
                cache.clear(); linkCache.clear()
                resetSearch()
                doc = d; zoom = defaultZoomState; currentPage = 0; scrollRequest = 0; message = null; refresh()
                old?.close()
                recent?.let { r -> r.record(file, d.view.pageCount); recentList = r.list() }
                saveThumbnailLater(file, d)
            }
        }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    /** The Ctrl+K command window. */
    var paletteOpen by mutableStateOf(false)
        private set
    fun openPalette() { paletteOpen = true }
    fun closePalette() { paletteOpen = false }

    // ---- Find in this document (F005) ----
    class Hit(val page: Int, val match: TextMatch)
    var searchOpen by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var hits by mutableStateOf<List<Hit>>(emptyList())
        private set
    /** Hits grouped by page, with each hit's position in [hits], for the highlight layer. */
    var hitsByPage by mutableStateOf<Map<Int, List<Pair<Int, TextMatch>>>>(emptyMap())
        private set
    var currentHit by mutableStateOf(-1)
        private set
    var searching by mutableStateOf(false)
        private set
    /** A plain sentence about the result ("No matches", "This PDF has no text...") or null. */
    var searchNote by mutableStateOf<String?>(null)
        private set
    /** Counts up each time the search box should grab the keyboard (Ctrl+F). */
    var searchFocusTick by mutableStateOf(0)
        private set
    private val searchToken = java.util.concurrent.atomic.AtomicInteger()

    fun openSearch() { if (doc == null) return; searchOpen = true; searchFocusTick++ }
    fun closeSearch() { searchOpen = false; searchToken.incrementAndGet(); searching = false }

    /** Typing: waits a quarter of a second after the last key so every letter does not start a new scan of the document. */
    fun typeQuery(q: String) {
        query = q
        val t = searchToken.incrementAndGet()
        if (q.isBlank()) { clearHits(); return }
        searching = true
        Thread { Thread.sleep(250); if (searchToken.get() == t) runSearch(t, q, jump = true) }.apply { isDaemon = true; name = "leaf-search-wait" }.start()
    }

    private fun clearHits() { hits = emptyList(); hitsByPage = emptyMap(); currentHit = -1; searchNote = null; searching = false }

    /** Scans the pages one by one on its own thread (PDFium still handles one request at a time), showing hits as they are found. */
    private fun runSearch(token: Int, q: String, jump: Boolean) {
        val d = doc ?: return
        val startRevision = d.revision
        searching = true; searchNote = null
        if (jump) currentHit = -1
        val found = ArrayList<Hit>()
        var anyText = false
        var capped = false
        try {
            val view = d.view
            for (page in 0 until view.pageCount) {
                if (searchToken.get() != token || d.revision != startRevision) return
                val r = view.search(page, q)
                if (r.hasText) anyText = true
                for (m in r.matches) { if (found.size >= MAX_HITS) { capped = true; break }; found += Hit(page, m) }
                if (r.matches.isNotEmpty() && (found.size <= 3 || page % 10 == 0)) publish(token, found)
                if (capped) break
            }
            if (searchToken.get() != token) return
            publish(token, found)
            searchNote = when {
                !anyText -> "This PDF has no text Leaf can search. It may be a scan; reading text from scans (OCR) is not in Leaf yet."
                found.isEmpty() -> "No matches for \"$q\"."
                capped -> "Showing the first $MAX_HITS matches. Type more of the word to narrow it down."
                else -> null
            }
        } catch (e: Exception) {
            // The document was closed or replaced while scanning: whoever did that starts a new search if one is needed.
        } finally {
            if (searchToken.get() == token) searching = false
        }
    }

    private fun publish(token: Int, found: List<Hit>) {
        if (searchToken.get() != token) return
        val list = found.toList()
        hits = list
        hitsByPage = list.mapIndexed { i, h -> Triple(h.page, i, h.match) }.groupBy({ it.first }, { it.second to it.third })
        if (list.isEmpty()) currentHit = -1
        else if (currentHit < 0) selectHit(0)
        else currentHit = currentHit.coerceAtMost(list.size - 1)
    }

    fun selectHit(i: Int) {
        val h = hits.getOrNull(i) ?: return
        currentHit = i
        scrollFraction = h.match.rects.firstOrNull()?.top ?: 0f
        scrollRequest = h.page
    }
    fun nextHit() { if (hits.isNotEmpty()) selectHit((currentHit + 1) % hits.size) }
    fun previousHit() { if (hits.isNotEmpty()) selectHit((currentHit - 1 + hits.size) % hits.size) }

    /** After an edit or undo the pages may have changed, so scan again (keeping the chosen hit's place where possible). */
    private fun researchAfterEdit() {
        if (!searchOpen || query.isBlank()) return
        val t = searchToken.incrementAndGet()
        searching = true // set here, not on the new thread, so a caller never sees a gap between the edit and the new scan
        Thread { runSearch(t, query, jump = false) }.apply { isDaemon = true; name = "leaf-search" }.start()
    }

    private fun resetSearch() { searchToken.incrementAndGet(); query = ""; clearHits(); searchOpen = false }

    /** Files dropped on the window. One PDF opens (through [open], so unsaved edits still get the discard prompt); anything else gets a plain message. */
    fun openDropped(files: List<File>) {
        when {
            files.isEmpty() -> return
            files.size > 1 -> message = Message("Drop one PDF at a time", "You dropped ${files.size} files. Leaf opens one PDF at a time, so drop just the one you want to read.", false)
            !files[0].isFile || !files[0].name.endsWith(".pdf", ignoreCase = true) ->
                message = Message("That is not a PDF", "${files[0].name} is not a PDF file, so Leaf did not open it.", false)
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
                if (doc !== d || d.revision != 0) return@Thread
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

    fun closeDoc() {
        if (busy != null) return
        val go = { resetSearch(); doc?.close(); doc = null; cache.clear(); linkCache.clear(); refresh() }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    private fun guarded(what: String, label: String, f: (PdfDocument) -> Unit) {
        val d = doc ?: return
        background(label, onError = { message = Message("Could not $what", it.message ?: "Unknown problem", true) }) {
            val before = d.revision
            f(d)
            if (d.revision != before) { cache.clear(); linkCache.clear() }
            message = null; refresh()
            if (d.revision != before) researchAfterEdit()
        }
    }

    /** The page the edit applies to is read now, on the UI thread, so a scroll while it runs cannot change the target. */
    fun rotate() { val page = currentPage; guarded("rotate the page", "Turning the page") { it.rotatePage(page, 90) } }
    fun deletePage() {
        val page = currentPage
        guarded("delete the page", "Deleting the page") { it.deletePage(page); currentPage = currentPage.coerceAtMost(it.view.pageCount - 1) }
    }
    fun undo() = guarded("undo", "Undoing") { it.undo(); currentPage = currentPage.coerceAtMost(it.view.pageCount - 1) }
    fun redo() = guarded("redo", "Redoing") { it.redo(); currentPage = currentPage.coerceAtMost(it.view.pageCount - 1) }
    fun save() = guarded("save", "Saving") { it.save() }
    fun saveCopy(f: File) = guarded("save a copy", "Saving a copy") { it.saveCopy(f) }
    fun goToPage(i: Int) { scrollFraction = 0f; scrollRequest = i }

    /** Only web and email addresses are ever opened, and only after the user confirms; other kinds are refused with a plain message. */
    fun followLink(l: PageLink) {
        l.destPage?.let { goToPage(it); return }
        val uri = l.uri?.trim() ?: return
        val scheme = runCatching { java.net.URI(uri).scheme?.lowercase() }.getOrNull()
        if (scheme == "http" || scheme == "https" || scheme == "mailto") askOpenLink = uri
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
