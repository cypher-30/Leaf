package leaf.phone

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.FormField
import leaf.pdf.PageRect
import leaf.pdf.jvm.PdfBoxTools
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.io.File

/** Certificates kept on this phone (made in Leaf or chosen once), in Leaf's own folder. */
private fun certDir(c: Context) = File(c.filesDir, "certificates").apply { mkdirs() }

private enum class CertWhere(val label: String) { Page("On this page"), Box("In a signature box"), Hidden("Hidden") }

/**
 * Sign with a certificate (a .pfx or .p12 file and its password). Leaf signs what is open, changes included, into a NEW file the person
 * chooses with Android's "Save as" screen; the open file stays as it is, as on Windows. The signature can show at the bottom of the page
 * being read, in an empty signature box of the file, or be hidden.
 */
@Composable
fun CertSignDialog(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pfx by remember { mutableStateOf<File?>(certDir(ctx).listFiles()?.maxByOrNull { it.lastModified() }) }
    var password by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf<String?>(null) }
    var making by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var boxes by remember { mutableStateOf<List<FormField>>(emptyList()) }
    var box by remember { mutableStateOf<String?>(null) }
    var where by remember { mutableStateOf(CertWhere.Page) }
    var reason by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var signed by remember { mutableStateOf<File?>(null) }
    val page = file.reader.currentPage

    LaunchedEffect(Unit) {
        boxes = withContext(Dispatchers.IO) { runCatching { file.doc.view.signatureBoxes().filter { it.values.isEmpty() } }.getOrDefault(emptyList()) }
        if (boxes.isNotEmpty()) { where = CertWhere.Box; box = boxes.first().name }
    }
    val choosePfx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val f = withContext(Dispatchers.IO) {
                runCatching {
                    val name = (uri.lastPathSegment?.substringAfterLast('/') ?: "certificate").replace(Regex("[^A-Za-z0-9 ._-]"), "").ifBlank { "certificate" }
                    val out = File(certDir(ctx), if (name.endsWith(".pfx", true) || name.endsWith(".p12", true)) name else "$name.pfx")
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
                    out
                }.getOrNull()
            }
            if (f == null) problem = "Leaf could not read that file." else { pfx = f; owner = null; password = ""; problem = null }
        }
    }
    val saveSigned = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val s = signed ?: return@rememberLauncherForActivityResult
        if (uri == null) { working = null; return@rememberLauncherForActivityResult }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { o -> s.inputStream().use { it.copyTo(o) } } }.isSuccess }
            s.delete(); signed = null; working = null
            if (ok) { onClose(); app.toast = "Signed copy saved. Your open file is unchanged." } else problem = "Leaf could not write the signed file there. Choose another place."
        }
    }

    fun checkOwner() {
        val f = pfx ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.certificateOwner(f, password) } }
            r.onSuccess { owner = it; problem = null }.onFailure { owner = null; problem = it.message ?: "That password does not open this certificate." }
        }
    }

    fun sign() {
        val f = pfx ?: return
        if (where == CertWhere.Box && box == null) { problem = "Choose which signature box to sign."; return }
        working = "Signing"
        scope.launch {
            val out = File(workingDir(ctx, "tools"), "signed-${System.nanoTime()}.pdf")
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(workingDir(ctx, "tools"), "to-sign-${System.nanoTime()}.pdf")
                    try {
                        file.doc.saveCopy(tmp)
                        val rect = if (where == CertWhere.Page) PageRect(0.55f, 0.86f, 0.95f, 0.95f) else null
                        PdfBoxTools.signFile(tmp, out, f, password, if (where == CertWhere.Page) page else 0, rect, reason.trim(), "", if (where == CertWhere.Box) box else null)
                    } finally { tmp.delete() }
                }
            }
            r.onSuccess { signed = out; working = "Choosing where to save"; saveSigned.launch(file.name.removeSuffix(".pdf").removeSuffix(".PDF") + " (signed).pdf") }
                .onFailure { out.delete(); working = null; problem = (it as? IllegalArgumentException)?.message ?: "Could not sign: ${it.message ?: "unknown problem"}" }
        }
    }

    LeafDialog("Sign with a certificate", onClose, content = {
        Column(Modifier.heightIn(max = (LeafSpace.s10 * 11).dp).verticalScroll(rememberScrollState())) {
            if (making) {
                Txt("Make a certificate in your name. Other people's readers will not know who made it, so they show the signer as unknown.", Leaf.type.body)
                Field(newName, { newName = it; problem = null }, "Your name")
                Field(password, { password = it; problem = null }, "Choose a password", password = true)
            } else {
                Txt(pfx?.let { "Certificate: ${it.name}" } ?: "Choose your certificate file (.pfx or .p12), or make one.", Leaf.type.body)
                androidx.compose.foundation.layout.Row {
                    LeafButton(if (pfx == null) "Choose a file" else "Choose another", { choosePfx.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*")) }, icon = LeafIcons.FolderOpen)
                    LeafButton("Make one", { making = true; password = "" })
                }
                if (pfx != null) {
                    Field(password, { password = it; owner = null; problem = null }, "Certificate password", password = true, onDone = ::checkOwner)
                    owner?.let { Txt("Belongs to $it.", Leaf.type.caption, c.success) }
                    Txt("Where the signature shows", Leaf.type.label)
                    Segmented(CertWhere.entries.filter { it != CertWhere.Box || boxes.isNotEmpty() }.map { it to it.label }, where, { where = it; problem = null })
                    when (where) {
                        CertWhere.Page -> Txt("A box at the bottom right of page ${page + 1}.", Leaf.type.caption, c.textMuted)
                        CertWhere.Hidden -> Txt("Nothing shows on the page; readers still list the signature.", Leaf.type.caption, c.textMuted)
                        CertWhere.Box -> Segmented(boxes.map { it.name to it.label.ifBlank { it.name } }, box ?: "", { box = it })
                    }
                    Field(reason, { reason = it }, "Reason (optional), for example: I approve this")
                }
            }
            problem?.let { Txt(it, Leaf.type.caption, c.danger) }
            working?.let { Txt("$it…", Leaf.type.caption, c.textMuted) }
        }
    }) {
        LeafButton("Cancel", { if (making) making = false else onClose() })
        if (making) LeafButton("Make", {
            scope.launch {
                val name = newName.trim()
                val out = File(certDir(ctx), name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "certificate" } + ".pfx")
                val r = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.makeCertificate(name, password, out) } }
                r.onSuccess { pfx = out; making = false; owner = name; problem = null }.onFailure { problem = it.message ?: "Could not make the certificate." }
            }
        }, primary = true, enabled = newName.isNotBlank() && password.isNotEmpty())
        else LeafButton("Sign", { sign() }, primary = true, enabled = pfx != null && password.isNotEmpty() && working == null)
    }
}
