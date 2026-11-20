package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.SplitMode
import leaf.pdf.pagesLabel
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

private const val PREVIEW_ROWS = 40

private val MODES = listOf(
    SplitMode.EveryFewPages to "Every few pages",
    SplitMode.PageRanges to "Page ranges",
    SplitMode.AfterPages to "After certain pages",
    SplitMode.OddAndEven to "Odd and even pages",
    SplitMode.EverySinglePage to "Every page",
    SplitMode.ByBookmark to "By bookmarks",
    SplitMode.BySize to "By file size",
    SplitMode.ByText to "By words on the page",
)

private fun modeHelp(m: SplitMode) = when (m) {
    SplitMode.EveryFewPages -> "Each new file has the same number of pages. The last one may be shorter."
    SplitMode.PageRanges -> "Each comma makes one new file with just those pages. For example 1-3, 5, 7-9 makes three files."
    SplitMode.AfterPages -> "A new file starts on the page after each page you type. For example 3, 7 makes three files."
    SplitMode.OddAndEven -> "Two files: one with pages 1, 3, 5 and so on, and one with pages 2, 4, 6 and so on. Useful for double-sided scans."
    SplitMode.EverySinglePage -> "One new file for every page."
    SplitMode.ByBookmark -> "A new file starts at each bookmark (the clickable list of chapters some PDFs have). Choose how deep in the list to cut, and optionally only the bookmarks with certain words in their title."
    SplitMode.ByText -> "A new file starts on each page that has the words you type, such as Invoice or Chapter. Handy for a pile of scans or letters joined into one file."
    SplitMode.BySize -> "Each new file is no bigger than the size you choose, for example to send by email. Leaf measures the real files, so the sizes below are what you get."
}

/** The Split page. It covers the window; Back (or Esc) returns to whatever was open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitScreen(state: AppState, onChooseFile: () -> Unit, onSplit: () -> Unit, onShowFolder: (java.io.File) -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val src = state.splitSource
    val plan = state.splitPlan
    val names = state.splitNameList
    val busy = state.busy != null
    androidx.compose.runtime.LaunchedEffect(src?.file, state.splitMode, state.splitMegabytes) { if (state.splitMode == SplitMode.BySize) state.refreshSizePlan() }
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeSplit() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack)
            Txt("Split", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
            if (plan != null && plan.problem == null) LeafBadge("${plan.pieces.size} new file${if (plan.pieces.size == 1) "" else "s"}")
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    state.splitDone?.let { d ->
                        LeafBanner("Done: ${d.count} new files", "They are in the folder \"${d.folder.name}\", next to the original. The original was not changed." + if (d.largestBytes > 0L && state.splitMode == SplitMode.BySize) " The biggest file is ${leaf.pdf.sizeLabel(d.largestBytes)}." else "", BannerKind.Info, Modifier.fillMaxWidth())
                        Row { LeafButton("Show the folder", { onShowFolder(d.folder) }, kind = ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("The PDF to split", Leaf.type.title)
                        if (src == null) Txt("Choose the PDF you want to break into smaller files. You can also drop it on this window.", Leaf.type.body, c.textMuted)
                    }
                    LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                                Txt(src?.file?.name ?: "No file chosen yet", Leaf.type.heading, if (src == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (src != null) Txt("${src.pageCount} page${if (src.pageCount == 1) "" else "s"}", Leaf.type.caption, c.textMuted)
                            }
                            LeafButton(if (src == null) "Choose a PDF" else "Choose another", onChooseFile, kind = if (src == null) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = !busy)
                        }
                    }
                    if (state.splitUnsaved) LeafBanner("Unsaved changes are not included", "This file has changes you have not saved. Split uses the saved file, so save first if you want the changes in the new files.", BannerKind.Warning, Modifier.fillMaxWidth())
                    CopyLimitNotice(state.copyLimits, state.splitSource?.file, "pages", enabled = !busy)
                    if (src != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("Where should it split?", Leaf.type.title)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                for ((m, label) in MODES) LeafButton(label, { state.splitMode = m; }, kind = if (state.splitMode == m) ButtonKind.Primary else ButtonKind.Secondary)
                            }
                            Txt(modeHelp(state.splitMode), Leaf.type.body, c.textMuted)
                            when (state.splitMode) {
                                SplitMode.EveryFewPages -> LeafTextInput(state.splitFew, { state.splitFew = it }, Modifier.width(160.dp), placeholder = "Pages per file")
                                SplitMode.PageRanges -> LeafTextInput(state.splitRanges, { state.splitRanges = it }, Modifier.fillMaxWidth(), placeholder = "For example 1-3, 5, 7-9")
                                SplitMode.AfterPages -> LeafTextInput(state.splitAfter, { state.splitAfter = it }, Modifier.width(260.dp), placeholder = "For example 3, 7")
                                SplitMode.ByBookmark -> BookmarkChoices(state)
                                SplitMode.BySize -> SizeChoices(state)
                                SplitMode.ByText -> TextChoices(state)
                                else -> {}
                            }
                            plan?.problem?.let { Txt(it, Leaf.type.caption, if (plan.pending) c.textMuted else c.danger) }
                            if (state.splitMode == SplitMode.BySize && plan != null && plan.problem == null) {
                                val big = state.splitSizeResult?.plan?.tooBig.orEmpty()
                                if (big.isNotEmpty()) LeafBanner("${big.size} page${if (big.size == 1) " is" else "s are"} bigger than the limit on ${if (big.size == 1) "its" else "their"} own", "A page cannot be cut in pieces, so ${if (big.size == 1) "it gets" else "each gets"} a file of its own and ${if (big.size == 1) "that file is" else "those files are"} over the limit. Compress the PDF first to make pictures smaller.", BannerKind.Warning, Modifier.fillMaxWidth())
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("Name the files", Leaf.type.title)
                            LeafSurfaceCard(Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                    Txt("Tick the pieces to put in each name. They are joined with a dash.", Leaf.type.body, c.textMuted)
                                    LeafCheckbox(state.nameUseName, { state.nameUseName = it }, "Original name")
                                    LeafCheckbox(state.nameUseNumber, { state.nameUseNumber = it }, "Number (1, 2, 3 ...)")
                                    LeafCheckbox(state.nameUsePages, { state.nameUsePages = it }, "Pages it has (p1-3)")
                                    if (state.splitMode == SplitMode.ByBookmark) LeafCheckbox(state.nameUseTitle, { state.nameUseTitle = it }, "Bookmark title")
                                    if (names.isNotEmpty()) Txt("Example: ${(if (state.splitMode == SplitMode.ByBookmark) names.getOrNull(1) else null) ?: names.first()}.pdf", Leaf.type.mono, c.textMuted)
                                }
                            }
                        }
                        if (plan != null && plan.problem == null) {
                            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                Txt("Preview: ${plan.pieces.size} file${if (plan.pieces.size == 1) "" else "s"}", Leaf.type.title)
                                Txt("These are made only when you press the button. Nothing is changed yet.", Leaf.type.body, c.textMuted)
                                val shape = RoundedCornerShape(LeafRadius.md.dp)
                                Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape)) {
                                    plan.pieces.take(PREVIEW_ROWS).forEachIndexed { i, pages ->
                                        Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                                            Txt("${names[i]}.pdf", Leaf.type.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Txt(pagesLabel(pages) + (plan.notes?.getOrNull(i)?.let { " · $it" } ?: ""), Leaf.type.caption, c.textMuted, maxLines = 1)
                                        }
                                        if (i < minOf(plan.pieces.size, PREVIEW_ROWS) - 1) Spacer(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                                    }
                                }
                                if (plan.pieces.size > PREVIEW_ROWS) Txt("and ${plan.pieces.size - PREVIEW_ROWS} more files.", Leaf.type.caption, c.textMuted)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            val folder = state.splitFolder()
                            val why = when {
                                plan?.pending == true -> "Leaf is still working out the files."
                                plan?.problem != null -> "Fix the problem above first."
                                state.splitSource?.file?.let { state.copyLimits.blocks(it) } == true -> CopyLimits.WHY
                                busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                                else -> null
                            }
                            Txt(
                                why ?: "The new files are saved in a new folder called \"${folder?.name}\" next to the original. The original is not changed.",
                                Leaf.type.body, if (why == null) c.text else c.textMuted,
                            )
                            Row {
                                LeafButton(
                                    if (plan != null && plan.problem == null) "Split into ${plan.pieces.size} file${if (plan.pieces.size == 1) "" else "s"}" else "Split",
                                    onSplit, kind = ButtonKind.Primary, icon = LeafIcons.CallSplit, enabled = why == null,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}

/** By bookmarks: how deep in the bookmark list to cut, and an optional title filter. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookmarkChoices(state: AppState) {
    val c = Leaf.colors
    val counts = leaf.pdf.bookmarkLevels(state.splitBookmarks.orEmpty())
    if (counts.isEmpty()) return
    Txt("Which bookmarks", Leaf.type.label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        counts.take(4).forEachIndexed { i, n ->
            val level = i + 1
            LeafButton(if (level == 1) "Top level ($n)" else "Level $level ($n)", { state.splitLevel = level }, kind = if (state.splitLevel == level) ButtonKind.Primary else ButtonKind.Secondary)
        }
        if (counts.size > 1) LeafButton("Every level (${counts.sum()})", { state.splitLevel = 0 }, kind = if (state.splitLevel == 0) ButtonKind.Primary else ButtonKind.Secondary)
    }
    Txt("Top level means the main chapters; the next level are the headings inside them. The number is how many bookmarks are at that level.", Leaf.type.caption, c.textMuted)
    Txt("Only bookmarks with these words in the title (optional)", Leaf.type.label)
    LeafTextInput(state.splitPattern, { state.splitPattern = it }, Modifier.fillMaxWidth(), placeholder = "For example Chapter")
    Txt("Capital letters do not matter. For more control you can use a pattern: ^Chapter \\d+ means titles that start with the word Chapter and a number. Leave this empty to use every bookmark at the level.", Leaf.type.caption, c.textMuted)
}

/** By size: the biggest a new file may be. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SizeChoices(state: AppState) {
    val c = Leaf.colors
    Txt("Biggest size of one new file, in megabytes (MB)", Leaf.type.label)
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
        LeafTextInput(state.splitMegabytes, { state.splitMegabytes = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(8) }, Modifier.width(140.dp), placeholder = "10")
        Txt("MB", Leaf.type.body, c.textMuted)
        if (state.splitSizeWorking) Txt("Measuring...", Leaf.type.caption, c.textMuted)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        listOf("5", "10", "20", "25").forEach { v -> LeafButton("$v MB", { state.splitMegabytes = v }, kind = ButtonKind.Quiet) }
    }
    Txt("Many email programs refuse files over 20 or 25 MB. Pages are never cut in half, and a picture that several pages share is saved again in every file that needs it, so the files can add up to more than the original.", Leaf.type.caption, c.textMuted)
}

/** By words: the words a page must have to start a new file. */
@Composable
private fun TextChoices(state: AppState) {
    val c = Leaf.colors
    androidx.compose.runtime.LaunchedEffect(state.splitSource?.file, state.splitMode, state.busy == null) { state.loadSplitTexts() }
    Txt("Words that start a new file", Leaf.type.label)
    LeafTextInput(state.splitText, { state.splitText = it }, Modifier.fillMaxWidth(), placeholder = "For example Invoice")
    Txt("Capital letters do not matter. The pages before the first one that has the words make a file of their own, so no page is lost. A scanned page has no words to find until OCR has been run on it. For more control you can use a pattern: ^Invoice \\d+ means a line that starts with Invoice and a number.", Leaf.type.caption, c.textMuted)
}
