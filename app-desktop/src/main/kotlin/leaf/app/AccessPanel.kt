package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

private fun AccessStatus.word() = when (this) { AccessStatus.Pass -> "Good"; AccessStatus.Warn -> "Check"; AccessStatus.Fail -> "Problem" }
private fun AccessStatus.badge() = when (this) { AccessStatus.Pass -> BadgeKind.Accent; AccessStatus.Warn -> BadgeKind.Warning; AccessStatus.Fail -> BadgeKind.Danger }

/** The right-hand "Accessibility check" panel: what a screen reader would run into, in plain words, with quick fixes where Leaf can make them. */
@Composable
fun AccessPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val idle = state.busy == null
    ToolPanelFrame(LeafIcons.Subject, "Accessibility check", "Close accessibility check", { state.closeAccess() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafTab("Checks", tab.accessTab == 0) { state.showChecks(tab) }
                LeafTab("Tags", tab.accessTab == 1) { state.showTags(tab) }
            }
            tab.accessError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            tab.accessNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            if (tab.accessTab == 1) { TagsTab(state, tab); return@Column }
            Txt("Checks what people who use a screen reader need, including the PDF/UA points a program can check. Leaf cannot judge whether the reading order or the descriptions make sense, so also try the file with a screen reader.", Leaf.type.caption, c.textMuted)
            val list = tab.accessResults
            if (list == null) { if (tab.accessError == null) Txt("Checking the file...", Leaf.type.body, c.textMuted) }
            else {
                val fails = list.count { it.status == AccessStatus.Fail }; val warns = list.count { it.status == AccessStatus.Warn }
                Txt(if (fails == 0 && warns == 0) "No problems found in the ${list.size} things Leaf checks." else "$fails problem${if (fails == 1) "" else "s"} and $warns thing${if (warns == 1) "" else "s"} to look at, out of ${list.size} checks.", Leaf.type.label)
                for (r in list) LeafSurfaceCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            LeafBadge(r.status.word(), r.status.badge())
                            Txt(r.title, Leaf.type.label, modifier = Modifier.weight(1f))
                        }
                        Txt(r.detail, Leaf.type.body, c.textMuted)
                        when (r.fix) {
                            AccessFix.Language -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                                LeafTextInput(tab.accessLanguage, { tab.accessLanguage = it }, Modifier.width(120.dp), placeholder = "en-GB", enabled = idle)
                                LeafButton("Set the language", { state.fixAccess(AccessFix.Language, tab.accessLanguage) }, kind = ButtonKind.Secondary, enabled = idle && tab.accessLanguage.isNotBlank())
                            }
                            AccessFix.TitleBar -> LeafButton("Show the title in the window", { state.fixAccess(AccessFix.TitleBar) }, kind = ButtonKind.Secondary, enabled = idle)
                            AccessFix.TabOrder -> LeafButton("Tab in reading order", { state.fixAccess(AccessFix.TabOrder) }, kind = ButtonKind.Secondary, enabled = idle)
                            AccessFix.ClaimUa -> LeafButton("Mark the file as meeting PDF/UA", { state.fixAccess(AccessFix.ClaimUa) }, kind = ButtonKind.Primary, enabled = idle)
                            null -> {}
                        }
                        if (r.id == "tagged" && r.status != AccessStatus.Pass) LeafButton("Tag this file...", { state.showTags(tab) }, kind = ButtonKind.Secondary, enabled = idle)
                        r.tag?.let { id -> LeafButton("Show it in the tags", { state.showTag(id) }, kind = ButtonKind.Quiet, enabled = idle) }
                    }
                }
                LeafButton("Check again", { state.loadAccess(tab) }, kind = ButtonKind.Quiet, enabled = idle)
                Txt("Each fix is one undo step. Tags, picture descriptions and tables are in the Tags tab.", Leaf.type.caption, c.textMuted)
            }
        }
    }
}
