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
import leaf.pdf.AccessCheck
import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

private fun AccessStatus.word() = when (this) { AccessStatus.Pass -> "Good"; AccessStatus.Warn -> "Check"; AccessStatus.Fail -> "Problem" }

/** Good, Check or Problem: a word on a soft colour, so it does not rely on the colour alone. */
@Composable
fun StatusPill(s: AccessStatus) {
    val c = Leaf.colors
    val bg = when (s) { AccessStatus.Pass -> c.accentSoft; AccessStatus.Warn -> c.warningSoft; AccessStatus.Fail -> c.dangerSoft }
    Txt(s.word(), Leaf.type.label, c.text, Modifier.background(bg, RoundedCornerShape(LeafRadius.full.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s1.dp))
}

/**
 * Accessibility check (F071) on the phone: the same checks and quick fixes as Windows (language, title in the title bar, form tab order,
 * PDF/UA mark), each fix one undo step. The tag editor stays on Windows: a phone screen is too small to rework a file's reading structure.
 */
@Composable
fun AccessPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    var list by remember { mutableStateOf<List<AccessCheck>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var language by remember { mutableStateOf(java.util.Locale.getDefault().toLanguageTag()) }
    LaunchedEffect(file.revision) {
        list = null
        withContext(Dispatchers.IO) { runCatching { file.doc.checkAccessibility() } }
            .onSuccess { list = it }.onFailure { problem = it.message ?: "Leaf could not check this file." }
    }
    fun fix(f: AccessFix, value: String = "") {
        problem = null; note = null
        app.edit("Making the change", { it.fixAccessibility(f, value) }, after = { note = "Done. Undo puts it back; Save keeps it." })
    }
    ToolPage("Accessibility check", onBack = onClose) {
        Hint("What people who use a screen reader need, including the PDF/UA points a program can check. Leaf cannot judge whether the reading order or descriptions make sense, so also try the file with TalkBack.")
        problem?.let { ProblemCard("That did not work", it, onClose = { problem = null }) }
        note?.let { Txt(it, Leaf.type.body, c.success) }
        val l = list
        if (l == null) { if (problem == null) Txt("Checking the file…", Leaf.type.body, c.textMuted); return@ToolPage }
        val fails = l.count { it.status == AccessStatus.Fail }; val warns = l.count { it.status == AccessStatus.Warn }
        Txt(if (fails == 0 && warns == 0) "No problems found in the ${l.size} things Leaf checks." else "$fails ${if (fails == 1) "problem" else "problems"} and $warns ${if (warns == 1) "thing" else "things"} to look at, out of ${l.size} checks.", Leaf.type.heading)
        // problems first, then things to look at, then what is fine
        for (r in l.sortedBy { when (it.status) { AccessStatus.Fail -> 0; AccessStatus.Warn -> 1; AccessStatus.Pass -> 2 } }) {
            Column(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(LeafRadius.lg.dp)).padding(LeafSpace.s4.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    StatusPill(r.status)
                    Txt(r.title, Leaf.type.label, modifier = Modifier.weight(1f))
                }
                Txt(r.detail, Leaf.type.body, c.textMuted)
                val idle = app.busy == null
                when (r.fix) {
                    AccessFix.Language -> {
                        Field(language, { language = it.take(20) }, "Language code, for example en-GB", label = "Language code")
                        LeafButton("Set the language", { fix(AccessFix.Language, language.trim()) }, Modifier.fillMaxWidth(), enabled = idle && language.isNotBlank())
                    }
                    AccessFix.TitleBar -> LeafButton("Show the title instead of the file name", { fix(AccessFix.TitleBar) }, Modifier.fillMaxWidth(), enabled = idle)
                    AccessFix.TabOrder -> LeafButton("Move through the form in reading order", { fix(AccessFix.TabOrder) }, Modifier.fillMaxWidth(), enabled = idle)
                    AccessFix.ClaimUa -> LeafButton("Mark the file as meeting PDF/UA", { fix(AccessFix.ClaimUa) }, Modifier.fillMaxWidth(), primary = true, enabled = idle)
                    null -> {}
                }
                if (r.id == "tagged" && r.status != AccessStatus.Pass) Hint("Tagging a file (its reading structure, picture descriptions, tables) is done in Leaf on Windows.")
            }
        }
    }
}
