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

class AppState {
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
    /**
     * Only when the LEAF_TIMING environment variable names a file: appends how long after the process started the
     * first page appeared. Local file, nothing sent anywhere; used to measure cold start.
     */
    fun noteFirstPage() {
        if (firstPageLogged) return
        firstPageLogged = true
        val out = System.getenv("LEAF_TIMING") ?: return
        val now = java.time.Instant.now()
        val own = ProcessHandle.current()
        fun since(h: ProcessHandle?) = h?.info()?.startInstant()?.orElse(null)?.let { java.time.Duration.between(it, now).toMillis() }
        File(out).appendText("first page shown: ${since(own)} ms after JVM process start, ${since(own.parent().orElse(null))} ms after launcher start\n")
    }

    fun open(file: File) {
        val go = {
            try {
                val d = Pdf.open(file)
                doc?.close(); cache.clear(); linkCache.clear()
                doc = d; zoom = 1f; currentPage = 0; scrollRequest = 0; message = null; refresh()
            } catch (e: Exception) {
                message = Message("Could not open this file", "${file.name} is not a PDF Leaf can read, or it is damaged. (${e.message ?: "no detail"})", true)
            }
        }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    fun closeDoc() {
        val go = { doc?.close(); doc = null; cache.clear(); linkCache.clear(); refresh() }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    private fun guarded(what: String, f: (PdfDocument) -> Unit) {
        val d = doc ?: return
        val before = d.revision
        try { f(d); if (d.revision != before) { cache.clear(); linkCache.clear() }; message = null; refresh() } catch (e: Exception) {
            message = Message("Could not $what", e.message ?: "Unknown problem", true)
        }
    }

    fun rotate() = guarded("rotate the page") { it.rotatePage(currentPage, 90) }
    fun deletePage() = guarded("delete the page") {
        it.deletePage(currentPage); currentPage = currentPage.coerceAtMost(it.view.pageCount - 1)
    }
    fun undo() = guarded("undo") { it.undo(); currentPage = currentPage.coerceAtMost(it.view.pageCount - 1) }
    fun redo() = guarded("redo") { it.redo(); currentPage = currentPage.coerceAtMost(it.view.pageCount - 1) }
    fun save() = guarded("save") { it.save() }
    fun saveCopy(f: File) = guarded("save a copy") { it.saveCopy(f) }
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
