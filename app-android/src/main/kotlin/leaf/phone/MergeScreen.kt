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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.MixOptions
import leaf.pdf.RangeResult
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.parsePageRange
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.io.File

/** One file in the Merge list: Leaf's copy of it, its page count, and the pages the person typed ("" = every page). */
class MergeEntry(val name: String, val file: File, val pages: Int) {
    var range by mutableStateOf("")
    /** The pages to take, or a plain-words problem with what was typed. */
    fun chosen(): RangeResult = parsePageRange(range, pages)
}

/** Merge's choices; kept while the person goes to Android's screens and back. */
class MergeState(private val app: PhoneApp, scope: CoroutineScope) {
    val entries = mutableStateListOf<MergeEntry>()
    var adding by mutableStateOf(0)
    var addProblem by mutableStateOf<String?>(null)
    var bookmarks by mutableStateOf(true)
    var mix by mutableStateOf(false)
    var mixReverse by mutableStateOf(false)
    var mixEach by mutableStateOf("1")
    val job = ToolJob(scope)
    private val folder = app.files.runFolder()

    fun add(uris: List<Uri>, scope: CoroutineScope) {
        if (uris.isEmpty()) return
        addProblem = null
        adding += uris.size
        scope.launch {
            val refused = ArrayList<String>()
            for (u in uris) {
                val name = withContext(Dispatchers.IO) { app.files.nameOf(u) }
                try {
                    val (f, n) = withContext(Dispatchers.IO) { val f = app.files.copyIn(u, folder); f to PdfBoxTools.pageCount(f) }
                    entries += MergeEntry(name, f, n)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (e: Exception) { refused += name
                } finally { adding-- }
            }
            if (refused.isNotEmpty()) addProblem = "Leaf could not read ${refused.joinToString(", ")}. A file locked with a password must be opened in Leaf and saved as a copy without it first."
        }
    }

    var contents by mutableStateOf(false)
    var footer by mutableStateOf(false)
    var sameSize by mutableStateOf(false)
    var flattenForms by mutableStateOf(false)

    fun move(i: Int, by: Int) { val j = i + by; if (j in entries.indices) { val e = entries.removeAt(i); entries.add(j, e) } }

    val canMix get() = entries.size == 2
    private val mixing get() = mix && canMix

    /** What is wrong with the choices, in plain words, or null when Merge can start. */
    fun problem(): String? = when {
        entries.size < 2 -> "Add at least two files."
        entries.any { it.chosen() is RangeResult.Problem } -> "Check the pages of the file marked in red."
        mixing && (mixEach.toIntOrNull() ?: 0) !in 1..100 -> "Take 1 to 100 pages from each file in turn."
        else -> null
    }

    fun suggestedName(): String = PhoneFiles.suggested(entries.firstOrNull()?.name ?: "Leaf", if (mixing) "mixed" else "merged")

    /** Writes the merged file to [target] (from "Save as"). */
    fun merge(target: Uri) {
        val inputs = entries.map { MergeInput(it.file, (it.chosen() as RangeResult.Pages).pages) }
        val opts = MergeOptions(bookmarkPerFile = bookmarks && !mixing, mix = if (mixing) MixOptions(mixEach.toInt(), mixReverse) else null,
            samePageSize = sameSize, contentsPage = contents && !mixing, footer = footer && !mixing, flattenForms = flattenForms)
        job.run(if (mixing) "Mixing the pages" else "Merging") { progress, stopped ->
            val out = File(app.files.runFolder(), "merged.pdf")
            val pages = PdfBoxTools.merge(inputs, opts, out) { d, t -> if (stopped()) throw java.util.concurrent.CancellationException(); progress(d, t) }
            app.files.copyOut(out, target)
            out.delete()
            ToolStage.Done("Merged ${inputs.size} files", "The new file has $pages ${if (pages == 1) "page" else "pages"}. The files you chose are unchanged.", open = target)
        }
    }
}

@Composable
fun MergeScreen(app: PhoneApp) {
    val scope = rememberCoroutineScope()
    val s = remember { app.mergeState ?: MergeState(app, app.scope).also { app.mergeState = it } }
    val c = Leaf.colors
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> s.add(uris, scope) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> if (uri != null) s.merge(uri) }
    val busy = s.job.working

    ToolPage("Merge files", onBack = { if (!busy) app.backFromTool() }, footer = {
        ToolFooter(s.job, app) {
            val p = s.problem()
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                if (p != null && s.entries.isNotEmpty()) Txt(p, Leaf.type.caption, c.textMuted)
                LeafButton(if (s.mix && s.canMix) "Mix and save…" else "Merge and save…", { save.launch(s.suggestedName()) }, Modifier.fillMaxWidth(), primary = true, enabled = p == null && s.adding == 0)
            }
        }
    }) {
        Hint("Joins PDFs into one new file, in the order below. The files you choose are not changed.")
        s.entries.forEachIndexed { i, e ->
            val chosen = e.chosen()
            FileCard(
                e.name,
                when (chosen) { is RangeResult.Pages -> if (e.range.isBlank()) "All ${e.pages} pages" else "${chosen.pages.size} of ${e.pages} pages"; is RangeResult.Problem -> "${e.pages} pages" },
                problem = (chosen as? RangeResult.Problem)?.message,
                actions = {
                    IconBtn(LeafIcons.ExpandLess, "Move ${e.name} up", { s.move(i, -1) }, enabled = i > 0 && !busy)
                    IconBtn(LeafIcons.ExpandMore, "Move ${e.name} down", { s.move(i, 1) }, enabled = i < s.entries.size - 1 && !busy)
                    IconBtn(LeafIcons.Close, "Take ${e.name} off the list", { s.entries.removeAt(i) }, enabled = !busy)
                },
            ) {
                Field(e.range, { e.range = it }, "Pages: all (or for example 1-3, 7)", label = "Pages of ${e.name} to take", error = chosen is RangeResult.Problem)
            }
        }
        if (s.adding > 0) Txt("Adding ${s.adding} ${if (s.adding == 1) "file" else "files"}…", Leaf.type.body, c.textMuted)
        s.addProblem?.let { ProblemCard("Some files were not added", it, onClose = { s.addProblem = null }) }
        LeafButton(if (s.entries.isEmpty()) "Choose PDFs" else "Add more PDFs", { pick.launch(arrayOf("application/pdf")) }, Modifier.fillMaxWidth(), icon = LeafIcons.Add, enabled = !busy)
        if (s.entries.isEmpty()) Hint("You can choose several at once. Hold one to start choosing more.")

        if (s.entries.size >= 2) {
            SectionTitle("Options")
            TickRow("Mix the two files page by page", "For a stack scanned one side at a time: fronts in the first file, backs in the second.", s.mix && s.canMix, { s.mix = it }, enabled = s.canMix && !busy)
            if (!s.canMix) Hint("Mixing works with exactly two files.")
            if (s.mix && s.canMix) {
                TickRow("The second file runs backwards", "Choose this if the backs were scanned last page first.", s.mixReverse, { s.mixReverse = it }, enabled = !busy)
                Row(Modifier.fillMaxWidth()) {
                    Field(s.mixEach, { s.mixEach = it.filter(Char::isDigit).take(3) }, "1", label = "Pages taken from each file in turn", number = true, error = (s.mixEach.toIntOrNull() ?: 0) !in 1..100)
                }
                Hint("Pages taken from each file in turn (usually 1). Leftover pages of the longer file go at the end.")
            } else TickRow("Add a bookmark for each file", "The new file's contents list gets one entry per file, so you can jump to each.", s.bookmarks, { s.bookmarks = it }, enabled = !busy)
            if (!(s.mix && s.canMix)) {
                TickRow("Add a contents page at the front", "Lists the files with their page numbers. Tap a line to go there.", s.contents, { s.contents = it }, enabled = !busy)
                TickRow("Put the file's name and page number at the bottom", "On every page, in small letters.", s.footer, { s.footer = it }, enabled = !busy)
            }
            TickRow("Make every page the same size", "Pages are fitted to the size of the first page.", s.sameSize, { s.sameSize = it }, enabled = !busy)
            TickRow("Make form answers part of the page", "Nobody can change them in the new file, and forms from different files cannot mix.", s.flattenForms, { s.flattenForms = it }, enabled = !busy)
        }
    }
}
