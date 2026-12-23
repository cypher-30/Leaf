package leaf.app

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * One thing the command palette can do. [synonyms] are the other words people use for it ("combine" for Merge), so typing what you
 * mean finds it. A command with [available] false is still listed when it matches (so you learn Leaf does not do it yet) but cannot
 * be chosen; [note] then says why in plain words.
 */
class PaletteCommand(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val group: String,
    val shortcut: String? = null,
    val synonyms: List<String> = emptyList(),
    val available: Boolean = true,
    val note: String? = null,
    val run: () -> Unit = {},
)

/** How well [c] matches [query], 0 = not at all: the matching the phone's tool search uses too (leaf.pdf.toolScore). */
fun paletteScore(c: PaletteCommand, query: String): Int = leaf.pdf.toolScore(c.title, c.synonyms, c.description, query)

/** Commands that match, best first; equal scores keep their original order (the order the list was built in). */
fun rankCommands(commands: List<PaletteCommand>, query: String): List<PaletteCommand> = leaf.pdf.bestMatches(commands) { paletteScore(it, query) }

/** "12", "page 12", "go to page 12" or "p. 12" mean the page number 12 (one-based); anything else is null. */
fun parsePageJump(query: String): Int? = leaf.pdf.typedPageJump(query)

/** Which row is chosen after pressing an arrow: the next (or previous) available row, wrapping around; -1 when nothing can be chosen. */
fun nextSelectable(available: List<Boolean>, current: Int, step: Int): Int {
    if (available.none { it }) return -1
    var i = current
    repeat(available.size) {
        i = ((i + step) % available.size + available.size) % available.size
        if (available[i]) return i
    }
    return -1
}
