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

private fun sizeText(b: Int) = when { b < 1024 -> "$b bytes"; b < 1024 * 1024 -> "${b / 1024} KB"; else -> "%.1f MB".format(b / 1048576.0) }

/** The right-hand "Attached files" panel: see, save out, add and take away the files carried inside this PDF. */
@Composable
fun AttachPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val pickers = LocalPickers.current
    val idle = state.busy == null
    ToolPanelFrame(LeafIcons.Subject, "Attached files", "Close attached files", { state.closeAttach() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("A PDF can carry other files inside it, like a spreadsheet or photos. They travel with the PDF and do not show on the pages.", Leaf.type.caption, c.textMuted)
            if (tab.attachLimited == true) LeafBanner("Copying is switched off for this file", state.limitedSentence, BannerKind.Warning, Modifier.fillMaxWidth())
            tab.attachError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            tab.attachNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            val list = tab.attachList
            when {
                list == null -> Txt("Looking for attached files...", Leaf.type.body, c.textMuted)
                list.isEmpty() -> Txt("This PDF has no attached files.", Leaf.type.body, c.textMuted)
                else -> {
                    Txt("${list.size} attached file${if (list.size == 1) "" else "s"}", Leaf.type.label)
                    for (a in list) LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                            Txt(a.name, Leaf.type.label); Txt(sizeText(a.sizeBytes) + if (a.description.isNotBlank()) " - ${a.description}" else "", Leaf.type.caption, c.textMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                                LeafButton("Save a copy...", { pickers?.file("Save the attached file", save = true, suggested = a.name)?.let { state.saveAttachment(a, it) } }, kind = ButtonKind.Secondary, icon = LeafIcons.Download, enabled = idle && pickers != null && tab.attachLimited != true)
                                LeafButton("Take it out of the PDF", { state.removeAttachment(a) }, kind = ButtonKind.Quiet, enabled = idle)
                            }
                        }
                    }
                }
            }
            Txt("Add a file", Leaf.type.label)
            LeafButton("Attach a file...", { pickers?.file("Choose the file to carry inside this PDF", save = false)?.let { state.attachFile(it) } }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = idle && pickers != null)
            LeafButton("Pin a file to page ${tab.currentPage + 1}...", { pickers?.file("Choose the file to pin to this page", save = false)?.let { state.pinFile(it) } }, kind = ButtonKind.Secondary, icon = LeafIcons.Add, enabled = idle && pickers != null)
            Txt("Pinning puts a paperclip on the page, so people see the file where it belongs.", Leaf.type.caption, Leaf.colors.textMuted)
            Txt("Saving the PDF with an attached file makes it bigger by the size of that file. Taking a file out is one undo step.", Leaf.type.caption, c.textMuted)
        }
    }
}
