package leaf.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.ComparisonResult
import leaf.pdf.PageComparison
import leaf.pdf.Protection
import leaf.pdf.jvm.PdfBoxTools
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Compare two PDFs (F067): page 1 with page 1 and so on, the words that differ and how different each page looks. Neither file is changed.
 * The same engine as Windows; the phone shows the pages that differ as a list, each with its first few changed words.
 */
@Composable
fun CompareScreen(app: PhoneApp) {
    val c = Leaf.colors
    val first = remember { OneFile(app, app.scope) }
    val second = remember { OneFile(app, app.scope) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var result by remember { mutableStateOf<ComparisonResult?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val stop = remember { AtomicBoolean(false) }
    val a = first.source; val b = second.source
    val locked = listOfNotNull(a, b).firstOrNull { it.protection == Protection.NeedsPassword }

    fun run() {
        val x = a ?: return; val y = b ?: return
        stop.set(false); result = null; problem = null; progress = 0 to 1
        job = app.scope.launch {
            try {
                result = withContext(Dispatchers.IO) { PdfBoxTools.comparePdfs(x.file, y.file, { d, t -> progress = d to t }, { stop.get() }) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: java.util.concurrent.CancellationException) { problem = null
            } catch (e: Exception) { problem = e.message ?: "Leaf could not compare these files."
            } finally { progress = null }
        }
    }
    val working = progress != null

    ToolPage("Compare two files", onBack = { if (!working) app.backFromTool() }, footer = if (a != null && b != null && locked == null) ({
        if (working) {
            val (d, t) = progress!!
            Txt("Comparing page ${minOf(d + 1, t)} of $t…", Leaf.type.body)
            ProgressLine(if (t == 0) 0f else d.toFloat() / t)
            LeafButton("Stop", { stop.set(true) }, Modifier.fillMaxWidth())
        } else LeafButton(if (result == null) "Compare" else "Compare again", { run() }, Modifier.fillMaxWidth(), primary = true)
    }) else null) {
        Hint("Page 1 is set against page 1, page 2 against page 2, and so on. Neither file is changed.")
        SectionTitle("First file (the older one, usually)")
        ChooseSource(app, first) { result = null }
        SectionTitle("Second file")
        ChooseSource(app, second) { result = null }
        locked?.let { Txt("${it.name} needs a password to open. Make a copy without the password first (Tools, Passwords), then compare that.", Leaf.type.body, c.danger) }
        problem?.let { ProblemCard("Could not compare", it, onClose = { problem = null }) }
        result?.let { r -> CompareResult(r, a?.name ?: "", b?.name ?: "") }
    }
}

@Composable
private fun CompareResult(r: ComparisonResult, nameA: String, nameB: String) {
    val c = Leaf.colors
    val diff = r.different
    SectionTitle("What differs")
    Txt(when {
        diff.isEmpty() -> "The words and the look are the same on every page."
        diff.size == 1 -> "1 of ${r.pages.size} pages differs."
        else -> "${diff.size} of ${r.pages.size} pages differ."
    }, Leaf.type.heading)
    if (r.pagesA != r.pagesB) Hint("$nameA has ${r.pagesA} ${if (r.pagesA == 1) "page" else "pages"} and $nameB has ${r.pagesB}. Pages only one file has count as different.")
    if (diff.isNotEmpty()) ListGroup(diff) { p -> ListRow(title(p), detail(p), detailLines = 8) }
    Hint("Pictures and layout are compared by how the pages look, so a moved picture or a new colour shows as a share of the page that looks different.")
}

private fun title(p: PageComparison): String = when (p.pageB) {
    null -> "Page ${p.page + 1}: only in the first file"
    p.page -> "Page ${p.page + 1}"
    else -> "Page ${p.page + 1}"
}

private fun detail(p: PageComparison): String = buildString {
    if (p.pageB == null) { append("The second file has no page ${p.page + 1}."); return@buildString }
    val parts = ArrayList<String>()
    if (p.removedWords > 0) parts += "${p.removedWords} ${if (p.removedWords == 1) "word" else "words"} taken out"
    if (p.addedWords > 0) parts += "${p.addedWords} added"
    val look = (p.pictureDifference * 100).let { if (it >= 1f) "${it.toInt()}% of the page looks different" else if (p.pictureDifference >= 0.001f) "looks slightly different" else null }
    look?.let { parts += it }
    append(parts.joinToString("; ").replaceFirstChar { it.uppercase() }.ifEmpty { "Looks slightly different" }).append('.')
    for (w in p.changes.take(3)) {
        append('\n')
        when {
            w.removed.isEmpty() -> append("Added: “").append(w.added.take(80)).append('”')
            w.added.isEmpty() -> append("Taken out: “").append(w.removed.take(80)).append('”')
            else -> append("“").append(w.removed.take(60)).append("” became “").append(w.added.take(60)).append('”')
        }
    }
    if (p.changes.size > 3) append("\nand ${p.changes.size - 3} more ${if (p.changes.size - 3 == 1) "place" else "places"}")
}
