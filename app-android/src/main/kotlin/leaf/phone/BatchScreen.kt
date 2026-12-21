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
private enum class BatchAction(val label: String, val help: String, val suffix: String) {
    Smaller("Make each smaller", "Balanced: a good size for email.", "smaller"),
    Searchable("Scan each to text", "Makes the words of scanned pages searchable (English).", "searchable"),
    AddPassword("Add a password to each", "The same password to open every copy.", "protected"),
    RemovePassword("Take the password off each", "Type the password the files share.", "unlocked"),
    Pictures("Each page to a picture", "PNG pictures, one per page, named after each file.", "pictures"),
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
    var password by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(0) }
    val job = remember { ToolJob(app.scope) }
    val busy = job.working
    val folderOnce = remember { app.files.runFolder() }

    fun run(tree: Uri, only: List<BatchItem>) {
        val act = action; val pw = password
        only.forEach { it.status = "Waiting"; it.failed = false; it.done = false }
        job.run(act.label) { progress, stopped ->
            var ok = 0
            only.forEachIndexed { k, it ->
                if (stopped()) { it.status = "Not done: stopped"; return@forEachIndexed }
                it.status = "Working…"
                try {
                    val dir = app.files.runFolder()
                    val base = it.name.substringBeforeLast('.')
                    val made: List<File> = when (act) {
                        BatchAction.Smaller -> {
                            val out = File(dir, "$base (smaller).pdf")
                            val r = PdfBoxTools.compress(it.file, CompressPreset.Balanced, out)
                            if (r.written) { it.status = "${sizeLabel(r.beforeBytes)} → ${sizeLabel(r.afterBytes)}"; listOf(out) } else { it.status = "Already small: nothing made"; emptyList() }
                        }
                        BatchAction.Searchable -> {
                            val out = File(dir, "$base (searchable).pdf")
                            val r = PdfBoxTools.ocr(it.file, listOf("eng"), OcrQuality.Standard, true, out, cancelled = stopped)
                            if (r.written) { it.status = "${r.words} words read"; listOf(out) } else { it.status = "Already searchable: nothing made"; emptyList() }
                        }
                        BatchAction.AddPassword -> { val out = File(dir, "$base (protected).pdf"); PdfBoxTools.addPassword(it.file, pw, "", PdfPermissions(), out); it.status = "Protected"; listOf(out) }
                        BatchAction.RemovePassword -> { val out = File(dir, "$base (unlocked).pdf"); PdfBoxTools.removePassword(it.file, pw, out); it.status = "Password taken off"; listOf(out) }
                        BatchAction.Pictures -> {
                            val pages = PdfBoxTools.pageCount(it.file)
                            val r = PdfBoxTools.pdfToPictures(it.file, (0 until pages).toList(), PictureFormat.Png, PictureDetail.Normal, File(dir, base), cancelled = stopped)
                            it.status = "${r.files} pictures"; r.folder.listFiles()?.sortedBy { f -> f.name } ?: emptyList()
                        }
                    }
                    if (made.isNotEmpty()) app.files.copyOutToFolder(made, tree)
                    dir.deleteRecursively()
                    it.done = true; ok++
                } catch (e: java.util.concurrent.CancellationException) { it.status = "Not done: stopped"
                } catch (e: Exception) { it.failed = true; it.status = e.message ?: "Could not finish this file."
                }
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
    val needsPassword = action == BatchAction.AddPassword || action == BatchAction.RemovePassword
    val problem = when {
        items.isEmpty() -> "Add the PDFs to work on."
        needsPassword && password.isEmpty() -> "Type the password."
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
        ChoiceList(BatchAction.entries.map { Triple(it, it.label, it.help) }, action, { action = it; job.reset() })
        if (needsPassword) Field(password, { password = it }, if (action == BatchAction.AddPassword) "Password for every copy" else "The files' password", password = true)
        SectionTitle("Files (${items.size})")
        items.forEachIndexed { i, it ->
            FileCard(it.name, it.status, problem = if (it.failed) "Not done" else null, actions = {
                IconBtn(LeafIcons.Close, "Take ${it.name} off the list", { items.removeAt(i) }, enabled = !busy)
            })
        }
        if (adding > 0) Txt("Adding $adding ${if (adding == 1) "file" else "files"}…", Leaf.type.body, c.textMuted)
        LeafButton(if (items.isEmpty()) "Choose PDFs" else "Add more PDFs", { pick.launch(arrayOf("application/pdf")) }, Modifier.fillMaxWidth(), icon = LeafIcons.Add, enabled = !busy)
    }
}
