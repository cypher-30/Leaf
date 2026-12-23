package leaf.pdf

/*
 * Finding a tool by typing what you want to do (F074), the same on Windows (Ctrl+K) and the phone.
 */

private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

/**
 * How well something called [title], also known by [synonyms] and explained by [description], matches [query]; 0 = not at all. Every typed
 * word must match something: the title (best, most when it starts the title), a synonym, or the description. An empty query matches
 * everything with the same low score so the caller keeps its own order.
 */
fun toolScore(title: String, synonyms: List<String>, description: String, query: String): Int {
    val q = words(query)
    if (q.isEmpty()) return 1
    val name = words(title); val syn = synonyms.flatMap(::words); val desc = words(description)
    var total = 0
    for ((n, w) in q.withIndex()) {
        val s = when {
            name.firstOrNull()?.startsWith(w) == true && n == 0 -> 100
            name.any { it == w } -> 90
            name.any { it.startsWith(w) } -> 80
            syn.any { it == w } -> 70
            syn.any { it.startsWith(w) } -> 60
            name.any { it.contains(w) && w.length >= 3 } -> 40
            desc.any { it.startsWith(w) } -> 20
            else -> 0
        }
        if (s == 0) return 0
        total += s
    }
    return total
}

/** The items that match, best first; equal scores keep the order they came in. */
fun <T> bestMatches(items: List<T>, score: (T) -> Int): List<T> =
    items.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first } // the sort is stable

private val PAGE_JUMP = Regex("^(?:go\\s*to\\s*)?(?:page|pg|p\\.?)?\\s*(\\d{1,6})$", RegexOption.IGNORE_CASE)

/** "12", "page 12", "go to page 12" or "p. 12" mean the page number 12 (one-based); anything else is null. */
fun typedPageJump(query: String): Int? = PAGE_JUMP.matchEntire(query.trim())?.groupValues?.get(1)?.toIntOrNull()
