package leaf.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** Convert > "Other files to PDF": Office, web, text, XPS, DjVu and e-book files, each turned into a PDF by the free program that reads it. */
@Composable
fun DocsToPdf(state: AppState, onChooseFile: () -> Unit, onOpenPdf: (java.io.File) -> Unit, onShowFolder: (java.io.File) -> Unit) {
    val c = Leaf.colors
    val busy = state.busy != null
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt("Choose a Word, Excel, PowerPoint, OpenDocument, web page, text, XPS, DjVu or e-book file. Leaf makes a PDF next to it and does not change the original. Nothing is sent anywhere.", Leaf.type.body, c.textMuted)
        state.docError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
        state.docDone?.let { (file, tool) ->
            LeafBanner("Done: ${file.name}", "Made with $tool and saved next to the original. Look through it before you send it on.", BannerKind.Info, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                LeafButton("Open the PDF", { onOpenPdf(file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
                LeafButton("Show it in its folder", { onShowFolder(file.parentFile) }, kind = ButtonKind.Secondary)
            }
        }
        LeafSurfaceCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                Txt(state.docSource?.name ?: "No file chosen yet", Leaf.type.heading, if (state.docSource == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                LeafButton(if (state.docSource == null) "Choose a file" else "Choose another", onChooseFile, kind = if (state.docSource == null) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.Add, enabled = !busy)
            }
        }
        state.docSource?.let { src ->
            val kind = state.docKinds.firstOrNull { src.extension.lowercase() in it.extensions }
            if (kind == null) LeafBanner("Leaf cannot read .${src.extension} files", "Choose one of the kinds listed below.", BannerKind.Warning, Modifier.fillMaxWidth())
            else if (!kind.available) LeafBanner("${kind.tool} is needed", kind.missingHelp, BannerKind.Warning, Modifier.fillMaxWidth())
            else {
                Txt(if (state.docWorking) "Making the PDF with ${kind.tool}. Big files can take a minute." else "The PDF will be saved as \"${state.docTarget()?.name}\" and made with ${kind.tool}.", Leaf.type.body)
                Row { LeafButton(if (state.docWorking) "Working..." else "Make the PDF", { state.convertDocument() }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf, enabled = !busy && !state.docWorking) }
            }
        }
        Txt("What Leaf can turn into PDF", Leaf.type.label)
        for (k in state.docKinds) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            LeafBadge(if (k.available) "Ready" else "Not installed", if (k.available) BadgeKind.Accent else BadgeKind.Warning)
            Column(Modifier.weight(1f)) {
                Txt(k.label, Leaf.type.body)
                Txt(".${k.extensions.joinToString(", .")} - uses ${k.tool}" + if (k.available) "" else ". ${k.missingHelp}", Leaf.type.caption, c.textMuted)
            }
        }
    }
}
