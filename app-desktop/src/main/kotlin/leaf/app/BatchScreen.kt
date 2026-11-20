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
import leaf.pdf.CompressPreset
import leaf.pdf.OcrQuality
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

private fun BatchStatus.badge(): BadgeKind = when (this) {
    BatchStatus.Done -> BadgeKind.Accent
    BatchStatus.Failed -> BadgeKind.Danger
    BatchStatus.Skipped, BatchStatus.Stopped -> BadgeKind.Warning
    else -> BadgeKind.Neutral
}

/** "3 done, 1 skipped, 1 failed" for what has happened so far; empty when nothing has run. */
fun batchSummary(items: List<BatchItem>): String {
    val n = { s: BatchStatus -> items.count { it.status == s } }
    return listOf(n(BatchStatus.Done) to "done", n(BatchStatus.Skipped) to "skipped", n(BatchStatus.Failed) to "failed", n(BatchStatus.Stopped) to "not done")
        .filter { it.first > 0 }.joinToString(", ") { "${it.first} ${it.second}" }
}

/** The Batch page: pick PDFs, pick one thing to do to all of them, run them one after another and see how each went. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchScreen(state: AppState, onAddFiles: () -> Unit, onChooseFolder: () -> Unit, onShowFolder: (java.io.File) -> Unit, modifier: Modifier = Modifier, onAddFolder: () -> Unit = {}) {
    val c = Leaf.colors
    val running = state.batchRunning
    val busy = state.busy != null && !running
    val items = state.batchItems
    val finished = items.isNotEmpty() && items.none { it.status == BatchStatus.Waiting || it.status == BatchStatus.Working } && items.any { it.status != BatchStatus.Waiting }
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeBatch() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack, enabled = !running)
            Txt("Batch", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }

                    if (running) LeafSurfaceCard(Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            val doneCount = items.count { it.status != BatchStatus.Waiting && it.status != BatchStatus.Working }
                            val current = items.firstOrNull { it.status == BatchStatus.Working }
                            Txt("Working on file ${minOf(doneCount + 1, items.size)} of ${items.size}...", Leaf.type.heading)
                            if (current != null) Txt(current.file.name, Leaf.type.body, c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            LeafProgress((doneCount + (current?.progress ?: 0f)) / items.size.coerceAtLeast(1), Modifier.fillMaxWidth())
                            Txt("A file that cannot be done does not stop the others. Stopping keeps what is already finished.", Leaf.type.caption, c.textMuted)
                            Row { LeafButton("Stop", { state.stopBatch() }, kind = ButtonKind.Secondary) }
                        }
                    }
                    if (finished && !running) {
                        val failed = items.count { it.status == BatchStatus.Failed }
                        LeafBanner("Finished: ${batchSummary(items)}", "Nothing was changed in your original files. " + (if (state.batchFolder != null) "The results are in the folder you chose." else "Each result is next to its original."), if (failed > 0) BannerKind.Warning else BannerKind.Info, Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            state.batchFirstOutput()?.let { o -> LeafButton("Show the results", { onShowFolder(o) }, kind = ButtonKind.Primary, icon = LeafIcons.FolderOpen) }
                            if (failed > 0) LeafButton("Try the failed ones again", { state.retryBatchFailed() }, kind = ButtonKind.Secondary, enabled = !busy)
                            LeafButton("Start over", { state.resetBatch() }, kind = ButtonKind.Quiet)
                        }
                    }

                    // 1. the files
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("1. The PDFs", Leaf.type.title)
                        Txt("Add the files you want to do the same thing to. You can also drop PDFs on this window.", Leaf.type.body, c.textMuted)
                    }
                    if (items.isEmpty()) LeafSurfaceCard(Modifier.fillMaxWidth()) { Txt("No PDFs yet.", Leaf.type.body, c.textMuted) }
                    else Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        items.forEach { item ->
                            LeafSurfaceCard(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                                        Txt(item.file.name, Leaf.type.body, c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (item.note.isNotEmpty()) Txt(item.note, Leaf.type.caption, if (item.status == BatchStatus.Failed) c.danger else c.textMuted)
                                    }
                                    LeafBadge(item.status.label + (if (item.status == BatchStatus.Working && item.progress != null) " ${(item.progress!! * 100).toInt()}%" else ""), item.status.badge())
                                    LeafIconButton(LeafIcons.Close, "Remove ${item.file.name} from the list", { state.removeBatchItem(item) }, enabled = !running)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        LeafButton(if (items.isEmpty()) "Add PDFs" else "Add more PDFs", onAddFiles, kind = if (items.isEmpty()) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.Add, enabled = !running && !busy)
                        LeafButton("Add a whole folder", onAddFolder, kind = ButtonKind.Secondary, icon = LeafIcons.FolderOpen, enabled = !running && !busy)
                        if (items.isNotEmpty()) LeafButton("Clear the list", { state.clearBatch() }, kind = ButtonKind.Quiet, enabled = !running)
                    }
                    if (state.batchUnsaved.isNotEmpty()) LeafBanner("Unsaved changes are not included", "${state.batchUnsaved.joinToString(", ")} ${if (state.batchUnsaved.size == 1) "has" else "have"} changes you have not saved. A batch uses the saved files, so save first if you want the changes included.", BannerKind.Warning, Modifier.fillMaxWidth())

                    if (items.isNotEmpty()) {
                        // 2. the action
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("2. What to do to every PDF", Leaf.type.title)
                            BatchAction.entries.forEach { a -> OptionCard(a.label, a.help, state.batchAction == a, null) { if (!running) state.chooseBatchAction(a) } }
                        }
                        ActionOptions(state, running)
                        BatchCopyLimit(state, running)

                        // 3. where
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                            Txt("3. Where to save the results", Leaf.type.title)
                            OptionCard("Next to each original", "Each result is saved in the same folder as its PDF. Recommended.", state.batchFolder == null, "Recommended") { if (!running) state.batchFolder = null }
                            OptionCard("In one folder", state.batchFolder?.let { "Everything is saved in ${it.path}." } ?: "Choose a folder to collect all the results in.", state.batchFolder != null, null) { if (!running && state.batchFolder == null) onChooseFolder() }
                            if (state.batchFolder != null) Row { LeafButton("Choose a different folder", onChooseFolder, kind = ButtonKind.Secondary, enabled = !running) }
                        }

                        // 4. go
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            val waiting = items.count { it.status == BatchStatus.Waiting }
                            val why = when {
                                running -> "The batch is running."
                                busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                                else -> state.batchProblem()
                            }
                            val note = if (state.batchAction == BatchAction.ScanToText) " Reading scans can take a while." else ""
                            Txt(why ?: ("Leaf will do this to ${if (waiting == items.size) "all ${items.size}" else "$waiting remaining"} PDF${if (items.size == 1) "" else "s"}, one after another. Your originals are not changed." + note), Leaf.type.body, if (why == null) c.text else c.textMuted)
                            Row { LeafButton(if (waiting == items.size) "Start the batch" else "Start again", { state.startBatch() }, kind = ButtonKind.Primary, icon = LeafIcons.SwapHoriz, enabled = why == null) }
                        }
                    }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionOptions(state: AppState, running: Boolean) {
    val c = Leaf.colors
    when (state.batchAction) {
        BatchAction.Compress -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("How small?", Leaf.type.label)
            CompressPreset.entries.forEach { p -> OptionCard(p.label, p.help, state.batchCompress == p, if (p == CompressPreset.Balanced) "Recommended" else null) { if (!running) state.batchCompress = p } }
        }
        BatchAction.ScanToText -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("Languages on the pages", Leaf.type.label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                state.ocrLanguages.forEach { l -> LeafCheckbox(l.code in state.ocrChosen, { state.toggleOcrLanguage(l.code) }, if (l.bundled) l.name else "${l.name} (added by you)", enabled = !running) }
            }
            Txt("How carefully?", Leaf.type.label)
            LeafSegmented(OcrQuality.entries.map { it.label }, state.ocrQuality.ordinal, { if (!running) state.ocrQuality = OcrQuality.entries[it] })
            Txt(state.ocrQuality.help, Leaf.type.caption, c.textMuted)
            LeafCheckbox(state.ocrSkipText, { state.ocrSkipText = it }, "Leave pages that already have text alone", enabled = !running)
        }
        BatchAction.AddPassword, BatchAction.RemovePassword -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt(if (state.batchAction == BatchAction.AddPassword) "Password to open every file" else "The password of the files", Leaf.type.label)
            Txt(if (state.batchAction == BatchAction.AddPassword) "Every file gets this same password. If you forget it, nobody can open the protected copies, not even Leaf." else "Every file must use this password. Files with a different password are reported as failed and the others carry on.", Leaf.type.body, c.textMuted)
            LeafTextInput(state.batchPassword, { state.batchPassword = it }, Modifier.width(320.dp), placeholder = "Password", masked = !state.batchShowPassword, enabled = !running)
            if (state.batchAction == BatchAction.AddPassword) LeafTextInput(state.batchPasswordRepeat, { state.batchPasswordRepeat = it }, Modifier.width(320.dp), placeholder = "Type it again", masked = !state.batchShowPassword, enabled = !running)
            LeafCheckbox(state.batchShowPassword, { state.batchShowPassword = it }, "Show the password while I type")
        }
        BatchAction.Workflow -> WorkflowOptions(state, running)
        BatchAction.Watermark -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("The words of the watermark", Leaf.type.label)
            LeafTextInput(state.batchMarkText, { state.batchMarkText = it.replace("|", "") }, Modifier.width(320.dp), placeholder = "For example DRAFT", enabled = !running)
            LeafCheckbox(state.batchMarkBehind, { state.batchMarkBehind = it }, "Put it behind the page's own words and pictures", enabled = !running)
            Txt("It goes across the middle of every page, light grey. To choose size, colour and angle, use Watermark, header and footer on one file.", Leaf.type.caption, c.textMuted)
        }
        BatchAction.HeaderFooter -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("The words", Leaf.type.label)
            LeafTextInput(state.batchMarkText, { state.batchMarkText = it.replace("|", "") }, Modifier.width(420.dp), placeholder = "For example {file} - page {page} of {pages}", enabled = !running)
            Txt("{page} becomes the page number, {pages} the number of pages, {date} today's date and {file} the file's name.", Leaf.type.caption, c.textMuted)
            Txt("Where", Leaf.type.label)
            PlaceChoice(state.batchMarkPlace, running) { state.batchMarkPlace = it }
        }
        BatchAction.Bates -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("How the numbers read", Leaf.type.label)
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                LeafTextInput(state.batchBatesPrefix, { state.batchBatesPrefix = it.replace("|", "").take(20) }, Modifier.width(140.dp), placeholder = "Before, e.g. ACME-", enabled = !running)
                LeafTextInput(state.batchBatesStart, { state.batchBatesStart = it.filter(Char::isDigit).take(9) }, Modifier.width(100.dp), placeholder = "Start", enabled = !running)
                LeafTextInput(state.batchBatesDigits, { state.batchBatesDigits = it.filter(Char::isDigit).take(1) }, Modifier.width(80.dp), placeholder = "Digits", enabled = !running)
                LeafTextInput(state.batchBatesSuffix, { state.batchBatesSuffix = it.replace("|", "").take(20) }, Modifier.width(120.dp), placeholder = "After", enabled = !running)
            }
            val sample = MarkOptions.bates(state.batchOption(BatchAction.Bates))
            Txt(if (MarkOptions.problem(BatchAction.Bates, state.batchOption(BatchAction.Bates)) == null) "The first page will read: ${sample.label(0)}" else "Start, digits (1 to 9) and the words around the number.", Leaf.type.body, c.textMuted)
            LeafCheckbox(state.batchBatesCarry, { state.batchBatesCarry = it }, "Keep counting from one file to the next, in the order of the list", enabled = !running)
            Txt("Where", Leaf.type.label)
            PlaceChoice(state.batchBatesPlace, running) { state.batchBatesPlace = it }
        }
        BatchAction.Turn -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("Which way", Leaf.type.label)
            LeafSegmented(listOf("Right", "Upside down", "Left"), listOf(90, 180, 270).indexOf(state.batchTurn).coerceAtLeast(0), { if (!running) state.batchTurn = listOf(90, 180, 270)[it] })
        }
        BatchAction.ToText -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("What kind of file?", Leaf.type.label)
            leaf.pdf.TextFormat.entries.forEach { f -> OptionCard(f.label, f.help, state.batchTextFormat == f, if (f == leaf.pdf.TextFormat.Text) "Simplest" else null) { if (!running) state.batchTextFormat = f } }
            Txt("Page numbers and repeating headers are left out. Scanned pages have no words: use Scan to text first.", Leaf.type.caption, c.textMuted)
        }
        BatchAction.ToPictures -> Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Txt("What kind of picture?", Leaf.type.label)
            PictureFormat.entries.forEach { f -> OptionCard(f.label, f.help, state.batchFormat == f, if (f == PictureFormat.Png) "Recommended" else null) { if (!running) state.batchFormat = f } }
            Txt("How sharp?", Leaf.type.label)
            PictureDetail.entries.forEach { d -> OptionCard(d.label, d.help, state.batchDetail == d, if (d == PictureDetail.Normal) "Recommended" else null) { if (!running) state.batchDetail = d } }
        }
    }
}


/** Six places on the page: top or bottom, then left, middle or right. [place] is 0..5 as in [leaf.pdf.MarkPlace]. */
@Composable
private fun PlaceChoice(place: Int, running: Boolean, onChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        LeafSegmented(listOf("Top", "Bottom"), place / 3, { if (!running) onChange(it * 3 + place % 3) })
        LeafSegmented(listOf("Left", "Middle", "Right"), place % 3, { if (!running) onChange(place / 3 * 3 + it) })
    }
}

/** The "Run a saved workflow" choices: pick a saved chain, or build and save a new one from the steps above. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowOptions(state: AppState, running: Boolean) {
    val c = Leaf.colors
    val chosen = state.workflows.firstOrNull { it.name == state.workflowChosen }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Your saved workflows", Leaf.type.label)
        if (state.workflows.isEmpty()) Txt("None yet. Make one below.", Leaf.type.body, c.textMuted)
        state.workflows.forEach { w ->
            OptionCard(w.name, w.steps.mapIndexed { i, s -> "${i + 1}. ${s.describe()}" }.joinToString("  "), state.workflowChosen == w.name, null) { if (!running) state.chooseWorkflow(w.name) }
        }
        if (chosen != null) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafButton("Change \"${chosen.name}\"", { state.editWorkflow(chosen.name) }, kind = ButtonKind.Secondary, enabled = !running)
            LeafButton("Delete \"${chosen.name}\"", { state.deleteWorkflow(chosen.name) }, kind = ButtonKind.Quiet, enabled = !running)
        }
        if (chosen != null && chosen.steps.any { it.action == BatchAction.ScanToText }) {
            Txt("Languages for the scan step", Leaf.type.label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                state.ocrLanguages.forEach { l -> LeafCheckbox(l.code in state.ocrChosen, { state.toggleOcrLanguage(l.code) }, if (l.bundled) l.name else "${l.name} (added by you)", enabled = !running) }
            }
        }
        if (chosen != null && chosen.steps.any { it.action == BatchAction.AddPassword || it.action == BatchAction.RemovePassword }) {
            val adding = chosen.steps.any { it.action == BatchAction.AddPassword }
            Txt(if (adding) "Password to give every file" else "The password of the files", Leaf.type.label)
            Txt("Workflows never save passwords. Type it each time you run one.", Leaf.type.caption, c.textMuted)
            LeafTextInput(state.batchPassword, { state.batchPassword = it }, Modifier.width(320.dp), placeholder = "Password", masked = !state.batchShowPassword, enabled = !running)
            if (adding) LeafTextInput(state.batchPasswordRepeat, { state.batchPasswordRepeat = it }, Modifier.width(320.dp), placeholder = "Type it again", masked = !state.batchShowPassword, enabled = !running)
            LeafCheckbox(state.batchShowPassword, { state.batchShowPassword = it }, "Show the password while I type")
        }

        Spacer(Modifier.height(LeafSpace.s2.dp))
        Txt("Make a new workflow", Leaf.type.label)
        Txt("Add steps in the order they should happen. Each file goes through all of them and you keep only the final result. The settings you have chosen above for each step are the ones saved.", Leaf.type.caption, c.textMuted)
        state.workflowError?.let { LeafBanner("The workflow cannot be saved yet", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
        if (state.workflowSteps.isEmpty()) Txt("No steps yet.", Leaf.type.body, c.textMuted)
        state.workflowSteps.forEachIndexed { i, st ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt("${i + 1}. ${st.describe()}", Leaf.type.body, modifier = Modifier.weight(1f))
                LeafIconButton(LeafIcons.ExpandLess, "Move step ${i + 1} up", { state.moveWorkflowStep(i, -1) }, enabled = !running && i > 0)
                LeafIconButton(LeafIcons.ExpandMore, "Move step ${i + 1} down", { state.moveWorkflowStep(i, 1) }, enabled = !running && i < state.workflowSteps.size - 1)
                LeafIconButton(LeafIcons.Close, "Remove step ${i + 1}", { state.removeWorkflowStep(i) }, enabled = !running)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            BatchAction.entries.filter { it != BatchAction.Workflow }.forEach { a -> LeafButton("Add: ${a.label}", { state.addWorkflowStep(a) }, kind = ButtonKind.Secondary, enabled = !running) }
        }
        LeafTextInput(state.workflowName, { state.workflowName = it; state.workflowError = null }, Modifier.width(320.dp), placeholder = "Name, for example Monthly reports", enabled = !running)
        Row { LeafButton("Save this workflow", { state.saveWorkflow() }, kind = ButtonKind.Primary, enabled = !running && state.workflowSteps.isNotEmpty()) }
    }
}

/** When some of the files limit copying and the action copies them: one owner-password box for the run. Without it those files are skipped. */
@Composable
private fun BatchCopyLimit(state: AppState, running: Boolean) {
    val files = state.batchItems.map { it.file }
    files.forEach { f -> androidx.compose.runtime.LaunchedEffect(f.path, f.lastModified()) { state.copyLimits.load(f) } }
    if (state.batchAction == BatchAction.AddPassword || state.batchAction == BatchAction.RemovePassword) return
    val limited = files.filter { state.copyLimits.of(it) == true }
    if (limited.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        LeafBanner(
            if (limited.size == 1) "Copying is switched off for ${limited[0].name}" else "Copying is switched off for ${limited.size} of these files",
            "Their owner turned off copying their pages and words. Type the owner password to include them; files it does not open are listed as failed. Leave it empty to skip them. The owner password changes what people may do with a file; it is not the one that opens it.",
            BannerKind.Warning, Modifier.fillMaxWidth(),
        )
        LeafTextInput(state.batchOwnerPassword, { state.batchOwnerPassword = it }, Modifier.width(320.dp), placeholder = "Owner password", masked = true, enabled = !running)
    }
}
