package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.PageFit
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.RangeResult
import leaf.pdf.sizeLabel
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The Convert page: PDF pages to pictures, pictures to a PDF, or a PDF's words to a text, Markdown or web page file. It covers the window; Back (or Esc) returns to whatever was open. */
@Composable
fun ConvertScreen(
    state: AppState, onChooseFile: () -> Unit, onAddPictures: () -> Unit, onStartPictures: () -> Unit, onStartPdf: () -> Unit, onStartText: () -> Unit,
    onOpenPdf: (java.io.File) -> Unit, onShowFolder: (java.io.File) -> Unit, modifier: Modifier = Modifier, onAddComic: () -> Unit = {}, onChooseDoc: () -> Unit = {},
) {
    val c = Leaf.colors
    val working = state.convertProgress != null
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeConvert() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack, enabled = !working)
            Txt("Convert", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    LeafSegmented(listOf("PDF to pictures", "Pictures to PDF", "PDF to text", "Other files to PDF"), state.convertMode, { state.chooseConvertMode(it) })
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    state.convertProgress?.let { (done, total) ->
                        LeafSurfaceCard(Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                Txt(when (state.convertMode) { 0 -> "Saving page $done of $total..."; 2 -> "Reading page $done of $total..."; else -> "Adding picture $done of $total..." }, Leaf.type.heading)
                                LeafProgress(if (total == 0) 0f else done.toFloat() / total, Modifier.fillMaxWidth())
                                Txt("You can stop at any time. Stopping saves nothing.", Leaf.type.caption, c.textMuted)
                                Row { LeafButton("Stop", { state.stopConvert() }, kind = ButtonKind.Secondary) }
                            }
                        }
                    }
                    when (state.convertMode) {
                        0 -> PdfToPictures(state, onChooseFile, onStartPictures, onShowFolder)
                        2 -> PdfToText(state, onChooseFile, onStartText, onShowFolder)
                        3 -> DocsToPdf(state, onChooseDoc, onOpenPdf, onShowFolder)
                        else -> PicturesToPdf(state, onAddPictures, onStartPdf, onOpenPdf, onShowFolder, onAddComic)
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}

@Composable
private fun PdfToPictures(state: AppState, onChooseFile: () -> Unit, onStart: () -> Unit, onShowFolder: (java.io.File) -> Unit) {
    val c = Leaf.colors
    val src = state.convertSource
    val working = state.convertProgress != null
    val busy = state.busy != null
    state.picturesDone?.let { d ->
        LeafBanner("Done: ${d.result.files} picture${if (d.result.files == 1) "" else "s"} saved", "They are in the new folder \"${d.result.folder.name}\" (${sizeLabel(d.result.bytes)} in all). The original PDF was not changed.", BannerKind.Info, Modifier.fillMaxWidth())
        Row { LeafButton("Show the folder", { onShowFolder(d.result.folder) }, kind = ButtonKind.Primary, icon = LeafIcons.FolderOpen) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("The PDF to turn into pictures", Leaf.type.title)
        if (src == null) Txt("Choose a PDF. Each page you pick is saved as its own picture file. You can also drop the PDF on this window.", Leaf.type.body, c.textMuted)
    }
    ConvertSourceCard(state, onChooseFile)
    if (state.convertUnsaved) LeafBanner("Unsaved changes are not included", "This file has changes you have not saved. Convert uses the saved file, so save first if you want the changes in the pictures.", BannerKind.Warning, Modifier.fillMaxWidth())
    if (src == null) return
    val range = state.convertPages()
    val problem = (range as? RangeResult.Problem)?.message
    val pages = (range as? RangeResult.Pages)?.pages.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Which pages?", Leaf.type.title)
        Txt("Leave this empty for every page, or write pages like 1-3, 5.", Leaf.type.body, c.textMuted)
        LeafTextInput(state.convertRange, { state.convertRange = it }, Modifier.width(320.dp), placeholder = "All pages", error = problem, enabled = !working)
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt("What kind of picture?", Leaf.type.title)
        PictureFormat.entries.forEach { f -> OptionCard(f.label, f.help, state.pictureFormat == f, if (f == PictureFormat.Png) "Recommended" else null) { state.pictureFormat = f } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt("How sharp?", Leaf.type.title)
        PictureDetail.entries.forEach { d -> OptionCard(d.label, d.help, state.pictureDetail == d, if (d == PictureDetail.Normal) "Recommended" else null) { state.pictureDetail = d } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        val why = when {
            working -> "Leaf is saving the pages."
            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
            problem != null -> "Fix the pages above first."
            pages.isEmpty() -> "There are no pages to save."
            else -> null
        }
        Txt(
            why ?: "${pages.size} picture${if (pages.size == 1) "" else "s"} will be saved in a new folder called \"${state.picturesFolder()?.name}\" next to the original. The original is not changed.",
            Leaf.type.body, if (why == null) c.text else c.textMuted,
        )
        Row { LeafButton("Save pages as pictures", onStart, kind = ButtonKind.Primary, icon = LeafIcons.SwapHoriz, enabled = why == null) }
    }
}

/** The chosen PDF with its page count and a button to choose another. */
@Composable
private fun ConvertSourceCard(state: AppState, onChooseFile: () -> Unit) {
    val c = Leaf.colors
    val src = state.convertSource
    LeafSurfaceCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                Txt(src?.file?.name ?: "No file chosen yet", Leaf.type.heading, if (src == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (src != null) Txt("${src.pages} page${if (src.pages == 1) "" else "s"}", Leaf.type.caption, c.textMuted)
            }
            LeafButton(if (src == null) "Choose a PDF" else "Choose another", onChooseFile, kind = if (src == null) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = state.busy == null)
        }
    }
}

/** Page numbers as a plain sentence: "3", "3 and 5", "3, 5 and 8", "3, 5, 8 and 4 more". */
private fun pageList(pages: List<Int>): String {
    val n = pages.map { it + 1 }
    return when { n.size == 1 -> "${n[0]}"; n.size <= 4 -> n.dropLast(1).joinToString(", ") + " and " + n.last(); else -> n.take(3).joinToString(", ") + " and ${n.size - 3} more" }
}

@Composable
private fun PdfToText(state: AppState, onChooseFile: () -> Unit, onStart: () -> Unit, onShowFolder: (java.io.File) -> Unit) {
    val c = Leaf.colors
    val src = state.convertSource
    val working = state.convertProgress != null
    val busy = state.busy != null
    androidx.compose.runtime.LaunchedEffect(src?.file) { state.loadConvertTextSurvey() }
    state.textDone?.let { d ->
        val r = d.result
        LeafBanner("Done: ${r.words} word${if (r.words == 1) "" else "s"} from ${r.pages} page${if (r.pages == 1) "" else "s"}", "Saved as \"${d.file.name}\" next to the PDF. The original PDF was not changed. Look it over before you rely on it: Leaf works out headings and lists from how the pages look.", BannerKind.Info, Modifier.fillMaxWidth())
        if (r.pagesWithoutText.isNotEmpty()) LeafBanner("Page${if (r.pagesWithoutText.size == 1) "" else "s"} ${pageList(r.pagesWithoutText)} had no words", "Those pages are pictures of text, such as a scan, so there was nothing to save. Use Scan to text on the PDF first, then save the words of the copy it makes.", BannerKind.Warning, Modifier.fillMaxWidth())
        var openNote by androidx.compose.runtime.remember(d) { androidx.compose.runtime.mutableStateOf<String?>(null) }
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            LeafButton("Open the file", { openNote = if (runCatching { java.awt.Desktop.getDesktop().open(d.file) }.isSuccess) null else "Windows has no program set to open .${d.file.extension} files. Use \"Show it in its folder\", or open the file from Notepad." }, kind = ButtonKind.Primary, icon = LeafIcons.Subject)
            LeafButton("Show it in its folder", { onShowFolder(d.file.parentFile) }, kind = ButtonKind.Secondary, icon = LeafIcons.FolderOpen)
        }
        openNote?.let { Txt(it, Leaf.type.caption, c.danger) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("The PDF whose words to save", Leaf.type.title)
        if (src == null) Txt("Choose a PDF. Its words are saved in a new file next to it. You can also drop the PDF on this window.", Leaf.type.body, c.textMuted)
    }
    ConvertSourceCard(state, onChooseFile)
    if (state.convertUnsaved) LeafBanner("Unsaved changes are not included", "This file has changes you have not saved. Convert uses the saved file, so save first if you want the changes in the words.", BannerKind.Warning, Modifier.fillMaxWidth())
    if (src == null) return
    state.convertTextSurvey?.let { sv ->
        if (sv.pagesWithText == 0) LeafBanner("This PDF has no words to save", "Its pages are pictures, such as a scan. Use Scan to text first, then save the words of the copy it makes.", BannerKind.Warning, Modifier.fillMaxWidth())
        else if (sv.pagesWithText < sv.pages) LeafBanner("${sv.pages - sv.pagesWithText} of ${sv.pages} pages have no words", "Pages that are pictures, such as scans, give nothing to save. Use Scan to text first if you need them.", BannerKind.Warning, Modifier.fillMaxWidth())
    }
    if (state.convertCopyLimited == true) {
        LeafBanner("Copying is switched off for this file", "The person who made this file turned off copying its words. Type its owner password to save them anyway. The owner password is the one that changes what people may do with the file, not the one that opens it.", BannerKind.Warning, Modifier.fillMaxWidth())
        LeafTextInput(state.textOwnerPassword, { state.textOwnerPassword = it }, Modifier.width(320.dp), placeholder = "Owner password", masked = true, enabled = !working)
    }
    val range = state.convertPages()
    val problem = (range as? RangeResult.Problem)?.message
    val pages = (range as? RangeResult.Pages)?.pages.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Which pages?", Leaf.type.title)
        Txt("Leave this empty for every page, or write pages like 1-3, 5.", Leaf.type.body, c.textMuted)
        LeafTextInput(state.convertRange, { state.convertRange = it }, Modifier.width(320.dp), placeholder = "All pages", error = problem, enabled = !working)
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt("What kind of file?", Leaf.type.title)
        leaf.pdf.TextFormat.entries.forEach { f -> OptionCard(f.label, f.help, state.textFormat == f, if (f == leaf.pdf.TextFormat.Text) "Simplest" else null) { state.textFormat = f } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Choices", Leaf.type.title)
        LeafToggle(state.textMarkers, { state.textMarkers = it }, "Mark where each page starts", enabled = !working)
        LeafToggle(state.textDropRunning, { state.textDropRunning = it }, "Leave out page numbers and repeating headers or footers", enabled = !working)
        Txt("Looks at the top and bottom of each page. A header or footer is only recognised when it repeats on three or more of the pages you save.", Leaf.type.caption, c.textMuted)
        if (state.textFormat == leaf.pdf.TextFormat.Text) {
            LeafToggle(state.textKeepLines, { state.textKeepLines = it }, "Keep each line as it is in the PDF", enabled = !working)
            Txt("Off: lines of a paragraph are joined, which is easier to read and to paste. On: every line stays its own line, which suits tables and poems.", Leaf.type.caption, c.textMuted)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("What to expect", Leaf.type.title)
        Txt("Leaf works out headings, paragraphs, lists, bold and italic from how the pages look. Tables and columns come out as plain lines, and pictures are not included. A word split by a hyphen at the end of a line is joined back together.", Leaf.type.body, c.textMuted)
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        val why = when {
            working -> "Leaf is saving the words."
            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
            problem != null -> "Fix the pages above first."
            pages.isEmpty() -> "There are no pages to read."
            state.convertTextSurvey?.pagesWithText == 0 -> "This PDF has no words to save."
            state.convertCopyLimited == true && state.textOwnerPassword.isEmpty() -> "Type the owner password above first."
            else -> null
        }
        Txt(
            why ?: "The words of ${pages.size} page${if (pages.size == 1) "" else "s"} will be saved as \"${state.textTarget()?.name}\" next to the original. The original is not changed.",
            Leaf.type.body, if (why == null) c.text else c.textMuted,
        )
        Row { LeafButton("Save the words", onStart, kind = ButtonKind.Primary, icon = LeafIcons.Subject, enabled = why == null) }
    }
}

@Composable
private fun PicturesToPdf(state: AppState, onAdd: () -> Unit, onStart: () -> Unit, onOpenPdf: (java.io.File) -> Unit, onShowFolder: (java.io.File) -> Unit, onAddComic: () -> Unit = {}) {
    val c = Leaf.colors
    val working = state.convertProgress != null
    val busy = state.busy != null
    state.pdfFromPicturesDone?.let { d ->
        LeafBanner("Done: a PDF with ${d.pages} page${if (d.pages == 1) "" else "s"}", "It is saved as \"${d.file.name}\" next to the first picture. The pictures were not changed.", BannerKind.Info, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            LeafButton("Open the PDF", { onOpenPdf(d.file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
            LeafButton("Show it in its folder", { onShowFolder(d.file.parentFile) }, kind = ButtonKind.Secondary)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("The pictures", Leaf.type.title)
        Txt("Each picture becomes one page, in the order shown here. You can also drop pictures on this window. Leaf reads PNG, JPG, BMP, GIF and TIFF.", Leaf.type.body, c.textMuted)
    }
    if (state.convertPictures.isEmpty()) {
        LeafSurfaceCard(Modifier.fillMaxWidth()) { Txt("No pictures yet. Choose some to begin.", Leaf.type.body, c.textMuted) }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            state.convertPictures.forEachIndexed { i, f ->
                LeafSurfaceCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("${i + 1}", Leaf.type.label, c.textMuted, Modifier.width(28.dp))
                        Txt(f.name, Leaf.type.body, c.text, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LeafIconButton(LeafIcons.ExpandLess, "Move ${f.name} up", { state.movePicture(i, i - 1) }, enabled = i > 0 && !working)
                        LeafIconButton(LeafIcons.ExpandMore, "Move ${f.name} down", { state.movePicture(i, i + 1) }, enabled = i < state.convertPictures.size - 1 && !working)
                        LeafIconButton(LeafIcons.Close, "Remove ${f.name} from the list", { state.removePicture(i) }, enabled = !working)
                    }
                }
            }
        }
    }
    state.scanNote?.let { LeafBanner("Scanned", it, BannerKind.Info, Modifier.fillMaxWidth()) }
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) { LeafButton(if (state.scanning) "Waiting for the scanner..." else if (state.convertPictures.isEmpty()) "Scan a page" else "Scan another page", { state.scanPage() }, kind = ButtonKind.Secondary, icon = LeafIcons.Image, enabled = !working && !busy && !state.scanning) }
    if (state.convertPictures.isEmpty()) Txt("Scanning opens Windows' own scan window. Put the page on the scanner first. Leaf keeps each scan as a picture in the folder \"Leaf scans\" in Documents.", Leaf.type.caption, c.textMuted)
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) { LeafButton(if (state.convertPictures.isEmpty()) "Choose pictures" else "Add more pictures", onAdd, kind = if (state.convertPictures.isEmpty()) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.Add, enabled = !busy) ; LeafButton("Add a comic book (.cbz)", onAddComic, kind = ButtonKind.Secondary, icon = LeafIcons.Add, enabled = !busy) }
    if (state.convertPictures.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt("How big are the pages?", Leaf.type.title)
        PageFit.entries.forEach { f -> OptionCard(f.label, f.help, state.pageFit == f, if (f == PageFit.A4) "Recommended" else null) { state.pageFit = f } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        val why = when {
            working -> "Leaf is making the PDF."
            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
            else -> null
        }
        val n = state.convertPictures.size
        Txt(
            why ?: "A PDF with $n page${if (n == 1) "" else "s"} will be saved as \"${state.picturesPdfTarget()?.name}\" next to the first picture. The pictures are not changed.",
            Leaf.type.body, if (why == null) c.text else c.textMuted,
        )
        Row { LeafButton("Make the PDF", onStart, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf, enabled = why == null) }
    }
}

@Composable
internal fun OptionCard(title: String, help: String, chosen: Boolean, badge: String?, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(if (chosen) 2.dp else 1.dp, if (chosen) c.accent else c.border, shape)
            .focusVisible().clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = chosen }.padding(LeafSpace.s4.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(title, Leaf.type.heading, modifier = Modifier.weight(1f))
            if (badge != null) LeafBadge(badge)
        }
        Txt(help, Leaf.type.body, c.textMuted)
    }
}
