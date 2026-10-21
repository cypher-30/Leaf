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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.PrintFit
import leaf.pdf.PrintSides
import leaf.pdf.RangeResult
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

private val PAGE_CHOICES = listOf("All pages", "This page", "Odd pages", "Even pages", "Choose pages")

/** The Print page: printer, pages, copies, paper size, two sides, black and white, and saved settings. It covers the window; Back (or Esc) returns to the file. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrintScreen(state: AppState, onShowQueue: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val doc = state.doc
    val working = state.printProgress != null
    val busy = state.busy != null && !working
    val list = state.printers
    val info = state.printerInfo
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closePrint() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack, enabled = !working)
            Txt("Print", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    state.printDone?.let { d ->
                        LeafBanner("Sent to the printer", "${d.pages} page${if (d.pages == 1) "" else "s"}${if (d.copies > 1) ", ${d.copies} copies," else ""} went to \"${d.printer}\". Leaf has handed the job to Windows. If nothing comes out, look at the print queue.", BannerKind.Info, Modifier.fillMaxWidth())
                        Row { LeafButton("Show the print queue", onShowQueue, kind = ButtonKind.Secondary) }
                    }
                    if (working) LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            val (done, total) = state.printProgress!!
                            Txt(if (done >= total) "Finishing..." else "Sending page ${done + 1} of $total...", Leaf.type.heading)
                            LeafProgress(if (total == 0) 0f else done.toFloat() / total, Modifier.fillMaxWidth())
                            Txt("You can stop at any time. Pages already sent may still come out of the printer.", Leaf.type.caption, c.textMuted)
                            Row { LeafButton("Stop", { state.stopPrint() }, kind = ButtonKind.Secondary) }
                        }
                    }

                    LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                            Txt(doc?.sourceName ?: "No file open", Leaf.type.heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Txt(if (doc == null) "Open a file to print it." else "${doc.view.pageCount} page${if (doc.view.pageCount == 1) "" else "s"}. Prints what you see now, including changes you have not saved.", Leaf.type.caption, c.textMuted)
                        }
                    }

                    // Saved settings
                    if (state.printPresets.isNotEmpty() || list?.isNotEmpty() == true) Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        Txt("Saved settings", Leaf.type.title)
                        if (state.printPresets.isEmpty()) Txt("Save the printer, copies, paper size and sides you use often, then bring them back in one click.", Leaf.type.body, c.textMuted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                            state.printPresets.forEach { p ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    LeafButton(p.name, { state.applyPrintPreset(p) }, kind = ButtonKind.Secondary, enabled = !working)
                                    LeafIconButton(LeafIcons.Close, "Delete the saved settings ${p.name}", { state.deletePrintPreset(p.name) }, enabled = !working)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
                            LeafTextInput(state.printPresetName, { state.printPresetName = it.take(30) }, Modifier.width(240.dp), placeholder = "A name, like Double sided", enabled = !working)
                            LeafButton("Save these settings", { state.savePrintPreset() }, kind = ButtonKind.Secondary, enabled = state.printPresetName.isNotBlank() && state.printerChosen != null && !working)
                        }
                    }

                    // Printer
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                        Txt("Printer", Leaf.type.title)
                        when {
                            list == null -> Txt("Looking for printers...", Leaf.type.body, c.textMuted)
                            list.isEmpty() -> LeafBanner("No printers found", "Windows has one built in, \"Microsoft Print to PDF\", which saves a PDF instead of printing on paper. To print on paper, add a printer in Windows Settings, then come back.", BannerKind.Warning, Modifier.fillMaxWidth())
                            else -> {
                                list.forEach { p -> OptionCard(p.name, listOfNotNull(if (p.canTwoSided) "Two-sided" else null, if (p.canBlackAndWhite) "Black and white" else null).joinToString(", ").ifEmpty { "Basic printing" }, state.printerChosen == p.name, if (p.isDefault) "Windows default" else null) { if (!working) state.printerChosen = p.name } }
                                Row { LeafButton("Look again", { state.loadPrinters() }, kind = ButtonKind.Quiet, enabled = !working) }
                            }
                        }
                    }

                    if (list?.isNotEmpty() == true) {
                        // Pages
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            Txt("Which pages?", Leaf.type.title)
                            LeafSegmented(PAGE_CHOICES, state.printPagesMode, { if (!working) state.printPagesMode = it })
                            if (state.printPagesMode == 4) {
                                Txt("Write pages like 1-3, 5.", Leaf.type.body, c.textMuted)
                                LeafTextInput(state.printRange, { state.printRange = it }, Modifier.width(320.dp), placeholder = "For example 1-3, 5", error = (state.printPages() as? RangeResult.Problem)?.message?.takeIf { state.printRange.isNotBlank() }, enabled = !working)
                            }
                            val n = (state.printPages() as? RangeResult.Pages)?.pages?.size
                            if (n != null) Txt("$n page${if (n == 1) "" else "s"} will be printed.", Leaf.type.caption, c.textMuted)
                        }

                        // Copies
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            Txt("Copies", Leaf.type.title)
                            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.Top) {
                                LeafButton("-", { state.printCopies = ((state.printCopiesValue() ?: 1) - 1).coerceAtLeast(1).toString() }, kind = ButtonKind.Secondary, enabled = !working && (state.printCopiesValue() ?: 1) > 1)
                                LeafTextInput(state.printCopies, { state.printCopies = it.filter { ch -> ch.isDigit() }.take(2) }, Modifier.width(80.dp), error = if (state.printCopiesValue() == null) "1 to 99" else null, enabled = !working)
                                LeafButton("+", { state.printCopies = ((state.printCopiesValue() ?: 0) + 1).coerceAtMost(99).toString() }, kind = ButtonKind.Secondary, enabled = !working && (state.printCopiesValue() ?: 1) < 99)
                            }
                            if ((state.printCopiesValue() ?: 1) > 1) Txt("Copies come out in order: the whole file, then the whole file again.", Leaf.type.caption, c.textMuted)
                        }

                        // Size on paper
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("Size on the paper", Leaf.type.title)
                            PrintFit.entries.forEach { f -> OptionCard(f.label, f.help, state.printFit == f, if (f == PrintFit.Shrink) "Recommended" else null) { if (!working) state.printFit = f } }
                        }

                        // Sides and colour
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            Txt("Sides and colour", Leaf.type.title)
                            if (info?.canTwoSided == true) LeafSegmented(PrintSides.entries.map { it.label }, state.printSides.ordinal, { if (!working) state.printSides = PrintSides.entries[it] })
                            else Txt("This printer does not offer two-sided printing to Leaf, so pages print on one side.", Leaf.type.caption, c.textMuted)
                            LeafToggle(state.printBlackAndWhite && info?.canBlackAndWhite == true, { state.printBlackAndWhite = it }, "Print in black and white", enabled = !working && info?.canBlackAndWhite == true)
                            if (info?.canBlackAndWhite != true) Txt("This printer does not offer a black and white setting to Leaf.", Leaf.type.caption, c.textMuted)
                        }
                    }

                    // Go
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        val why = if (working) "Leaf is sending the pages." else state.printProblem()
                        val n = (state.printPages() as? RangeResult.Pages)?.pages?.size ?: 0
                        val copies = state.printCopiesValue() ?: 1
                        Txt(why ?: "Leaf will send $n page${if (n == 1) "" else "s"}${if (copies > 1) " $copies times" else ""} to \"${state.printerChosen}\". Your file is not changed.", Leaf.type.body, if (why == null) c.text else c.textMuted)
                        Row { LeafButton("Print", { state.printNow() }, kind = ButtonKind.Primary, icon = LeafIcons.Print, enabled = why == null && !busy) }
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}
