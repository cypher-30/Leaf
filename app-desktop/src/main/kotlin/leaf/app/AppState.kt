package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import leaf.pdf.PageBitmap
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
    val cache = PageCache()

    class Message(val title: String, val body: String, val danger: Boolean)

    fun refresh() { revision = doc?.revision ?: 0 }

    fun open(file: File) {
        val go = {
            try {
                val d = Pdf.open(file)
                doc?.close(); cache.clear()
                doc = d; zoom = 1f; currentPage = 0; scrollRequest = 0; message = null; refresh()
            } catch (e: Exception) {
                message = Message("Could not open this file", "${file.name} is not a PDF Leaf can read, or it is damaged. (${e.message ?: "no detail"})", true)
            }
        }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    fun closeDoc() {
        val go = { doc?.close(); doc = null; cache.clear(); refresh() }
        if (doc?.dirty == true) askDiscard = go else go()
    }

    private fun guarded(what: String, f: (PdfDocument) -> Unit) {
        val d = doc ?: return
        val before = d.revision
        try { f(d); if (d.revision != before) cache.clear(); message = null; refresh() } catch (e: Exception) {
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
}
