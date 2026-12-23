package leaf.phone

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.CompressPreset
import leaf.pdf.OcrQuality
import leaf.pdf.PdfPermissions
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.sizeLabel
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.io.File

/** What Batch does to every file. */
internal enum class BatchAction(val label: String, val help: String, val suffix: String, val step: String, val fileName: String) {
    Smaller("Make each smaller", "Balanced: a good size for email.", "smaller", "Make smaller", "Compress:Balanced"),
    Searchable("Scan each to text", "Makes the words of scanned pages searchable (English).", "searchable", "Scan to text", "ScanToText:Standard"),
    AddPassword("Add a password to each", "The same password to open every copy.", "protected", "Add a password", "AddPassword"),
    RemovePassword("Take the password off each", "Type the password the files share.", "unlocked", "Take the password off", "RemovePassword"),
    Watermark("Add a watermark to each", "Large, pale words across every page, such as DRAFT.", "marked", "Add a watermark", "Watermark"),
    Header("Add words at the top of each page", "The same words in small letters, such as your name or a case.", "header", "Add words at the top", "Header"),
    Numbers("Number the pages", "Page 1 of 9 at the bottom, starting again in each file.", "numbered", "Number the pages", "PageNumbers"),
    Bates("Reference numbers", "A number on every page that carries on from file to file, such as CASE-000123 (Bates numbers).", "reference", "Reference numbers", "Bates"),
    Pictures("Each page to a picture", "PNG pictures, one per page, named after each file.", "pictures", "Pages to pictures", "ToPictures:Png|Normal"),
}

/** The steps a workflow can have: those that need their own words are only for one run, because a workflow keeps no settings of its own. */
internal val WORKFLOW_STEPS = BatchAction.entries.filter { it !in setOf(BatchAction.Watermark, BatchAction.Header, BatchAction.Numbers, BatchAction.Bates) }

/** What the marking steps write: the [words] and the next reference number, which carries on over the files. */
internal class BatchMarks(val words: String = "", var next: Int = 1)

/** A saved chain of Batch steps (F070), run on each file in order; only the last result is kept. Passwords are never saved in it. */
internal class Workflow(val name: String, val steps: List<BatchAction>) {
    fun problem(): String? = when {
        name.isBlank() -> "Give the workflow a name."
        name.any { it in "\\/:*?\"<>|" } -> "The name cannot have any of these: \\ / : * ? \" < > |"
        steps.isEmpty() -> "Add at least one step."
        steps.dropLast(1).any { it == BatchAction.Pictures } -> "Pages to pictures has to be the last step, because pictures cannot go through the other steps."
        steps.count { it == BatchAction.AddPassword || it == BatchAction.RemovePassword } > 1 -> "Use at most one password step."
        steps.dropLast(1).any { it == BatchAction.AddPassword } -> "Add a password has to be the last step, because the other steps cannot open a locked file."
        steps.drop(1).any { it == BatchAction.RemovePassword } -> "Take the password off has to be the first step, so the other steps can open the file."
        else -> null
    }
    val needsPassword get() = steps.any { it == BatchAction.AddPassword || it == BatchAction.RemovePassword }
    fun describe() = steps.joinToString(", then ") { it.step.lowercase() }.replaceFirstChar { it.uppercase() } + "."
}

/** Saved workflows on this phone, one small text file each (name= and step= lines, the same as Windows writes). */
private class WorkflowStore(context: android.content.Context) {
    private val dir = File(context.filesDir, "workflows")
    fun list(): List<Workflow> = (dir.listFiles { f -> f.extension == "workflow" } ?: emptyArray()).sortedBy { it.name.lowercase() }.mapNotNull { f ->
        runCatching {
            val lines = f.readLines(Charsets.UTF_8)
            val name = lines.first { it.startsWith("name=") }.removePrefix("name=").trim()
            val steps = lines.filter { it.startsWith("step=") }.mapNotNull { l -> val b = l.removePrefix("step=").substringBefore(':'); WORKFLOW_STEPS.firstOrNull { it.fileName.substringBefore(':') == b } }
            Workflow(name, steps).takeIf { it.problem() == null }
        }.getOrNull()
    }
    fun save(w: Workflow) { dir.mkdirs(); File(dir, w.name.trim() + ".workflow").writeText((listOf("name=" + w.name.trim()) + w.steps.map { "step=" + it.fileName }).joinToString("\n"), Charsets.UTF_8) }
    fun delete(w: Workflow) { File(dir, w.name.trim() + ".workflow").delete() }
}

/**
 * Runs [steps] on [input] one after another inside [dir], each step working on the last one's result; a step with nothing to do
 * passes the file on. Returns the final files (empty when no step made anything) and what each step said. No pickers: tests call it.
 */
internal fun runChain(steps: List<BatchAction>, input: File, dir: File, base: String, pw: String, stopped: () -> Boolean, marks: BatchMarks = BatchMarks(), onStep: (Int) -> Unit = {}): Pair<List<File>, List<String>> {
    var current = input; var made: List<File> = emptyList(); val said = ArrayList<String>()
    for ((n, st) in steps.withIndex()) {
        if (stopped()) throw java.util.concurrent.CancellationException()
        onStep(n)
        val (out, words) = runStep(st, current, File(dir, "s$n").apply { mkdirs() }, base, pw, stopped, marks)
        said += words
        if (out.isNotEmpty()) { made = out; current = out.first() }
    }
    return made to said
}

/** Does one step to [input]: the files it made (empty when there was nothing to do, such as a file already small) and a few words on how it went. */
private fun runStep(act: BatchAction, input: File, dir: File, base: String, pw: String, stopped: () -> Boolean, marks: BatchMarks): Pair<List<File>, String> = when (act) {
    BatchAction.Smaller -> {
        val out = File(dir, "$base (smaller).pdf")
        val r = PdfBoxTools.compress(input, CompressPreset.Balanced, out)
        if (r.written) listOf(out) to "${sizeLabel(r.beforeBytes)} → ${sizeLabel(r.afterBytes)}" else emptyList<File>() to "Already small"
    }
    BatchAction.Searchable -> {
        val out = File(dir, "$base (searchable).pdf")
        val r = PdfBoxTools.ocr(input, listOf("eng"), OcrQuality.Standard, true, out, cancelled = stopped)
        if (r.written) listOf(out) to "${r.words} words read" else emptyList<File>() to "Already searchable"
    }
    BatchAction.AddPassword -> { val out = File(dir, "$base (protected).pdf"); PdfBoxTools.addPassword(input, pw, "", PdfPermissions(), out); listOf(out) to "Protected" }
    BatchAction.RemovePassword -> { val out = File(dir, "$base (unlocked).pdf"); PdfBoxTools.removePassword(input, pw, out); listOf(out) to "Password taken off" }
    BatchAction.Watermark, BatchAction.Header, BatchAction.Numbers, BatchAction.Bates -> {
        val out = File(dir, "$base (${act.suffix}).pdf"); val signed = PdfBoxTools.hasSignatures(input); val work = File(dir, "work.pdf").also { input.copyTo(it, overwrite = true) }
        var said = "Marked"
        leaf.pdf.jvm.Pdf.open(work).use { d ->
            val all = (0 until d.view.pageCount).toList(); val words = marks.words.trim()
            when (act) {
                BatchAction.Watermark -> d.addWatermark(leaf.pdf.WatermarkSpec(words), all)
                BatchAction.Header -> d.addHeaderFooter(leaf.pdf.HeaderFooterSpec(headerCentre = words.replace("{", "(").replace("}", ")")), all)
                BatchAction.Numbers -> d.addPageNumbers(leaf.pdf.NumberSpec(), all)
                else -> { val spec = leaf.pdf.BatesSpec(prefix = words, startAt = marks.next); d.addBatesNumbers(spec, all); said = "${spec.label(0)} to ${spec.label(all.size - 1)}" }
            }
            d.saveCopy(out)
            if (act == BatchAction.Bates) marks.next += all.size // only once the file is made: a failed file uses up no numbers
        }
        work.delete()
        listOf(out) to said + if (signed) " (the copy is no longer signed)" else ""
    }
    BatchAction.Pictures -> {
        val pages = PdfBoxTools.pageCount(input)
        val r = PdfBoxTools.pdfToPictures(input, (0 until pages).toList(), PictureFormat.Png, PictureDetail.Normal, File(dir, base), cancelled = stopped)
        (r.folder.listFiles()?.sortedBy { f -> f.name } ?: emptyList()) to "${r.files} pictures"
    }
}

/** One file in a batch and how it went. */
private class BatchItem(val name: String, val file: File) {
    var status by mutableStateOf("Waiting")
    var failed by mutableStateOf(false)
    var done by mutableStateOf(false)
}

/** Batch: one action over many PDFs, each written as a new file into one folder. One file failing never stops the rest. */
@Composable
fun BatchScreen(app: PhoneApp) {
    val c = Leaf.colors
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<BatchItem>() }
    var action by remember { mutableStateOf(BatchAction.Smaller) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { WorkflowStore(ctx) }
    val flows = remember { mutableStateListOf<Workflow>().also { it.addAll(store.list()) } }
    var flow by remember { mutableStateOf<Workflow?>(null) } // a saved workflow chosen instead of one action
    var editing by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var words by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("1") }
    var adding by remember { mutableStateOf(0) }
    val job = remember { ToolJob(app.scope) }
    val busy = job.working
    val folderOnce = remember { app.files.runFolder() }

    fun run(tree: Uri, only: List<BatchItem>) {
        val steps = flow?.steps ?: listOf(action); val pw = password; val marks = BatchMarks(words, start.toIntOrNull() ?: 1)
        only.forEach { it.status = "Waiting"; it.failed = false; it.done = false }
        job.run(flow?.name ?: action.label) { progress, stopped ->
            var ok = 0
            only.forEachIndexed { k, it ->
                if (stopped()) { it.status = "Not done: stopped"; return@forEachIndexed }
                it.status = "Working…"
                val dir = app.files.runFolder()
                try {
                    val base = it.name.substringBeforeLast('.')
                    val (made, said) = runChain(steps, it.file, dir, base, pw, stopped, marks) { n -> if (steps.size > 1) it.status = "Step ${n + 1} of ${steps.size}: ${steps[n].step.lowercase()}…" }
                    it.status = said.joinToString("; ")
                    if (made.isNotEmpty()) {
                        // a workflow's result is named after the workflow, as on Windows ("report (Scans for email).pdf"); pictures keep their own names
                        val named = flow?.takeIf { made.size == 1 && made[0].extension == "pdf" }?.let { w -> listOf(File(dir, "$base (${w.name.trim()}).pdf").also { f -> made[0].copyTo(f, overwrite = true) }) } ?: made
                        app.files.copyOutToFolder(named, tree)
                    } else it.status += ": nothing new made"
                    it.done = true; ok++
                } catch (e: java.util.concurrent.CancellationException) { it.status = "Not done: stopped"
                } catch (e: Exception) { it.failed = true; it.status = e.message ?: "Could not finish this file."
                } finally { dir.deleteRecursively() }
                progress(k + 1, only.size)
            }
            val bad = only.count { it.failed }
            ToolStage.Done("Finished $ok of ${only.size} files", "The new files are in ${app.files.folderName(tree)}. The files you chose are unchanged." + if (bad > 0) " $bad could not be done: see the list, then Try the failed ones again." else "")
        }
    }

    var retry by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) run(tree, if (retry) items.filter { it.failed } else items.toList())
        retry = false
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        adding += uris.size
        scope.launch {
            for (u in uris) {
                runCatching { withContext(Dispatchers.IO) { app.files.nameOf(u) to app.files.copyIn(u, folderOnce) } }.onSuccess { (n, f) -> items += BatchItem(n, f) }
                adding--
            }
        }
    }
    val needsPassword = flow?.needsPassword ?: (action == BatchAction.AddPassword || action == BatchAction.RemovePassword)
    val problem = when {
        items.isEmpty() -> "Add the PDFs to work on."
        needsPassword && password.isEmpty() -> "Type the password."
        flow == null && (action == BatchAction.Watermark || action == BatchAction.Header) && words.isBlank() -> "Type the words to put on the pages."
        flow == null && action == BatchAction.Bates && start.toIntOrNull() == null -> "Type the number to start at."
        else -> null
    }

    ToolPage("Batch", onBack = { if (!busy) app.backFromTool() }, footer = {
        ToolFooter(job, app) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                problem?.let { Txt(it, Leaf.type.caption, c.textMuted) }
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    if (items.any { it.failed }) LeafButton("Try the failed ones again", { retry = true; folder.launch(null) })
                    LeafButton("Start and choose a folder…", { retry = false; folder.launch(null) }, Modifier.weight(1f), primary = true, enabled = problem == null && adding == 0)
                }
            }
        }
    }) {
        Hint("Does one thing to many PDFs. Each result is a new file in the folder you choose; the files you pick are not changed.")
        SectionTitle("What to do")
        ChoiceList<Any>(BatchAction.entries.map { Triple(it, it.label, it.help) } + flows.map { Triple(it, "Workflow: ${it.name}", it.describe()) }, flow ?: action, { pick ->
            if (pick is Workflow) flow = pick else { flow = null; action = pick as BatchAction }; job.reset()
        })
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafButton("Make a workflow…", { editing = true }, Modifier.weight(1f), icon = LeafIcons.Add, enabled = !busy)
            flow?.let { w -> LeafButton("Delete this workflow", { store.delete(w); flows.remove(w); flow = null }, Modifier.weight(1f), icon = LeafIcons.Delete, enabled = !busy) }
        }
        if (needsPassword) Field(password, { password = it }, if ((flow?.steps?.contains(BatchAction.AddPassword)) ?: (action == BatchAction.AddPassword)) "Password for every copy" else "The files' password", password = true)
        if (flow == null && action in listOf(BatchAction.Watermark, BatchAction.Header, BatchAction.Bates)) {
            Field(words, { words = it.take(if (action == BatchAction.Bates) 30 else 80) }, when (action) { BatchAction.Watermark -> "Words, for example DRAFT"; BatchAction.Header -> "Words for the top of each page"; else -> "Words before the number, for example CASE- (optional)" })
            if (action == BatchAction.Bates) Field(start, { start = it.filter(Char::isDigit).take(8) }, "1", label = "Number to start at", number = true)
        }
        SectionTitle("Files (${items.size})")
        items.forEachIndexed { i, it ->
            FileCard(it.name, it.status, problem = if (it.failed) "Not done" else null, actions = {
                IconBtn(LeafIcons.Close, "Take ${it.name} off the list", { items.removeAt(i) }, enabled = !busy)
            })
        }
        if (adding > 0) Txt("Adding $adding ${if (adding == 1) "file" else "files"}…", Leaf.type.body, c.textMuted)
        LeafButton(if (items.isEmpty()) "Choose PDFs" else "Add more PDFs", { pick.launch(arrayOf("application/pdf")) }, Modifier.fillMaxWidth(), icon = LeafIcons.Add, enabled = !busy)
    }
    if (editing) WorkflowSheet(flows.map { it.name }, onSave = { w -> store.save(w); flows.removeAll { it.name.equals(w.name, true) }; flows += w; flows.sortBy { it.name.lowercase() }; flow = w; editing = false }, onClose = { editing = false })
}

/** Making a workflow: a name and the steps in order (each file goes through them one after another). */
@Composable
private fun WorkflowSheet(taken: List<String>, onSave: (Workflow) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val steps = remember { mutableStateListOf<BatchAction>() }
    val w = Workflow(name.trim(), steps.toList())
    val problem = w.problem() ?: if (taken.any { it.equals(name.trim(), true) }) "There is already a workflow called ${name.trim()}." else null
    LeafDialog("Make a workflow", onClose, content = {
        Field(name, { name = it.take(40) }, "Name, for example Scans for email", label = "Name of the workflow")
        SectionTitle("Steps, in order")
        if (steps.isEmpty()) Hint("Add the first step below.")
        else ListGroup(steps.indices.toList()) { i -> ListRow("${i + 1}. ${steps[i].step}", null, end = { IconBtn(LeafIcons.Close, "Take step ${i + 1} out", { steps.removeAt(i) }) }) }
        SectionTitle("Add a step")
        ListGroup(WORKFLOW_STEPS) { a -> ListRow(a.step, a.help, icon = LeafIcons.Add, onClickLabel = "Add ${a.step.lowercase()} as a step", onClick = { steps += a }) }
        Hint(if (name.isNotBlank() || steps.isNotEmpty()) problem ?: "Passwords are never saved in a workflow: Batch asks each time." else "Passwords are never saved in a workflow: Batch asks each time.")
    }) {
        LeafButton("Cancel", onClose)
        LeafButton("Save", { onSave(w) }, primary = true, enabled = problem == null)
    }
}
