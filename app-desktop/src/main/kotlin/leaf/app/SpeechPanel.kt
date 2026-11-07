package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

private val SPEEDS = listOf("Slow", "Normal", "Fast")

/** The right-hand "Read aloud" panel: pick a voice and a speed, then have this page or the rest of the file read out loud. */
@Composable
fun SpeechPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    ToolPanelFrame(LeafIcons.Subject, "Read aloud", "Close read aloud", { state.closeSpeech() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Leaf reads the words of the page out loud with a voice that is already on your computer. Nothing is sent anywhere, and the file does not change.", Leaf.type.caption, c.textMuted)
            tab.speechError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            tab.speechNote?.let { LeafBanner("Note", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            if (tab.speechSpeaking) {
                LeafSurfaceCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        Txt("Reading ${tab.speechWhat ?: ""} aloud...", Leaf.type.label)
                        LeafButton("Stop", { state.stopSpeaking() }, kind = ButtonKind.Primary, icon = LeafIcons.Close)
                    }
                }
            }
            Txt("Start reading", Leaf.type.label)
            val page = tab.currentPage
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafButton("Read page ${page + 1}", { state.readAloud(page, false) }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = state.busy == null)
                LeafButton("Read from page ${page + 1} to the end", { state.readAloud(page, true) }, kind = ButtonKind.Secondary, enabled = state.busy == null)
            }
            Txt("Speed", Leaf.type.label)
            LeafSegmented(SPEEDS, tab.speechSpeed, { state.chooseSpeed(it) })
            Txt("Voice", Leaf.type.label)
            val voices = tab.speechVoices
            when {
                voices == null -> Txt("Looking for voices...", Leaf.type.body, c.textMuted)
                voices.isEmpty() -> LeafBanner("No voices found", "Windows has no voice installed that Leaf can use. In Windows Settings, open Time and language, then Speech, and add a voice.", BannerKind.Warning, Modifier.fillMaxWidth())
                else -> voices.forEach { v -> OptionCard(v, "", tab.speechVoice == v, null) { state.chooseVoice(v) } }
            }
            Txt("Pages with no real words, such as scans, cannot be read until they are made searchable.", Leaf.type.caption, c.textMuted)
        }
    }
}
