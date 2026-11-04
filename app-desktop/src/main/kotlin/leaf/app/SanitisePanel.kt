package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.pdf.SanitiseItem
import leaf.pdf.SanitiseResult
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** "Removed: 2 scripts, 1 attached file." in plain words. */
internal fun removedSentence(r: SanitiseResult): String {
    val parts = SanitiseItem.entries.mapNotNull { i -> r.removed[i]?.takeIf { it > 0 }?.let { n -> "${i.label.replaceFirstChar { c -> c.lowercase() }} ($n)" } }
    return if (parts.isEmpty()) "Nothing was removed." else "Removed: " + parts.joinToString(", ") + "."
}

/** The right-hand "Remove hidden details" panel: see what the file keeps out of sight, tick what to take out, and remove it. */
@Composable
fun SanitisePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadSanitise(tab) }
    val found = tab.sanitiseFound
    val busy = state.busy != null
    val willRemove = state.sanitiseWillRemove(tab)
    ToolPanelFrame(LeafIcons.Redact, "Remove hidden details", "Close the hidden details panel", { state.closeSanitise() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("A PDF can hold things nobody sees on the page. Tick what to take out. The pages keep looking the same.", Leaf.type.caption, c.textMuted)
            tab.sanitiseResult?.let { r ->
                LeafBanner("Done", removedSentence(r) + " Undo with Ctrl+Z, or use Save to keep this in the file.", BannerKind.Info, Modifier.fillMaxWidth())
                if (r.notRemoved > 0) LeafBanner(
                    "${r.notRemoved} place${if (r.notRemoved == 1) "" else "s"} left as they were",
                    "Some hidden layers are used in ways Leaf cannot clean without risking a change to the page, so those layers stay in the file, still hidden.", BannerKind.Warning, Modifier.fillMaxWidth(),
                )
            }
            when {
                tab.sanitiseError != null -> Txt(tab.sanitiseError!!, Leaf.type.body, c.danger)
                found == null -> Txt("Looking through the file...", Leaf.type.body, c.textMuted)
                found.total == 0 -> Txt("Nothing hidden was found. This file has no author details, scripts, attached files, hidden layers or notes.", Leaf.type.body)
                else -> {
                    SanitiseItem.entries.forEach { item ->
                        val count = found.count(item)
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                            LeafCheckbox(item in tab.sanitiseChosen && count > 0, { state.toggleSanitise(item, it) }, if (count > 0) "${item.label} ($count)" else "${item.label}: none found", enabled = count > 0 && !busy)
                            Txt(item.help, Leaf.type.caption, c.textMuted, Modifier.padding(start = 28.dp))
                            if (count > 0 && item in tab.sanitiseChosen) item.warning?.let { Txt(it, Leaf.type.caption, c.warning, Modifier.padding(start = 28.dp)) }
                        }
                    }
                    Spacer(Modifier.height(LeafSpace.s2.dp))
                    LeafButton("Remove what is ticked", { state.applySanitise() }, kind = ButtonKind.Primary, icon = LeafIcons.Redact, enabled = willRemove.isNotEmpty() && !busy)
                    Txt(
                        when {
                            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                            willRemove.isEmpty() -> "Tick at least one kind that was found."
                            else -> "This changes the open file. Nothing is saved until you press Save or Save a copy, and you can undo it."
                        }, Leaf.type.caption, c.textMuted,
                    )
                }
            }
        }
    }
}
