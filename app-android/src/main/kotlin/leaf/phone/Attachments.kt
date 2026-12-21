package leaf.phone

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.AttachmentInfo
import leaf.pdf.sizeLabel
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/**
 * Files carried inside the PDF: the list with sizes, Save one out (Android's Save-as), Take one out of the PDF, and Add a file (Android's
 * picker). Adding and taking out are one undoable step each; same engine as Windows. Leaf never opens an attached file itself.
 */
@Composable
fun AttachmentsPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<AttachmentInfo>?>(null) }
    var saving by remember { mutableStateOf<AttachmentInfo?>(null) }
    var removing by remember { mutableStateOf<AttachmentInfo?>(null) }
    LaunchedEffect(file.revision) { list = withContext(Dispatchers.IO) { runCatching { file.doc.attachments() }.getOrDefault(emptyList()) } }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val a = saving; saving = null
        if (uri == null || a == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(file.doc.attachmentBytes(a.key)) } }.isSuccess }
            app.toast = if (ok) "${a.name} saved." else "Android did not let Leaf write the file there. Choose another place."
        }
    }
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            val got = withContext(Dispatchers.IO) { runCatching { app.files.nameOf(uri) to ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull() }
            if (got == null) { app.toast = "Leaf could not read that file."; return@launch }
            if (got.second.size > MAX_ATTACH_BYTES) { app.toast = "That file is ${sizeLabel(got.second.size.toLong())}. Leaf adds files up to ${sizeLabel(MAX_ATTACH_BYTES.toLong())} so the PDF stays easy to share."; return@launch }
            app.edit("Adding ${got.first}", { it.addAttachment(got.first, got.second) }, after = { app.toast = "${got.first} is now inside the PDF. Save to keep it." })
        }
    }
    ToolPage("Files inside this PDF", onBack = onClose, footer = {
        LeafButton("Add a file…", { add.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.Add, enabled = app.busy == null)
    }) {
        val l = list
        Hint("A PDF can carry other files, such as a spreadsheet behind a report. Leaf does not open them; save one to open it in another app.")
        when {
            l == null -> Txt("Looking for files…", Leaf.type.body, c.textMuted)
            l.isEmpty() -> Txt("This PDF carries no files.", Leaf.type.heading)
            else -> for (a in l) {
                val shape = RoundedCornerShape(LeafRadius.md.dp)
                Column(Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.border, shape).padding(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    Txt(a.name, Leaf.type.label, maxLines = 2)
                    Txt(sizeLabel(a.sizeBytes.toLong()) + if (a.description.isNotBlank()) " · ${a.description}" else "", Leaf.type.caption, c.textMuted, maxLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        LeafButton("Save it…", { saving = a; saveAs.launch(a.name) }, Modifier.weight(1f))
                        LeafButton("Take it out", { removing = a }, Modifier.weight(1f), danger = true, enabled = app.busy == null)
                    }
                }
            }
        }
    }
    removing?.let { a ->
        LeafDialog("Take ${a.name} out of the PDF?", { removing = null }, content = { Txt("The file will no longer be inside this PDF. Undo puts it back.", Leaf.type.body) }) {
            LeafButton("Cancel", { removing = null })
            LeafButton("Take it out", { removing = null; app.edit("Taking ${a.name} out", { it.removeAttachment(a.key) }, after = { app.toast = "${a.name} taken out. Undo puts it back." }) }, primary = true, danger = true)
        }
    }
}

/** Larger files make the PDF slow to open and send on a phone; Windows has no such cap, this is a phone choice. */
private const val MAX_ATTACH_BYTES = 50 * 1024 * 1024
