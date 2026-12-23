package leaf.pdf

private fun hasBox(c: PageChars, i: Int) = c.lines[i] >= 0 && c.boxes[i].let { it.right > it.left && it.bottom > it.top }

/**
 * The character of [chars] nearest to the point ([x], [y]) (page fractions), or -1 when the page has no text. A point inside a character's
 * box is at distance 0. [aspect] is page width divided by page height, so a step across counts the same as the same step down.
 */
fun nearestChar(chars: PageChars, x: Float, y: Float, aspect: Float): Int {
    var best = -1
    var bestD = Float.MAX_VALUE
    for (i in 0 until chars.count) {
        if (!hasBox(chars, i)) continue
        val b = chars.boxes[i]
        val dx = maxOf(b.left - x, 0f, x - b.right) * aspect
        val dy = maxOf(b.top - y, 0f, y - b.bottom)
        val d = dx * dx + dy * dy
        if (d < bestD) { bestD = d; best = i }
    }
    return best
}

/** One box per line of text for the characters from [first] to [last] (either order), ready to be written as a highlight. */
fun selectionRects(chars: PageChars, first: Int, last: Int): List<PageRect> {
    if (chars.count == 0 || first < 0 || last < 0) return emptyList()
    val a = minOf(first, last).coerceIn(0, chars.count - 1)
    val b = maxOf(first, last).coerceIn(0, chars.count - 1)
    val out = ArrayList<PageRect>()
    var line = -1
    var l = 0f; var t = 0f; var r = 0f; var bt = 0f
    fun flush() { if (line >= 0) out += PageRect(l, t, r, bt) }
    for (i in a..b) {
        if (!hasBox(chars, i)) continue
        val box = chars.boxes[i]
        if (chars.lines[i] != line) {
            flush(); line = chars.lines[i]; l = box.left; t = box.top; r = box.right; bt = box.bottom
        } else { l = minOf(l, box.left); t = minOf(t, box.top); r = maxOf(r, box.right); bt = maxOf(bt, box.bottom) }
    }
    flush()
    return out
}

/** The words from [first] to [last] as plain text, with line breaks turned into single spaces. */
fun selectedText(chars: PageChars, first: Int, last: Int): String {
    if (chars.count == 0 || first < 0 || last < 0) return ""
    val a = minOf(first, last).coerceIn(0, chars.count - 1)
    val b = maxOf(first, last).coerceIn(0, chars.count - 1)
    val sb = StringBuilder()
    var line = -1
    for (i in a..b) {
        // A new line reads as a space even when the PDF has no space character at the line end.
        if (chars.lines[i] >= 0) { if (line >= 0 && chars.lines[i] != line) sb.append(' '); line = chars.lines[i] }
        sb.appendCodePoint(chars.codes[i].let { if (it < 32) 32 else it })
    }
    return sb.toString().replace(Regex("\\s+"), " ").trim()
}

/** The page's own words whose middles lie inside [box], line by line; empty when there are none there (F063). */
fun wordsInBox(chars: PageChars, box: PageRect): String {
    val sb = StringBuilder(); var lastLine = Int.MIN_VALUE; var any = false
    for (i in 0 until chars.count) {
        val b = chars.boxes[i]
        if ((b.left + b.right) / 2 !in box.left..box.right || (b.top + b.bottom) / 2 !in box.top..box.bottom) continue
        val code = chars.codes[i]
        if (Character.isWhitespace(code)) { if (sb.isNotEmpty() && sb.last() != ' ' && sb.last() != '\n') sb.append(' '); continue }
        if (chars.lines[i] != lastLine && lastLine != Int.MIN_VALUE) { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append('\n') }
        lastLine = chars.lines[i]; sb.appendCodePoint(code); any = true
    }
    return if (any) sb.toString().trim() else ""
}

/**
 * The word under the point ([x], [y]) (page fractions) as the numbers of its first and last letter, or null when nothing is within [slack] of
 * it: letters and digits together (with an apostrophe or hyphen between them), or a single other sign.
 */
fun wordAt(chars: PageChars, x: Float, y: Float, slack: Float): IntRange? {
    var at = -1; var best = Float.MAX_VALUE
    for (i in 0 until chars.count) {
        if (!hasBox(chars, i)) continue
        val b = chars.boxes[i]
        val dx = maxOf(b.left - x, 0f, x - b.right); val dy = maxOf(b.top - y, 0f, y - b.bottom)
        if (dx <= slack && dy <= slack && dx * dx + dy * dy < best) { best = dx * dx + dy * dy; at = i }
    }
    if (at < 0) return null
    fun letter(i: Int) = i in 0 until chars.count && chars.lines[i] == chars.lines[at] && Character.isLetterOrDigit(chars.codes[i])
    if (!letter(at)) return at..at
    fun joins(i: Int) = i in 0 until chars.count && chars.codes[i] in JOINERS && letter(i - 1) && letter(i + 1)
    var a = at; var b = at
    while (letter(a - 1) || joins(a - 1)) a--
    while (letter(b + 1) || joins(b + 1)) b++
    return a..b
}

private val JOINERS = setOf('\''.code, '\u2019'.code, '-'.code)
