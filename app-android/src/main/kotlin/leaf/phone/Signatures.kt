package leaf.phone

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.AccessStatus
import leaf.pdf.SignatureCheck
import leaf.pdf.jvm.PdfBoxTools
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import java.io.File

/** One signature in plain words: each thing Leaf looked at, and whether it is fine. [last]: no other signature comes after it. */
private fun saysAbout(s: SignatureCheck, last: Boolean): List<Pair<Boolean, String>> = buildList {
    if (s.problem != null) { add(false to s.problem!!); return@buildList }
    add(true to "The signature matches: the part it covers has not been changed.")
    add(s.coversWholeFile to when {
        s.coversWholeFile -> "Nothing was added to the file after it was signed."
        last -> "Something was added to the file after it was signed. The signed part is untouched, but look at what was added."
        else -> "More was added after this signature, such as the next signature. The signed part is untouched, but look at what was added."
    })
    add(s.issuerKnown to if (s.issuerKnown) "Android trusts whoever issued this certificate." else "Android does not know who issued this certificate, so Leaf cannot say the signer is who they claim to be.")
}

private fun SignatureCheck.status() = when { !valid -> AccessStatus.Fail; !coversWholeFile || !issuerKnown -> AccessStatus.Warn; else -> AccessStatus.Pass }

/**
 * Check signatures (F035): who signed the open file, whether each signature still matches, and what Leaf cannot tell. It reads the file as
 * it was opened or last saved, not the changes made since, because those are never part of what was signed.
 */
@Composable
fun SignaturesPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    var list by remember { mutableStateOf<List<SignatureCheck>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(file) {
        if (file.locked) { problem = "This file was opened with a password. Leaf can only check signatures in files that open without one."; return@LaunchedEffect }
        withContext(Dispatchers.IO) {
            runCatching {
                if (!file.separate) return@runCatching PdfBoxTools.checkSignatures(file.work)
                val now = File(app.files.runFolder(), "check.pdf")
                try { file.doc.saveCopy(now); PdfBoxTools.checkSignatures(now) } finally { now.delete() }
            }
        }.onSuccess { list = it }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            problem = if (it is OutOfMemoryError) "This file is too big to check on this phone. Leaf on Windows can check it." else "Leaf could not read the signatures in this file. It may be damaged."
        }
    }
    ToolPage("Check signatures", onBack = onClose) {
        Hint("Certificate signatures show who signed a file and whether it changed afterwards. A signature drawn or placed as a picture is not one, so it is not listed here.")
        problem?.let { ProblemCard("Leaf could not check this file", it, onClose = onClose); return@ToolPage }
        val l = list
        if (l == null) { Txt("Checking the signatures…", Leaf.type.body, c.textMuted); return@ToolPage }
        if (l.isEmpty()) { Txt("This file has no certificate signatures.", Leaf.type.heading); return@ToolPage }
        val bad = l.count { !it.valid }
        Txt(when {
            bad > 0 && l.size == 1 -> "This signature cannot be trusted."
            bad > 0 -> "$bad of ${l.size} signatures cannot be trusted."
            l.size == 1 -> "This signature matches the file."
            else -> "All ${l.size} signatures match the file."
        }, Leaf.type.heading)
        if (file.dirty && !file.separate) Hint("The changes you have not saved are not part of this check.")
        l.forEachIndexed { i, s ->
            Column(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(LeafRadius.lg.dp)).padding(LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    StatusPill(s.status())
                    Txt("${if (s.valid) "Signed by" else "Signature by"} ${s.signer}", Leaf.type.label, modifier = Modifier.weight(1f))
                }
                val about = listOfNotNull(s.signedAt?.let { "On $it, by the signer's own clock" }, s.reason.takeIf { it.isNotBlank() }?.let { "Reason: $it" }, s.location.takeIf { it.isNotBlank() }?.let { "Place: $it" })
                if (about.isNotEmpty()) Column { about.forEach { Txt(it, Leaf.type.caption, c.textMuted) } }
                for ((ok, text) in saysAbout(s, last = i == l.lastIndex)) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafIcon(if (ok) LeafIcons.Check else LeafIcons.WarningAmber, if (ok) c.success else if (s.valid) c.warning else c.danger)
                    Txt(text, Leaf.type.body, modifier = Modifier.weight(1f))
                }
            }
        }
        Hint("Leaf works offline, so it cannot find out whether a certificate was withdrawn since it was used.")
        Hint("Leaf never saves over a signed file, because that would break its signatures. Your changes go into a new copy.")
    }
}
