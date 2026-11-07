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

/** The right-hand "Notes summary" panel: every note of the file listed by page, to copy or save as a text file. */
@Composable
fun SummaryPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val pickers = LocalPickers.current
    ToolPanelFrame(LeafIcons.Subject, "Notes summary", "Close notes summary", { state.closeSummary() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Every comment, highlight and drawing in this PDF, listed by page. Copy it into an email or save it as a text file. The PDF does not change.", Leaf.type.caption, c.textMuted)
            tab.summaryError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            tab.summaryNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            val text = tab.summaryText
            if (text == null) { if (tab.summaryError == null) Txt("Reading the notes...", Leaf.type.body, c.textMuted) }
            else {
                LeafSurfaceCard(Modifier.fillMaxWidth()) { Txt(text.trimEnd(), Leaf.type.body) }
                if (tab.summaryCount > 0) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Copy", { state.copySummary() }, kind = ButtonKind.Primary, icon = LeafIcons.Check)
                    LeafButton("Save as a text file...", { pickers?.file("Save the notes summary", save = true, suggested = (tab.file?.nameWithoutExtension ?: "Notes") + " notes.txt")?.let { state.saveSummary(it) } }, kind = ButtonKind.Secondary, icon = LeafIcons.Download, enabled = pickers != null)
                }
                LeafButton("Read the notes again", { state.loadSummary(tab) }, kind = ButtonKind.Quiet)
            }
        }
    }
}
