package leaf.phone

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.RepairResult
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.sizeLabel
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import java.io.File

/** The damaged file being repaired. It is only copied in, never read here: the other tools' [OneFile] counts pages, which a damaged file cannot give. */
class RepairState(private val app: PhoneApp) {
    var file by mutableStateOf<File?>(null)
    var name by mutableStateOf("")
    var loading by mutableStateOf(false)
    var problem by mutableStateOf<String?>(null)
    val job = ToolJob(app.scope)

    fun choose(uri: Uri) {
        if (job.working) return
        file = null; problem = null; loading = true; job.reset()
        app.scope.launch {
            try {
                val (f, n) = withContext(Dispatchers.IO) { app.files.copyIn(uri) to app.files.nameOf(uri) }
                file = f; name = n
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { problem = "Android did not let Leaf read that file. It may have been moved or deleted."
            } finally { loading = false }
        }
    }

    fun clear() { file = null; job.reset() }

    fun repair() {
        val src = file ?: return
        val original = name
        job.run("Rebuilding the file") { _, stopped ->
            val out = File(app.files.runFolder(), "repaired.pdf")
            val r = PdfBoxTools.repair(src, out)
            if (stopped()) { out.delete(); throw java.util.concurrent.CancellationException() }
            ToolStage.Done(repairTitle(r), repairDetail(r) + " $original is unchanged.", ready = out, suggest = PhoneFiles.suggested(original, "repaired"))
        }
    }
}

internal fun repairTitle(r: RepairResult) = "Rebuilt: ${r.pagesKept} of ${r.pagesFound} ${if (r.pagesFound == 1) "page" else "pages"} kept"

/** What was left out, so nobody takes a repaired file for a whole one. */
internal fun repairDetail(r: RepairResult) = buildString {
    if (r.lostPages.isNotEmpty()) append("Left out because Leaf could not read ${if (r.lostPages.size == 1) "it: page" else "them: pages"} ${r.lostPages.joinToString(", ") { "${it + 1}" }}. ")
    if (r.removedParts > 0) append(if (r.removedParts == 1) "1 damaged picture was taken off a page that was otherwise kept. " else "${r.removedParts} damaged pictures were taken off pages that were otherwise kept. ")
    append("Look through the copy before you rely on it.")
}

/** Repair a damaged PDF (F060): rebuilds what can still be read into a new file, and says what is missing. */
@Composable
fun RepairScreen(app: PhoneApp) {
    val s = remember { app.repairState ?: RepairState(app).also { app.repairState = it } }
    val keep = rememberKeeper(app, s.job)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) s.choose(uri) }
    ToolPage("Repair a damaged PDF", onBack = { if (!s.job.working) app.backFromTool() }, footer = s.file?.let {
        { ToolFooter(s.job, app, onSave = keep) { LeafButton("Make a repaired copy", s::repair, Modifier.fillMaxWidth(), primary = true) } }
    }) {
        Hint("If a PDF will not open, or opens with pages missing, Leaf can try to rebuild it into a new copy. Pages it cannot read are left out, and Leaf tells you which. The file you choose is not changed.")
        s.problem?.let { ProblemCard("Could not read the file", it, onClose = { s.problem = null }) }
        val f = s.file
        when {
            s.loading -> Txt("Reading the file…", Leaf.type.body, Leaf.colors.textMuted)
            f == null -> LeafButton("Choose the damaged PDF", { pick.launch(arrayOf("application/pdf", "application/octet-stream")) }, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.FolderOpen)
            else -> FileCard(s.name, sizeLabel(f.length()), actions = { IconBtn(LeafIcons.Close, "Choose another file", s::clear, enabled = !s.job.working) })
        }
    }
}
