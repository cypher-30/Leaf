package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.pdf.DocProperties
import leaf.pdf.pageSizeLabel
import leaf.pdf.sizeLabel
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "12 March 2026, 14:05" in the person's own language and time zone, or "Not recorded". */
private fun whenText(millis: Long?): String =
    if (millis == null) "Not recorded"
    else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))

/** The right-hand "Document details" panel: change the title, author, subject and keywords, and see the facts about the file. */
@Composable
fun DetailsPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadDetails(tab) }
    val p = tab.details
    val busy = state.busy != null
    val changed = state.detailsChanged(tab)
    ToolPanelFrame(LeafIcons.InfoOutline, "Document details", "Close the document details panel", { state.closeDetails() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("This is what the file says about itself. Other programs show the title and author in their lists and in search results.", Leaf.type.caption, c.textMuted)
            tab.detailsNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            when {
                tab.detailsError != null -> Txt(tab.detailsError!!, Leaf.type.body, c.danger)
                p == null -> Txt("Reading the details...", Leaf.type.body, c.textMuted)
                else -> {
                    Field("Title", "The name shown in a program's title bar or list.", tab.detailTitle, { tab.detailTitle = it; tab.detailsTyped = true }, !busy)
                    Field("Author", "Who made the document.", tab.detailAuthor, { tab.detailAuthor = it; tab.detailsTyped = true }, !busy)
                    Field("Subject", "A short line about what it is.", tab.detailSubject, { tab.detailSubject = it; tab.detailsTyped = true }, !busy)
                    Field("Keywords", "Words that help find it, separated by commas.", tab.detailKeywords, { tab.detailKeywords = it; tab.detailsTyped = true }, !busy)
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
                        LeafButton("Change the details", { state.applyDetails() }, kind = ButtonKind.Primary, icon = LeafIcons.Check, enabled = changed && !busy)
                        if (changed) LeafButton("Put back", { tab.detailsTyped = false; tab.detailTitle = p.title; tab.detailAuthor = p.author; tab.detailSubject = p.subject; tab.detailKeywords = p.keywords }, kind = ButtonKind.Quiet, enabled = !busy)
                    }
                    Txt(if (changed) "Nothing is changed in the file until you press the button. You can undo it afterwards." else "Type in a box above to change it.", Leaf.type.caption, c.textMuted)

                    Spacer(Modifier.height(LeafSpace.s2.dp))
                    Txt("About this file", Leaf.type.label)
                    Facts(p)
                }
            }
        }
    }
}

@Composable
private fun Field(label: String, help: String, value: String, onChange: (String) -> Unit, enabled: Boolean) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt(label, Leaf.type.label)
        LeafTextInput(value, onChange, Modifier.fillMaxWidth(), placeholder = "Not set", enabled = enabled)
        Txt(help, Leaf.type.caption, c.textMuted)
    }
}

@Composable
private fun Facts(p: DocProperties) {
    val c = Leaf.colors
    @Composable fun fact(name: String, value: String, help: String? = null) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt(name, Leaf.type.caption, c.textMuted, Modifier.width(110.dp))
                Txt(value.ifBlank { "Not recorded" }, Leaf.type.body, modifier = Modifier.weight(1f))
            }
            if (help != null) Txt(help, Leaf.type.caption, c.textMuted, Modifier.padding(start = 110.dp + LeafSpace.s3.dp))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        fact("Pages", "${p.pageCount}")
        fact("Page size", pageSizeLabel(p.firstPageWidthPt, p.firstPageHeightPt), "Of the first page. Other pages can differ.")
        fact("File size", sizeLabel(p.fileBytes), "Of the version you have open, with your changes.")
        fact("Made with", p.madeWith, "The program that first made the document.")
        fact("Turned into PDF by", p.producer, "The program that wrote the PDF file.")
        fact("Created", whenText(p.createdMillis))
        fact("Last changed", whenText(p.changedMillis))
        fact("PDF version", p.pdfVersion, "The edition of the PDF format this file follows. Newer editions can have more features.")
        fact("Form fields", if (p.hasForm) "Yes" else "None", "Places you can type in or tick.")
        fact("Notes", if (p.hasNotes) "Yes" else "None", "Highlights, comments, drawings and pictures added on top of the pages.")
        fact("Bookmarks", if (p.hasBookmarks) "Yes" else "None", "The contents list on the left.")
    }
}
