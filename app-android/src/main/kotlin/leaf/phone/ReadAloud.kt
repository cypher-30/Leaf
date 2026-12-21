package leaf.phone

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/**
 * Read aloud on the phone (approved substitute for Windows' voices): Android's own text-to-speech reads the page's words, page after page,
 * from the page on screen. Leaf asks for a voice that works without the internet when the phone has one; it sends nothing itself.
 */
class ReadAloud(context: Context, private val app: PhoneApp) {
    var reading by mutableStateOf(false); private set
    var page by mutableIntStateOf(0); private set
    var problem by mutableStateOf<String?>(null)
    private var file: OpenFile? = null
    private var ready = false
    private var wantStart: Int? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) problem = "This phone has no voice for reading aloud. Install one in Android's Settings, under Text-to-speech."
        else { pickOfflineVoice(); wantStart?.let { p -> wantStart = null; app.scope.launch { speakFrom(p) } } }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onError(id: String?) { app.scope.launch { stop(); problem = "The voice stopped with a problem." } }
            override fun onDone(id: String?) { if (id?.endsWith(LAST) == true) app.scope.launch { if (reading) speakFrom(page + 1) } }
        })
    }

    private fun pickOfflineVoice() = runCatching {
        val lang = java.util.Locale.getDefault().language
        tts.voices?.filter { !it.isNetworkConnectionRequired && it.locale.language == lang }?.minByOrNull { it.quality * -1 }?.let { tts.voice = it }
    }

    fun start(f: OpenFile, from: Int) {
        file = f; reading = true; problem = null
        if (!ready) { wantStart = from; return }
        app.scope.launch { speakFrom(from) }
    }

    private suspend fun speakFrom(p: Int) {
        val f = file ?: return
        if (p >= f.reader.pageCount) { stop(); app.toast = "Finished reading."; return }
        page = p
        f.reader.goToPage(p, reduceMotion = true)
        val text = withContext(Dispatchers.IO) { runCatching { f.doc.view.text(p) }.getOrDefault("") }.replace(Regex("\\s+"), " ").trim()
        if (!reading) return
        if (text.isEmpty()) { speakFrom(p + 1); return } // a page that is a picture has nothing to read
        val max = TextToSpeech.getMaxSpeechInputLength() - 100
        val parts = text.chunked(max)
        parts.forEachIndexed { i, part -> tts.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "p$p-$i" + if (i == parts.size - 1) LAST else "") }
    }

    fun stop() { reading = false; wantStart = null; tts.stop() }
    fun release() { tts.stop(); tts.shutdown() }

    private companion object { const val LAST = "-last" }
}

/** The small bar while Leaf reads aloud: which page, and Stop. */
@Composable
fun ReadAloudBar(r: ReadAloud, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.full.dp)
    r.problem?.let { p -> ProblemCard("Could not read aloud", p, onClose = { r.problem = null }, modifier = modifier.padding(LeafSpace.s4.dp)); return }
    if (!r.reading) return
    Row(
        modifier.padding(LeafSpace.s4.dp).background(c.surface, shape).border(1.dp, c.border, shape).padding(start = LeafSpace.s5.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.padding(end = LeafSpace.s2.dp)) { Txt("Reading page ${r.page + 1} aloud", Leaf.type.label, maxLines = 1) }
        IconBtn(LeafIcons.Close, "Stop reading aloud", r::stop)
    }
}
