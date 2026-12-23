package leaf.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** A whole-file tool on the Tools list: what it is called, what it does, and its screen. */
class ToolEntry(val screen: Screen, val icon: ImageVector, val title: String, val does: String)

/** The tools that make new files from files, in the order people reach for them. */
val phoneTools = listOf(
    ToolEntry(Screen.Scan, LeafIcons.Image, "Scan paper", "Photograph pages with the camera and make a PDF."),
    ToolEntry(Screen.Merge, LeafIcons.CallMerge, "Merge files", "Join several PDFs into one, or mix fronts and backs."),
    ToolEntry(Screen.Split, LeafIcons.CallSplit, "Split a file", "Make several smaller PDFs from one."),
    ToolEntry(Screen.Compress, LeafIcons.Compress, "Make a file smaller", "For email and uploads: redraws large pictures."),
    ToolEntry(Screen.Ocr, LeafIcons.Search, "Scan to text", "Make the words in scanned pages searchable."),
    ToolEntry(Screen.Convert, LeafIcons.SwapHoriz, "Convert", "PDF to pictures or text. Pictures, text, web pages or comics to PDF."),
    ToolEntry(Screen.Protect, LeafIcons.Lock, "Passwords", "Add a password to a copy, or make a copy without one."),
    ToolEntry(Screen.Compare, LeafIcons.Subject, "Compare two files", "See which pages differ, and the words that changed."),
    ToolEntry(Screen.Repair, LeafIcons.Subject, "Repair a damaged PDF", "Rebuild a file that will not open or has pages missing."),
    ToolEntry(Screen.Batch, LeafIcons.GridView, "Batch", "Do one of these to many PDFs at once."),
)

/** Tools: one list of everything that works on whole files. */
@Composable
fun ToolsScreen(app: PhoneApp) {
    var blank by remember { mutableStateOf(false) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var choosingFor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val what = choosingFor; choosingFor = null
        if (uri != null && what != null) app.openFor(what, uri)
    }
    val all = remember { everywhere(app) + Found(NEW_BLANK, NEW_BLANK_DOES, LeafIcons.Add, listOf("empty", "create", "make", "document", "new")) { blank = true } +
        fileThings.map { f -> Found(f.label, f.does + " You choose the PDF first.", f.icon, f.words) { choosingFor = f.label; pick.launch(arrayOf("application/pdf")) } } }
    if (query.isNotEmpty()) androidx.activity.compose.BackHandler { query = "" }
    TabPage(app, Tab.Tools) {
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            ToolSearchBox(query) { query = it }
            app.opening?.let { name -> Txt("Opening $name…", Leaf.type.body, Leaf.colors.textMuted) }
            if (query.isNotBlank()) { SearchResults(search(all, query), query) { it.run() }; return@Column }
            Hint("Each tool makes a new file. The files you choose are never changed.")
            ListGroup(phoneTools) { t -> ListRow(t.title, t.does, icon = t.icon, onClickLabel = "Open ${t.title}", onClick = { app.openTool(t.screen) }) }
            ListGroup(listOf(Unit)) { ListRow(NEW_BLANK, NEW_BLANK_DOES, icon = LeafIcons.Add, onClick = { blank = true }) }
        }
    }
    if (blank) BlankPdfDialog(app) { blank = false }
}

private const val NEW_BLANK = "New blank PDF"
private const val NEW_BLANK_DOES = "Empty pages to write or draw on."

/** New blank PDF: paper and page count, then Android's Save-as screen; the new file opens. */
@Composable
private fun BlankPdfDialog(app: PhoneApp, onClose: () -> Unit) {
    var paper by remember { mutableStateOf(leaf.pdf.BlankPaper.entries.first()) }
    var pages by remember { mutableStateOf("1") }
    val n = pages.toIntOrNull()?.takeIf { it in 1..500 }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null || n == null) return@rememberLauncherForActivityResult
        onClose()
        app.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { val f = java.io.File(app.files.runFolder(), "blank.pdf"); leaf.pdf.jvm.PdfBoxTools.blankPdf(paper, n, f); app.files.copyOut(f, uri) }.isSuccess }
            if (ok) app.open(uri) else app.problem = Problem("Could not make the file", "Android did not let Leaf write the new file there. Choose another place.")
        }
    }
    LeafDialog("New blank PDF", onClose, content = {
        Segmented(leaf.pdf.BlankPaper.entries.map { it to it.label }, paper, { paper = it })
        Txt("How many pages (1 to 500)", Leaf.type.label)
        Field(pages, { pages = it.filter(Char::isDigit).take(3) }, "Pages, 1 to 500", number = true, error = n == null)
    }) {
        LeafButton("Cancel", onClose)
        LeafButton("Make it…", { save.launch("Blank.pdf") }, primary = true, enabled = n != null)
    }
}

@Composable
fun ToolRow(icon: ImageVector, title: String, does: String, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp).background(c.surface, shape).border(1.dp, c.border, shape)
            .clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeafIcon(icon, c.accent)
        Column(Modifier.weight(1f).padding(start = LeafSpace.s4.dp)) {
            Txt(title, Leaf.type.label)
            Txt(does, Leaf.type.caption, c.textMuted)
        }
    }
}
