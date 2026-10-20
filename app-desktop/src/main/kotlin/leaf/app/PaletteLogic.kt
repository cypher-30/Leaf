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

private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

/**
 * How well [c] matches [query], 0 = not at all. Every typed word must match something: the title (best, most when it starts the title),
 * a synonym, or the description. An empty query matches everything with the same low score so the caller keeps its own order.
 */
fun paletteScore(c: PaletteCommand, query: String): Int {
    val q = words(query)
    if (q.isEmpty()) return 1
    val title = words(c.title); val syn = c.synonyms.flatMap(::words); val desc = words(c.description)
    var total = 0
    for ((n, w) in q.withIndex()) {
        val s = when {
            title.firstOrNull()?.startsWith(w) == true && n == 0 -> 100
            title.any { it == w } -> 90
            title.any { it.startsWith(w) } -> 80
            syn.any { it == w } -> 70
            syn.any { it.startsWith(w) } -> 60
            title.any { it.contains(w) && w.length >= 3 } -> 40
            desc.any { it.startsWith(w) } -> 20
            else -> 0
        }
        if (s == 0) return 0
        total += s
    }
    return total
}

/** Commands that match, best first; equal scores keep their original order (the order the list was built in). */
fun rankCommands(commands: List<PaletteCommand>, query: String): List<PaletteCommand> =
    commands.map { it to paletteScore(it, query) }.filter { it.second > 0 }
        .withIndex().sortedWith(compareByDescending<IndexedValue<Pair<PaletteCommand, Int>>> { it.value.second }.thenBy { it.index })
        .map { it.value.first }

private val PAGE_JUMP = Regex("^(?:go\\s*to\\s*)?(?:page|pg|p\\.?)?\\s*(\\d{1,6})$", RegexOption.IGNORE_CASE)

/** "12", "page 12", "go to page 12" or "p. 12" mean the page number 12 (one-based); anything else is null. */
fun parsePageJump(query: String): Int? = PAGE_JUMP.matchEntire(query.trim())?.groupValues?.get(1)?.toIntOrNull()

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
