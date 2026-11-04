package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.pdf.Protection
import leaf.pdf.SHORT_PASSWORD
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** The Protect page: add a password and limits to a PDF, or remove a password you know. It covers the window; Back (or Esc) returns. */
@Composable
fun ProtectScreen(state: AppState, onChooseFile: () -> Unit, onOpenResult: (java.io.File) -> Unit, onShowFolder: (java.io.File) -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.closeProtect() }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack)
            Txt("Protect", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(300.dp, 760.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                    LeafSegmented(listOf("Add a password", "Remove a password"), state.protectMode, { state.chooseProtectMode(it) })
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    state.protectDone?.let { d ->
                        if (d.removed) LeafBanner("Done: a copy without a password", "It is saved as \"${d.file.name}\" next to the original. Anyone can open this copy, so keep it somewhere private. The original is unchanged and still protected.", BannerKind.Info, Modifier.fillMaxWidth())
                        else LeafBanner("Done: a protected copy", "It is saved as \"${d.file.name}\" next to the original. The original is unchanged and not protected. Keep your password safe: if you forget it, nobody can open the protected copy, not even Leaf.", BannerKind.Info, Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            LeafButton("Open the copy", { onOpenResult(d.file) }, kind = ButtonKind.Primary, icon = LeafIcons.PictureAsPdf)
                            LeafButton("Show it in its folder", { onShowFolder(d.file.parentFile) }, kind = ButtonKind.Secondary)
                        }
                    }
                    SourceCard(state, onChooseFile)
                    if (state.protectUnsaved) LeafBanner("Unsaved changes are not included", "This file has changes you have not saved. Protect uses the saved file, so save first if you want the changes in the copy.", BannerKind.Warning, Modifier.fillMaxWidth())
                    if (state.protectSource != null) { if (state.protectMode == 0) AddPassword(state) else RemovePassword(state) }
                    Spacer(Modifier.height(LeafSpace.s8.dp))
                }
            }
        }
    }
}

@Composable
private fun SourceCard(state: AppState, onChooseFile: () -> Unit) {
    val c = Leaf.colors
    val src = state.protectSource
    val busy = state.busy != null
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("The PDF", Leaf.type.title)
        if (src == null) Txt(
            if (state.protectMode == 0) "Choose the PDF you want to protect. Leaf saves a protected copy and leaves the original alone. You can also drop it on this window."
            else "Choose the protected PDF. Leaf saves a copy without the password and leaves the original alone. You can also drop it on this window.",
            Leaf.type.body, c.textMuted,
        )
    }
    LeafSurfaceCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                Txt(src?.file?.name ?: "No file chosen yet", Leaf.type.heading, if (src == null) c.textMuted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (src != null) Txt(when (src.protection) {
                    Protection.None -> "No password"
                    Protection.NeedsPassword -> "Needs a password to open"
                    Protection.Restricted -> "Opens freely, but has limits"
                }, Leaf.type.caption, c.textMuted)
            }
            LeafButton(if (src == null) "Choose a PDF" else "Choose another", onChooseFile, kind = if (src == null) ButtonKind.Primary else ButtonKind.Secondary, icon = LeafIcons.PictureAsPdf, enabled = !busy)
        }
    }
}

@Composable
private fun AddPassword(state: AppState) {
    val c = Leaf.colors
    val busy = state.busy != null
    val masked = !state.protectShow
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Password to open the file", Leaf.type.title)
        Txt(if (state.protectLimit) "Optional. Leave it empty if anyone may open the file but you only want to limit what they can do." else "Anyone who wants to open the protected copy must type this.", Leaf.type.body, c.textMuted)
        LeafTextInput(state.protectPassword, { state.protectPassword = it }, Modifier.width(320.dp), placeholder = "Password", masked = masked, enabled = !busy)
        LeafTextInput(state.protectRepeat, { state.protectRepeat = it }, Modifier.width(320.dp), placeholder = "Type it again", masked = masked, enabled = !busy)
        LeafCheckbox(state.protectShow, { state.protectShow = it }, "Show the password while I type")
        if (state.protectPassword.isNotEmpty() && state.protectPassword.length < SHORT_PASSWORD) Txt("This password is short and easy to guess. Eight or more characters is better.", Leaf.type.caption, c.textMuted)
        Txt("If you forget this password, nobody can open the protected copy, not even Leaf. There is no way to reset it.", Leaf.type.caption, c.textMuted)
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Limit what people can do", Leaf.type.title)
        LeafToggle(state.protectLimit, { state.protectLimit = it }, "Also limit what people can do with the file", enabled = !busy)
        if (state.protectLimit) {
            Txt("Untick what people may not do. Most PDF programs respect this, but it is weaker than a password to open: a determined person with the right tool can get around it.", Leaf.type.body, c.textMuted)
            LeafCheckbox(state.protectCanPrint, { state.protectCanPrint = it }, "Allow printing")
            LeafCheckbox(state.protectCanCopy, { state.protectCanCopy = it }, "Allow copying text")
            LeafCheckbox(state.protectCanEdit, { state.protectCanEdit = it }, "Allow changing pages and adding notes")
            LeafCheckbox(state.protectCanFill, { state.protectCanFill = it }, "Allow filling in forms")
            Txt("A second password is needed to change these limits later.", Leaf.type.body, c.textMuted)
            LeafTextInput(state.protectOwner, { state.protectOwner = it }, Modifier.width(320.dp), placeholder = "Password for changing the limits", masked = masked, enabled = !busy)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        val why = state.addProtectProblem() ?: if (busy) "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}." else null
        Txt(why ?: "A protected copy will be saved as \"${state.protectTarget()?.name}\" next to the original. The original is not changed.", Leaf.type.body, if (why == null) c.text else c.textMuted)
        Row { LeafButton("Make a protected copy", { state.addPassword() }, kind = ButtonKind.Primary, icon = LeafIcons.Lock, enabled = why == null) }
        // Protect works on the saved file, so the link is only offered for the file that is open, with the reason to save first.
        val openFile = runCatching { state.active?.file?.canonicalPath }.getOrNull()
        if (openFile != null && openFile == runCatching { state.protectSource?.file?.canonicalPath }.getOrNull()) {
            LeafButton("Remove hidden details...", { state.openSanitise() }, kind = ButtonKind.Quiet, icon = LeafIcons.Redact, enabled = !busy)
            Txt("Protect works on the saved file. If you remove hidden details, press Save, then come back to Protect.", Leaf.type.caption, c.textMuted)
        }
    }
}

@Composable
private fun RemovePassword(state: AppState) {
    val c = Leaf.colors
    val src = state.protectSource ?: return
    val busy = state.busy != null
    if (src.protection == Protection.None) {
        LeafBanner("This file has no password", "There is nothing to remove. Choose a file that asks for a password when opened, or has limits on printing or copying.", BannerKind.Info, Modifier.fillMaxWidth())
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        if (src.protection == Protection.NeedsPassword) Txt("The file's password", Leaf.type.title) else HintedTerm("Owner password", text = "The owner password", style = Leaf.type.title)
        Txt(
            if (src.protection == Protection.NeedsPassword) "Type the password you use to open this file. Leaf can only remove a password you already know; it cannot find or crack a forgotten one."
            else "This file opens freely but limits what people can do, such as print or copy. Type the password that was set for those limits to remove them. Leaf cannot find or crack a forgotten one.",
            Leaf.type.body, c.textMuted,
        )
        LeafTextInput(state.protectRemoveWith, { state.protectRemoveWith = it }, Modifier.width(320.dp), placeholder = "Password", masked = !state.protectShow, enabled = !busy)
        LeafCheckbox(state.protectShow, { state.protectShow = it }, "Show the password while I type")
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        val why = when {
            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
            state.protectRemoveWith.isEmpty() -> "Type the password first."
            else -> null
        }
        Txt(why ?: "A copy without the password will be saved as \"${state.protectTarget()?.name}\" next to the original. The original is not changed.", Leaf.type.body, if (why == null) c.text else c.textMuted)
        Row { LeafButton("Make a copy without the password", { state.removePassword() }, kind = ButtonKind.Primary, icon = LeafIcons.Lock, enabled = why == null) }
    }
}

/** Asks for the password of a file being opened. Enter opens it, Esc cancels. */
@Composable
fun PasswordDialog(state: AppState, prompt: AppState.PasswordPrompt) {
    val c = Leaf.colors
    var password by remember(prompt) { mutableStateOf("") }
    var show by remember(prompt) { mutableStateOf(false) }
    val focus = remember(prompt) { FocusRequester() }
    val busy = state.busy != null
    LaunchedEffect(prompt) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(c.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(440.dp).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { state.cancelPasswordPrompt(); true }
            else if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { if (password.isNotEmpty() && !busy) state.openWithPassword(prompt.file, password); true }
            else false
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                Txt("This PDF needs a password", Leaf.type.title)
                Txt("${prompt.file.name} is protected. Type its password to open it. Leaf opens a working copy without the password; the original file is not changed.", Leaf.type.body, c.textMuted)
                LeafTextInput(password, { password = it }, Modifier.fillMaxWidth(), placeholder = "Password", masked = !show, focusRequester = focus, error = if (prompt.wrong) "That password is not right. Try again." else null)
                LeafCheckbox(show, { show = it }, "Show the password while I type")
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Open", { state.openWithPassword(prompt.file, password) }, kind = ButtonKind.Primary, enabled = password.isNotEmpty() && !busy)
                    LeafButton("Cancel", { state.cancelPasswordPrompt() }, kind = ButtonKind.Secondary)
                }
            }
        }
    }
}
