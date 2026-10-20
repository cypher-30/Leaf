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

class AppState(private val recent: RecentFiles? = null) {
    var doc: PdfDocument? by mutableStateOf(null)
        private set
    /** Mirrors doc.revision; reading it in composables makes them refresh after an edit, undo or redo. */
    var revision by mutableStateOf(0)
        private set
    var themeChoice by mutableStateOf(ThemeChoice.System)
    var reduceMotion by mutableStateOf(false)
    var zoom by mutableStateOf(1f)
    var currentPage by mutableStateOf(0)
    var scrollRequest by mutableStateOf<Int?>(null)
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
                doc = d; zoom = 1f; currentPage = 0; scrollRequest = 0; message = null; refresh()
                old?.close()
                recent?.let { r -> r.record(file, d.view.pageCount); recentList = r.list() }
                saveThumbnailLater(file, d)
            }
        }
        if (doc?.dirty == true) askDiscard = go else go()
    }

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

    fun thumbnailFor(entry: RecentFiles.Entry): File? = recent?.thumbnailFile(File(entry.path))?.takeIf { it.isFile }

    fun closeDoc() {
        if (busy != null) return
        val go = { doc?.close(); doc = null; cache.clear(); linkCache.clear(); refresh() }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    private fun guarded(what: String, label: String, f: (PdfDocument) -> Unit) {
        val d = doc ?: return
        background(label, onError = { message = Message("Could not $what", it.message ?: "Unknown problem", true) }) {
            val before = d.revision
            f(d)
            if (d.revision != before) { cache.clear(); linkCache.clear() }
            message = null; refresh()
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
    fun goToPage(i: Int) { scrollRequest = i }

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
