package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.OcrQuality
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** "About 2 minutes" for [pages] pages: a rough guess from the speed measured on one laptop, shared by the cores in use. */
fun ocrEstimate(pages: Int, quality: OcrQuality, workers: Int = minOf(4, maxOf(1, Runtime.getRuntime().availableProcessors() / 2))): String {
    val seconds = pages.toLong() * quality.secondsPerPage / workers
    return when {
        seconds < 20 -> "less than half a minute"
        seconds < 90 -> "about a minute"
        seconds < 3600 -> "about ${(seconds + 30) / 60} minutes"
        else -> "about ${"%.1f".format(seconds / 3600.0)} hours"
    }
}

/** The Scan to text page. It covers the window; Back (or Esc) returns to whatever was open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OcrScreen(state: AppState, onChooseFile: () -> Unit, onStart: () -> Unit, onOpenResult: (java.io.File) -> Unit, onShowFolder: (java.io.File) -> Unit, onLanguageFolder: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val src = state.ocrSource
    val working = state.ocrProgress != null
    val busy = state.busy != null
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeOcr() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack, enabled = !working)
            Txt("Scan to text", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    state.ocrProgress?.let { (done, total) ->
                        LeafSurfaceCard(Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                Txt("Reading page $done of $total...", Leaf.type.heading)
                                LeafProgress(if (total == 0) 0f else done.toFloat() / total, Modifier.fillMaxWidth())
                                Txt("Nothing is saved until every page has been read. You can stop at any time.", Leaf.type.caption, c.textMuted)
                                Row { LeafButton("Stop", { state.stopOcr() }, kind = ButtonKind.Secondary) }
                            }
                        }
                    }
                    state.ocrDone?.let { d ->
                        val r = d.result
                        if (r.written) {
                            LeafBanner("Done: ${r.pagesRead} page${if (r.pagesRead == 1) "" else "s"} can now be searched", "Leaf found ${r.words} words. " + (if (r.pagesSkipped > 0) "${r.pagesSkipped} page${if (r.pagesSkipped == 1) "" else "s"} already had text and ${if (r.pagesSkipped == 1) "was" else "were"} left alone. " else "") + "The pages look exactly the same; the words are added invisibly behind them. The original was not changed.", BannerKind.Info, Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                LeafButton("Open the searchable file", { onOpenResult(d.file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
                                LeafButton("Show it in its folder", { onShowFolder(d.file.parentFile) }, kind = ButtonKind.Secondary)
                            }
                        } else if (r.pagesSkipped > 0 && r.pagesRead == 0 && r.words == 0 && d.allSkipped) {
                            LeafBanner("Nothing to do: every page already has text", "Leaf did not make a copy. If you think a page should be read again, untick \"Leave pages that already have text alone\".", BannerKind.Info, Modifier.fillMaxWidth())
                        } else {
                            LeafBanner("No words found", "Leaf could not read any words, so it did not make a copy. Try Careful, check the language, or look at the pages: very faint, blurry or handwritten pages cannot be read.", BannerKind.Warning, Modifier.fillMaxWidth())
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("The scanned PDF", Leaf.type.title)
                        if (src == null) Txt("Choose a PDF made from scanned pages (pictures of paper). Leaf reads the words and makes a copy you can search and copy text from. You can also drop it on this window.", Leaf.type.body, c.textMuted)
                    }
                    LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                                Txt(src?.file?.name ?: "No file chosen yet", Leaf.type.heading, if (src == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (src != null) Txt("${src.survey.pages} page${if (src.survey.pages == 1) "" else "s"}, ${src.survey.pagesWithText} already with text", Leaf.type.caption, c.textMuted)
                            }
                            LeafButton(if (src == null) "Choose a PDF" else "Choose another", onChooseFile, kind = if (src == null) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = !busy)
                        }
                    }
                    if (state.ocrUnsaved) LeafBanner("Unsaved changes are not included", "This file has changes you have not saved. Scan to text uses the saved file, so save first if you want the changes in the copy.", BannerKind.Warning, Modifier.fillMaxWidth())
                    CopyLimitNotice(state.copyLimits, state.ocrSource?.file, "pages", enabled = !busy)
                    if (src != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("What language is it in?", Leaf.type.title)
                            Txt("Tick every language that appears on the pages. Fewer is faster and more accurate.", Leaf.type.body, c.textMuted)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                state.ocrLanguages.forEach { l -> LeafCheckbox(l.code in state.ocrChosen, { state.toggleOcrLanguage(l.code) }, if (l.bundled) l.name else "${l.name} (added by you)") }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                LeafButton("Open the language folder", onLanguageFolder, kind = ButtonKind.Quiet)
                                Txt("To add a language, put its \".traineddata\" file in this folder.", Leaf.type.caption, c.textMuted, Modifier.weight(1f))
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("How carefully?", Leaf.type.title)
                            OcrQuality.entries.forEach { q -> QualityCard(q, state.ocrQuality == q) { state.ocrQuality = q } }
                            LeafCheckbox(state.ocrSkipText, { state.ocrSkipText = it }, "Leave pages that already have text alone")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            val toRead = if (state.ocrSkipText) src.survey.pages - src.survey.pagesWithText else src.survey.pages
                            val target = state.ocrTarget()
                            val why = when {
                                working -> "Leaf is reading the pages."
                                busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                                state.ocrSource?.file?.let { state.copyLimits.blocks(it) } == true -> CopyLimits.WHY
                                state.ocrChosen.isEmpty() -> "Tick at least one language."
                                else -> null
                            }
                            Txt(
                                why ?: (if (toRead <= 0) "Every page already has text, so there is nothing to read." else "$toRead page${if (toRead == 1) "" else "s"} to read, ${ocrEstimate(toRead, state.ocrQuality)} on this PC (a rough guess). ") +
                                    "The searchable copy is saved as \"${target?.name}\" next to the original, which is not changed. Nothing is sent anywhere: reading happens on this PC.",
                                Leaf.type.body, if (why == null) c.text else c.textMuted,
                            )
                            Row { LeafButton("Make a searchable copy", onStart, kind = ButtonKind.Primary, icon = LeafIcons.Subject, enabled = why == null && (toRead > 0 || !state.ocrSkipText)) }
                        }
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}

@Composable
private fun QualityCard(q: OcrQuality, chosen: Boolean, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(if (chosen) 2.dp else 1.dp, if (chosen) c.accent else c.border, shape)
            .focusVisible().clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = chosen }.padding(LeafSpace.s4.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(q.label, Leaf.type.heading, modifier = Modifier.weight(1f))
            if (q == OcrQuality.Standard) LeafBadge("Recommended")
        }
        Txt(q.help, Leaf.type.body, c.textMuted)
    }
}
