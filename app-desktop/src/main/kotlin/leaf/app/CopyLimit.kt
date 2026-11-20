package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.ui.components.*
import leaf.ui.theme.LeafSpace
import java.io.File

/**
 * Which files limit copying, and the owner passwords typed for them in this session. Every tool that makes something new out of a file's
 * pages, words or pictures (Merge, Split, Organise, Compress, Convert, Scan to text, Batch) asks here first, so the rule is the same
 * everywhere: a file whose owner turned off copying needs its owner password. Passwords live in memory only and are never saved.
 */
class CopyLimits(private val check: (File) -> Boolean) {
    private val limited = mutableStateMapOf<String, Boolean>()
    private val passwords = mutableStateMapOf<String, String>()

    /** The key changes when the file changes on disk, so a file protected after it was first read is read again. */
    private fun key(f: File) = (runCatching { f.canonicalPath }.getOrDefault(f.path)) + "|" + f.lastModified()
    private fun pkey(f: File) = runCatching { f.canonicalPath }.getOrDefault(f.path)

    /** True when [file] limits copying, false when it does not, null until [load] has read it. */
    fun of(file: File): Boolean? = limited[key(file)]

    /** Reads whether [file] limits copying. Off the UI thread; harmless to repeat. A file that cannot be read counts as not limited (the tool reports its own error). */
    suspend fun load(file: File) {
        val k = key(file)
        if (limited.containsKey(k)) return
        val l = withContext(Dispatchers.IO) { runCatching { check(file) }.getOrDefault(false) }
        limited[k] = l
    }

    /** Reads it on the calling thread (background work and tests). */
    fun loadNow(file: File): Boolean = limited.getOrPut(key(file)) { runCatching { check(file) }.getOrDefault(false) }

    fun password(file: File): String = passwords[pkey(file)].orEmpty()
    fun setPassword(file: File, value: String) { passwords[pkey(file)] = value }

    /** The password to hand to the engine: the typed one for a limited file, otherwise null. */
    fun passwordFor(file: File): String? = password(file).takeIf { of(file) == true && it.isNotEmpty() }

    /** True when [file] limits copying and no owner password has been typed yet: the tool's start button stays off. */
    fun blocks(file: File): Boolean = of(file) == true && password(file).isEmpty()

    /** True when any of [files] [blocks]. */
    fun blocksAny(files: List<File>): Boolean = files.any { blocks(it) }

    companion object {
        const val WHY = "Type the owner password above first."
        const val TITLE = "Copying is switched off for this file"
        fun body(what: String) = "The person who made this file turned off copying its $what. Type its owner password to continue. The owner password is the one that changes what people may do with the file, not the one that opens it."
    }
}

/** The engine's words for a wrong password (PdfProtect.WRONG). */
const val WRONG_PASSWORD = "That password is not right."

/** Asks for the owner password of a file whose owner turned off copying, then runs the waiting tool again. */
@Composable
fun OwnerPasswordDialog(state: AppState, prompt: AppState.OwnerPrompt) {
    val c = leaf.ui.theme.Leaf.colors
    var password by androidx.compose.runtime.remember(prompt) { androidx.compose.runtime.mutableStateOf("") }
    val focus = androidx.compose.runtime.remember(prompt) { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(prompt) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(c.scrim), contentAlignment = Alignment.Center) {
        leaf.ui.components.LeafSurfaceCard(Modifier.width(440.dp).onPreviewKeyEvent { e ->
            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.Escape) { state.cancelOwnerPrompt(); true }
            else if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && (e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter)) { state.answerOwnerPrompt(password); true }
            else false
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                val change = prompt.action == "change"
                Txt(if (change) "This file has limits set by its owner" else CopyLimits.TITLE, leaf.ui.theme.Leaf.type.title)
                Txt(
                    "To ${prompt.action} ${prompt.file.name}, type its owner password." + (if (change) " The changed file keeps the same limits and the same owner password." else "") +
                        " The owner password is the one that changes what people may do with the file, not the one that opens it. Leaf remembers it until you close Leaf and never saves it.",
                    leaf.ui.theme.Leaf.type.body, c.textMuted,
                )
                LeafTextInput(password, { password = it }, Modifier.fillMaxWidth(), placeholder = "Owner password", masked = true, focusRequester = focus, error = if (prompt.wrong) "That password is not right. Try again." else null)
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    leaf.ui.components.LeafButton("Continue", { state.answerOwnerPrompt(password) }, kind = leaf.ui.components.ButtonKind.Primary, enabled = password.isNotEmpty())
                    leaf.ui.components.LeafButton("Cancel", { state.cancelOwnerPrompt() }, kind = leaf.ui.components.ButtonKind.Secondary)
                }
            }
        }
    }
}

/**
 * The banner and owner-password box for [file] when its owner turned off copying; nothing otherwise. [what] names what the tool copies,
 * for example "pages" or "words". Reads the limit when [file] changes.
 */
@Composable
fun CopyLimitNotice(limits: CopyLimits, file: File?, what: String, enabled: Boolean = true, title: String = CopyLimits.TITLE) {
    if (file == null) return
    LaunchedEffect(file.path, file.lastModified()) { limits.load(file) }
    if (limits.of(file) != true) return
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        LeafBanner(title, CopyLimits.body(what), BannerKind.Warning, Modifier.fillMaxWidth())
        LeafTextInput(limits.password(file), { limits.setPassword(file, it) }, Modifier.width(320.dp), placeholder = "Owner password", masked = true, enabled = enabled)
    }
}
