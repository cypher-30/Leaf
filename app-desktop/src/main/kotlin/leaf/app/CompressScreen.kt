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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.CompressPreset
import leaf.pdf.sizeLabel
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The Compress page. It covers the window; Back (or Esc) returns to whatever was open. */
@Composable
fun CompressScreen(state: AppState, onChooseFile: () -> Unit, onCompress: () -> Unit, onOpenResult: (java.io.File) -> Unit, onShowFolder: (java.io.File) -> Unit, modifier: Modifier = Modifier, onChooseDamaged: () -> Unit = {}) {
    val c = Leaf.colors
    val src = state.compressSource
    val busy = state.busy != null
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeCompress() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack)
            Txt("Compress", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    state.compressDone?.let { d ->
                        val r = d.result
                        if (r.written) {
                            LeafBanner("Done: ${r.savedPercent}% smaller", "${sizeLabel(r.beforeBytes)} became ${sizeLabel(r.afterBytes)}. " + (if (r.imagesChanged == 0) "No picture needed changing; the file's inner structure was packed more tightly. " else "${r.imagesChanged} of ${r.imagesTotal} picture${if (r.imagesTotal == 1) "" else "s"} were made smaller. ") + "The text, links and notes were not touched, and the original was not changed.", BannerKind.Info, Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                LeafButton("Open the smaller file", { onOpenResult(d.file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
                                LeafButton("Show it in its folder", { onShowFolder(d.file.parentFile) }, kind = ButtonKind.Secondary)
                            }
                        } else {
                            LeafBanner("Nothing saved: it would not be smaller", "With ${d.preset.label}, Leaf could not make this file noticeably smaller, so it did not make a copy." + (if (d.preset != CompressPreset.Strong) " You can try a stronger setting." else ""), BannerKind.Info, Modifier.fillMaxWidth())
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("The PDF to make smaller", Leaf.type.title)
                        if (src == null) Txt("Choose the PDF you want to shrink, for example before sending it by email. You can also drop it on this window.", Leaf.type.body, c.textMuted)
                    }
                    LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                                Txt(src?.file?.name ?: "No file chosen yet", Leaf.type.heading, if (src == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (src != null) Txt("${sizeLabel(src.survey.fileBytes)}, ${src.survey.pages} page${if (src.survey.pages == 1) "" else "s"}", Leaf.type.caption, c.textMuted)
                            }
                            LeafButton(if (src == null) "Choose a PDF" else "Choose another", onChooseFile, kind = if (src == null) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = !busy)
                        }
                    }
                    if (state.compressUnsaved) LeafBanner("Unsaved changes are not included", "This file has changes you have not saved. Compress uses the saved file, so save first if you want the changes in the smaller copy.", BannerKind.Warning, Modifier.fillMaxWidth())
                    CopyLimitNotice(state.copyLimits, state.compressSource?.file, "pages and pictures", enabled = !busy)
                    if (src != null) {
                        val s = src.survey
                        Txt(
                            when {
                                s.images == 0 -> "This PDF has no pictures, so there is very little Leaf can shrink."
                                s.imageBytes < s.fileBytes / 5 -> "This PDF has ${s.images} picture${if (s.images == 1) "" else "s"}, but they are only a small part of it (${sizeLabel(s.imageBytes)}), so the saving will be small."
                                else -> "This PDF has ${s.images} picture${if (s.images == 1) "" else "s"} making up ${sizeLabel(s.imageBytes)} of its ${sizeLabel(s.fileBytes)}. That is where the saving comes from."
                            },
                            Leaf.type.body, c.textMuted,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("How small?", Leaf.type.title)
                            CompressPreset.entries.forEach { p -> PresetCard(p, state.compressPreset == p) { state.compressPreset = p } }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            val target = state.compressTarget()
                            val why = if (busy) "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}." else if (state.compressSource?.file?.let { state.copyLimits.blocks(it) } == true) CopyLimits.WHY else null
                            Txt(why ?: "The smaller copy is saved as \"${target?.name}\" next to the original. The original is not changed, and nothing is saved if the copy would not be smaller.", Leaf.type.body, if (why == null) c.text else c.textMuted)
                            Row { LeafButton("Make a smaller copy", onCompress, kind = ButtonKind.Primary, icon = LeafIcons.Compress, enabled = why == null) }
                        }
                    }
                    if (src != null) Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        Txt("Other copies of this PDF", Leaf.type.title)
                        state.finishError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
                        state.finishDone?.let { (file, head, body) ->
                            LeafBanner(head, body, BannerKind.Info, Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                LeafButton("Open it", { onOpenResult(file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
                                LeafButton("Show it in its folder", { onShowFolder(file.parentFile) }, kind = ButtonKind.Secondary)
                            }
                        }
                        Txt("Fast web view", Leaf.type.label)
                        Txt("For a PDF you will put on a website: the first page appears at once while the rest is still loading.", Leaf.type.body, c.textMuted)
                        Row { LeafButton("Make a fast web copy", { state.makeFastWebCopy() }, kind = ButtonKind.Secondary, enabled = !busy) }
                        Txt("Archive copy (PDF/A)", Leaf.type.label)
                        Txt("For long-term keeping, or when an office or court asks for PDF/A. Fonts are put inside the file and colours become RGB. Notes that PDF/A does not allow are left out, and Leaf tells you how many.", Leaf.type.body, c.textMuted)
                        LeafSegmented(listOf("PDF/A-1", "PDF/A-2 (recommended)", "PDF/A-3"), state.finishPart - 1, { state.finishPart = it + 1 })
                        Row { LeafButton("Make an archive copy", { state.makePdfACopy() }, kind = ButtonKind.Secondary, enabled = !busy) }
                    }
                    // Repair a damaged file
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        Txt("Repair a damaged PDF", Leaf.type.title)
                        Txt("If a PDF will not open, or opens with pages missing, Leaf can try to rebuild it into a clean copy. Pages it cannot read are left out and it tells you which. The original is not changed. If your PDF opens fine, you do not need this.", Leaf.type.body, c.textMuted)
                        state.repairError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
                        state.repairDone?.let { (file, r) ->
                            val lostText = if (r.lostPages.isEmpty()) "" else " Pages left out because they could not be read: ${r.lostPages.joinToString(", ") { (it + 1).toString() }}."
                            val partsText = if (r.removedParts == 0) "" else " ${r.removedParts} damaged picture${if (r.removedParts == 1) " was" else "s were"} taken off pages that were otherwise kept."
                            LeafBanner("Rebuilt: ${r.pagesKept} of ${r.pagesFound} page${if (r.pagesFound == 1) "" else "s"} kept", "Saved as \"${file.name}\" next to the original.$lostText$partsText Look through it before you rely on it.", if (r.lostPages.isEmpty() && r.removedParts == 0) BannerKind.Info else BannerKind.Warning, Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                LeafButton("Open the repaired copy", { onOpenResult(file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
                                LeafButton("Show it in its folder", { onShowFolder(file.parentFile) }, kind = ButtonKind.Secondary)
                            }
                        }
                        LeafSurfaceCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                                Txt(state.repairFile?.name ?: "No damaged file chosen yet", Leaf.type.heading, if (state.repairFile == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                LeafButton(if (state.repairFile == null) "Choose the damaged PDF" else "Choose another", onChooseDamaged, kind = ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = !busy)
                            }
                        }
                        if (state.repairFile != null) Row { LeafButton("Make a repaired copy", { state.repair() }, kind = ButtonKind.Primary, icon = LeafIcons.Compress, enabled = !busy) }
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}

@Composable
private fun PresetCard(p: CompressPreset, chosen: Boolean, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(if (chosen) 2.dp else 1.dp, if (chosen) c.accent else c.border, shape)
            .focusVisible().clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = chosen }.padding(LeafSpace.s4.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(p.label, Leaf.type.heading, modifier = Modifier.weight(1f))
            if (p == CompressPreset.Balanced) LeafBadge("Recommended")
        }
        Txt(p.help, Leaf.type.body, c.textMuted)
    }
}
