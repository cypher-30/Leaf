package leaf.phone

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.BookmarkEntry
import leaf.pdf.SplitMode
import leaf.pdf.SplitPlan
import leaf.pdf.bookmarkLevels
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.pagesLabel
import leaf.pdf.planSplit
import leaf.pdf.planSplitByBookmarks
import leaf.pdf.planSplitByText
import leaf.pdf.sizeLabel
import leaf.pdf.splitNames
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.io.File

/** The file being split: Leaf's copy of it, its name and pages, and what was read from it for the bookmark and text ways. */
class SplitSource(val name: String, val file: File, val pages: Int, val bookmarks: List<BookmarkEntry>)

class SplitState(private val app: PhoneApp, private val scope: CoroutineScope) {
    var source by mutableStateOf<SplitSource?>(null)
    var loading by mutableStateOf(false)
    var loadProblem by mutableStateOf<String?>(null)
    var mode by mutableStateOf(SplitMode.EveryFewPages)
    var input by mutableStateOf("")
    var level by mutableStateOf(1)
    var pattern by mutableStateOf("")
    var sizeMb by mutableStateOf("10")
    var useName by mutableStateOf(true)
    var useNumber by mutableStateOf(true)
    var usePages by mutableStateOf(false)
    var useTitle by mutableStateOf(true)
    /** Names from the person's own pattern (F052) instead of the ticks. */
    var ownNames by mutableStateOf(false)
    var namePattern by mutableStateOf("{name} part {number}")
    /** The words of each page, read once for "where words are found". */
    var texts by mutableStateOf<List<String>?>(null)
    val job = ToolJob(scope)

    /** Splits a file the person picked. */
    fun choose(uri: Uri) = load { val f = app.files.copyIn(uri); app.files.nameOf(uri) to f }

    /** Splits the file open in the reader, with its unsaved changes. */
    fun chooseOpen(f: OpenFile) = load { val out = File(app.files.runFolder(), f.name.substringBeforeLast('.') + ".pdf"); f.doc.saveCopy(out); f.name to out }

    private fun load(get: () -> Pair<String, File>) {
        loading = true; loadProblem = null; texts = null
        scope.launch {
            try {
                source = withContext(Dispatchers.IO) {
                    val (name, f) = get()
                    SplitSource(name, f, PdfBoxTools.pageCount(f), runCatching { PdfBoxTools.bookmarks(f) }.getOrDefault(emptyList()))
                }
                job.reset()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                loadProblem = "Leaf could not read that file. A file locked with a password must be opened in Leaf and saved as a copy without it first."
            } finally { loading = false }
        }
    }

    /** Reads the words of every page once, for "where words are found". */
    fun readTexts() {
        val s = source ?: return
        if (texts != null) return
        scope.launch { texts = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.pageTexts(s.file) }.getOrDefault(emptyList()) } }
    }

    /** What the split will make, or why it cannot yet. "By size" is measured when Split is pressed. */
    fun plan(): SplitPlan? {
        val s = source ?: return null
        if (ownNames) leaf.pdf.namePatternProblem(namePattern)?.let { return SplitPlan(emptyList(), it) }
        return when (mode) {
            SplitMode.ByBookmark -> planSplitByBookmarks(s.bookmarks, level, pattern, s.pages)
            SplitMode.ByText -> texts?.let { planSplitByText(it, pattern) } ?: SplitPlan(emptyList(), "Reading the words of each page…", pending = true)
            SplitMode.BySize -> {
                val mb = sizeMb.replace(',', '.').toDoubleOrNull()
                if (mb == null || mb <= 0.0) SplitPlan(emptyList(), "Type the largest size for each file, in MB, for example 10.") else SplitPlan(emptyList(), null, pending = true)
            }
            else -> planSplit(mode, input, s.pages)
        }
    }

    fun names(pieces: List<List<Int>>, titles: List<String?>?): List<String> =
        if (ownNames) leaf.pdf.splitNamesFrom(namePattern, source!!.name.substringBeforeLast('.'), pieces, titles)
        else splitNames(source!!.name.substringBeforeLast('.'), pieces, useName, useNumber, usePages, titles, useTitle && mode == SplitMode.ByBookmark)

    /** Makes the files and writes them into the folder at [tree]. */
    fun split(tree: Uri) {
        val s = source ?: return
        val p = plan() ?: return
        val maxBytes = if (mode == SplitMode.BySize) ((sizeMb.replace(',', '.').toDoubleOrNull() ?: 10.0) * 1024 * 1024).toLong() else 0L
        job.run("Splitting") { progress, stopped ->
            var pieces = p.pieces; var titles = p.titles; var warn = ""
            if (mode == SplitMode.BySize) {
                val sp = PdfBoxTools.planSplitBySize(s.file, maxBytes, stopped)
                pieces = sp.pieces; titles = null
                if (sp.tooBig.isNotEmpty()) warn = " ${sp.tooBig.size} ${if (sp.tooBig.size == 1) "page is" else "pages are"} bigger than the limit on ${if (sp.tooBig.size == 1) "its" else "their"} own, so ${if (sp.tooBig.size == 1) "it has" else "each has"} a file of ${if (sp.tooBig.size == 1) "its" else "their"} own."
                if (pieces.size < 2) throw IllegalArgumentException("The whole file already fits in ${sizeLabel(maxBytes)}, so there is nothing to split.")
            }
            if (stopped()) throw java.util.concurrent.CancellationException()
            val names = names(pieces, titles)
            val folder = app.files.runFolder()
            val made = PdfBoxTools.split(s.file, pieces, names, folder, { d, t -> if (stopped()) throw java.util.concurrent.CancellationException(); progress(d, t * 2) })
            app.files.copyOutToFolder(made, tree) { d, t -> progress(t + d, t * 2) }
            folder.deleteRecursively()
            ToolStage.Done("Made ${made.size} files", "They are in ${app.files.folderName(tree)}. ${s.name} is unchanged.$warn")
        }
    }
}

@Composable
fun SplitScreen(app: PhoneApp) {
    val s = remember { app.splitState ?: SplitState(app, app.scope).also { app.splitState = it } }
    val c = Leaf.colors
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) s.choose(uri) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) s.split(uri) }
    val busy = s.job.working
    val src = s.source
    LaunchedEffect(s.mode, src) { if (s.mode == SplitMode.ByText) s.readTexts() }
    val plan = s.plan()

    ToolPage("Split a file", onBack = { if (!busy) app.backFromTool() }, footer = if (src == null) null else ({
        ToolFooter(s.job, app) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                plan?.problem?.let { Txt(it, Leaf.type.caption, if (plan.pending) c.textMuted else c.danger) }
                LeafButton("Split and choose a folder…", { folder.launch(null) }, Modifier.fillMaxWidth(), primary = true,
                    enabled = plan != null && plan.problem == null)
                Hint("The new files go into the folder you choose. Nothing there is replaced.")
            }
        }
    })) {
        Hint("Makes several smaller PDFs from one. The file you split is not changed.")
        if (src == null) {
            if (s.loading) Txt("Reading the file…", Leaf.type.body, c.textMuted)
            s.loadProblem?.let { ProblemCard("Could not read the file", it, onClose = { s.loadProblem = null }) }
            LeafButton("Choose a PDF", { pick.launch(arrayOf("application/pdf")) }, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.FolderOpen, enabled = !s.loading)
            app.file?.let { f -> LeafButton("Split ${f.name}", { s.chooseOpen(f) }, Modifier.fillMaxWidth(), enabled = !s.loading) }
            return@ToolPage
        }
        FileCard(src.name, "${src.pages} ${if (src.pages == 1) "page" else "pages"}", actions = {
            IconBtn(LeafIcons.Close, "Choose another file", { s.source = null; s.job.reset() }, enabled = !busy)
        })

        SectionTitle("How to split")
        val levels = bookmarkLevels(src.bookmarks)
        ChoiceList(
            listOfNotNull(
                Triple(SplitMode.EveryFewPages, "Every few pages", "Each new file has the same number of pages."),
                Triple(SplitMode.PageRanges, "Page ranges", "Type the pages of each file; each comma starts a new file."),
                Triple(SplitMode.AfterPages, "After certain pages", "A new file starts after each page you type."),
                Triple(SplitMode.EverySinglePage, "Every page", "One file for each page."),
                Triple(SplitMode.OddAndEven, "Odd and even pages", "Two files: pages 1, 3, 5… and pages 2, 4, 6…"),
                Triple(SplitMode.ByBookmark, "At bookmarks", if (levels.isEmpty()) "This file has no bookmarks." else "A new file starts at each chapter in the contents list.").takeIf { levels.isNotEmpty() },
                Triple(SplitMode.ByText, "Where words are found", "A new file starts on each page that has words you type, such as Invoice."),
                Triple(SplitMode.BySize, "By file size", "Each file stays under a size, for email or upload limits."),
            ),
            s.mode, { s.mode = it; s.job.reset() },
        )
        when (s.mode) {
            SplitMode.EveryFewPages -> Field(s.input, { s.input = it.filter(Char::isDigit).take(4) }, "Pages in each file, for example 5", number = true, error = plan?.problem != null && s.input.isNotEmpty())
            SplitMode.PageRanges -> Field(s.input, { s.input = it }, "For example 1-3, 4-8, 9", label = "Pages of each new file", error = plan?.problem != null && s.input.isNotEmpty())
            SplitMode.AfterPages -> Field(s.input, { s.input = it }, "For example 3, 7", label = "Pages to split after", error = plan?.problem != null && s.input.isNotEmpty())
            SplitMode.ByBookmark -> {
                Segmented(levels.indices.map { (it + 1) to "Level ${it + 1} (${levels[it]})" } + (0 to "Every level"), s.level, { s.level = it })
                Field(s.pattern, { s.pattern = it }, "Only titles with these words (optional)", label = "Only bookmarks whose title has these words")
            }
            SplitMode.ByText -> Field(s.pattern, { s.pattern = it }, "Words a new file starts with", label = "Words a new file starts with")
            SplitMode.BySize -> {
                Field(s.sizeMb, { s.sizeMb = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(6) }, "Largest size in MB, for example 10", number = true)
                Hint("Leaf measures the real size of each file when you press Split, so this can take a little while on a big file.")
            }
            else -> {}
        }

        SectionTitle("Names of the new files")
        TickRow("Use my own pattern", "For names such as Invoice 01 2026-12-24", s.ownNames, { s.ownNames = it })
        if (s.ownNames) {
            Field(s.namePattern, { s.namePattern = it.take(80) }, "{name} part {number}", label = "Pattern for the names", error = leaf.pdf.namePatternProblem(s.namePattern) != null)
            Hint("Type your own words and any of these: " + leaf.pdf.NAME_PARTS.joinToString("; ") { (k, v) -> "$k is $v" } + ".")
        } else {
        TickRow("The file's name", src.name.substringBeforeLast('.'), s.useName, { s.useName = it })
        TickRow("A number", "01, 02, 03… so they stay in order", s.useNumber, { s.useNumber = it })
        TickRow("The pages in it", "For example p1-3", s.usePages, { s.usePages = it })
        if (s.mode == SplitMode.ByBookmark) TickRow("The bookmark's title", "For example Chapter 2", s.useTitle, { s.useTitle = it })
        }

        if (plan != null && plan.problem == null && plan.pieces.isNotEmpty()) {
            SectionTitle("What Leaf will make: ${plan.pieces.size} files")
            val names = s.names(plan.pieces, plan.titles)
            for (i in plan.pieces.indices.take(PREVIEW_ROWS)) Txt("${names[i]}.pdf · ${pagesLabel(plan.pieces[i])}", Leaf.type.caption, c.text, maxLines = 2)
            if (plan.pieces.size > PREVIEW_ROWS) Hint("…and ${plan.pieces.size - PREVIEW_ROWS} more.")
        }
    }
}

private const val PREVIEW_ROWS = 12
