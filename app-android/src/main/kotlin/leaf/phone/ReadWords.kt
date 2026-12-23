package leaf.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.OcrLanguage
import leaf.pdf.PageRect
import leaf.pdf.android.PdfiumAndroidView
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.wordsInBox
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import java.io.ByteArrayOutputStream

/** What was read in an area of [page]: the page's own words, or (when [fromPicture]) words Leaf read off its picture. */
class AreaWords(val page: Int, val box: PageRect, val words: String, val fromPicture: Boolean)

/** Read words in an area (F063): the page's own words when it has them there, otherwise the picture of that part is read (OCR). Changes nothing. */
class WordsState(private val app: PhoneApp, private val file: OpenFile) {
    var found by mutableStateOf<AreaWords?>(null)
    var reading by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null)
    val open get() = reading || found != null || problem != null
    /** The language the picture is read in; kept for next time. */
    var language by mutableStateOf(app.prefs.ocrLanguage); private set
    private var job: Job? = null

    fun read(page: Int, box: PageRect) {
        job?.cancel()
        found = null; problem = null; reading = true
        val lang = language
        job = app.scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { work(page, box, lang) } }
            if (job != coroutineContext[Job]) return@launch
            reading = false
            r.onSuccess { found = it }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                problem = (it as? IllegalArgumentException)?.message ?: "Leaf could not read the words there. Try a smaller area."
            }
        }
    }

    private fun work(page: Int, box: PageRect, lang: String): AreaWords {
        require(!mayNotCopy(file)) { NO_COPY }
        val view = file.doc.view as PdfiumAndroidView
        wordsInBox(view.chars(page), box).takeIf { it.isNotEmpty() }?.let { return AreaWords(page, box, it, fromPicture = false) }
        val size = view.pageSize(page)
        val wide = (size.widthPt / 72f * OCR_DPI).coerceIn(900f, 3600f); val high = wide * size.heightPt / size.widthPt
        val part = view.renderPart(page, wide, (box.left * wide).toInt(), (box.top * high).toInt(), ((box.right - box.left) * wide).toInt(), ((box.bottom - box.top) * high).toInt())
        val png = try { ByteArrayOutputStream().also { part.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() } finally { part.recycle() }
        return AreaWords(page, box, PdfBoxTools.readPictureText(png, listOf(lang)).trim(), fromPicture = true)
    }

    fun again(lang: String) { language = lang; app.prefs.ocrLanguage = lang; found?.let { read(it.page, it.box) } }
    fun close() { job?.cancel(); reading = false; found = null; problem = null }

    companion object { private const val OCR_DPI = 300f }
}

internal const val NO_COPY = "The person who made this file turned off copying, so Leaf does not copy its words. Its password for changing the limits takes that off: see Passwords in Tools."

/** The file's owner turned off copying. Reads the file: call off the UI thread. */
internal fun mayNotCopy(file: OpenFile): Boolean = file.doc.copyLimited || runCatching { PdfBoxTools.copyLimited(file.work) }.getOrDefault(false)

internal fun copyWords(ctx: Context, what: String, words: String) { ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(what, words)) }

@Composable
fun AreaWordsSheet(app: PhoneApp, s: WordsState) {
    if (!s.open) return
    val c = Leaf.colors
    val ctx = LocalContext.current
    val w = s.found
    var langs by remember { mutableStateOf<List<OcrLanguage>>(emptyList()) }
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { langs = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.ocrLanguages() }.getOrDefault(emptyList()) } }
    LeafDialog(if (s.reading) "Reading the words…" else "Words in the area", s::close, content = {
        when {
            s.reading -> Txt("Leaf reads them on this phone. A picture of words can take a few seconds.", Leaf.type.body)
            s.problem != null -> Txt(s.problem!!, Leaf.type.body)
            w == null -> { }
            choosing -> ChoiceList(langs.map { Triple(it.code, it.name, null) }, s.language) { choosing = false; s.again(it) }
            else -> {
                if (w.words.isEmpty()) Txt("Leaf found no words there. Drag an area that holds some, a little bigger than the words.", Leaf.type.body)
                else SelectionContainer { Txt(w.words, Leaf.type.body) }
                if (w.fromPicture) {
                    if (w.words.isNotEmpty()) Hint("Read off the picture of the page, so some letters can be wrong. Check what you copy.")
                    ListGroup(listOf(Unit)) { ListRow("Language: ${langs.firstOrNull { it.code == s.language }?.name ?: s.language}", "Change it if the words are in another language.", icon = LeafIcons.Subject, onClick = { choosing = true }) }
                }
            }
        }
    }) {
        LeafButton(if (s.reading) "Stop" else "Close", s::close)
        if (w != null && w.words.isNotEmpty() && !choosing) LeafButton("Copy", { copyWords(ctx, "Words from page ${w.page + 1}", w.words); s.close(); app.toast = "Copied." }, primary = true)
    }
}
