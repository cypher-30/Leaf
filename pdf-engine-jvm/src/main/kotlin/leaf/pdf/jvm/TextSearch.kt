package leaf.pdf.jvm

/** One match on a page, still in PDF user space: a box per line of text (left, bottom, right, top) and a snippet of the words around it. */
internal class RawMatch(val snippet: String, val matchStart: Int, val matchEnd: Int, val lines: List<FloatArray>)

private fun isBlank(cp: Int) = cp < 32 || cp == 0xA0 || cp == 0x2007 || cp == 0x202F || Character.isWhitespace(cp) || Character.isSpaceChar(cp)

/** Lower-cases and collapses every run of white space (including line breaks) to one space, so "two metres" also matches across a line end. */
internal fun normaliseQuery(q: String): String {
    val sb = StringBuilder()
    q.codePoints().forEach { cp ->
        if (isBlank(cp)) { if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ') }
        else sb.append(String(Character.toChars(cp)).lowercase())
    }
    return sb.toString().trim()
}

/**
 * Finds [query] in one page's characters ([codes] and, four floats each, [boxes] = left, bottom, right, top). Case does not matter, white space
 * of any kind (including line breaks) matches one space, and a soft hyphen is ignored. Matches do not overlap. Returns at most [max].
 */
internal fun findMatches(codes: IntArray, boxes: FloatArray, n: Int, query: String, max: Int = 500): List<RawMatch> {
    val q = normaliseQuery(query)
    if (q.isEmpty() || n <= 0) return emptyList()
    val hay = StringBuilder()
    val shown = StringBuilder() // the same text with its original capitals, for the snippet; always the same length as [hay]
    val origin = ArrayList<Int>(n) // for each UTF-16 unit of [hay], the character it came from
    for (i in 0 until n) {
        val cp = codes[i]
        if (cp == 0xAD) continue
        if (isBlank(cp)) {
            if (hay.isNotEmpty() && hay.last() != ' ') { hay.append(' '); shown.append(' '); origin.add(i) }
        } else {
            val s = String(Character.toChars(cp)).lowercase()
            val o = String(Character.toChars(cp))
            hay.append(s); shown.append(if (o.length == s.length) o else s); repeat(s.length) { origin.add(i) }
        }
    }
    val out = ArrayList<RawMatch>()
    var from = 0
    while (out.size < max) {
        val at = hay.indexOf(q, from)
        if (at < 0) break
        val end = at + q.length
        val (text, ms, me) = snippet(shown, at, end)
        out += RawMatch(text, ms, me, lineBoxes(codes, boxes, origin[at], origin[end - 1]))
        from = end
    }
    return out
}

private fun snippet(h: CharSequence, start: Int, end: Int): Triple<String, Int, Int> {
    val a = maxOf(0, start - 32); val b = minOf(h.length, end + 48)
    var s = h.substring(a, b)
    val lead = s.length - s.trimStart().length
    s = s.trimStart()
    val prefix = if (a > 0) "…" else ""
    val suffix = if (b < h.length) "…" else ""
    val trimmed = s.trimEnd()
    val ms = start - a - lead + prefix.length
    return Triple(prefix + trimmed + suffix, ms.coerceAtLeast(0), (ms + (end - start)).coerceAtMost(prefix.length + trimmed.length))
}

/**
 * The line number of every character (0, 1, 2 ... down the page), -1 for white space and characters without a box. Uses the same rule as
 * [lineBoxes]: a character joins the current line when its vertical middle is inside that line's box.
 */
internal fun lineIds(codes: IntArray, boxes: FloatArray, n: Int): IntArray {
    val ids = IntArray(n) { -1 }
    var line = -1
    var b = 0f; var t = 0f
    for (i in 0 until n) {
        if (isBlank(codes[i])) continue
        val cb = boxes[i * 4 + 1]; val ct = boxes[i * 4 + 3]
        if (boxes[i * 4 + 2] - boxes[i * 4] <= 0f || ct - cb <= 0f) continue
        val mid = (cb + ct) / 2
        if (line >= 0 && mid >= b && mid <= t) { b = minOf(b, cb); t = maxOf(t, ct) } else { line++; b = cb; t = ct }
        ids[i] = line
    }
    return ids
}

/** One box per line: characters whose vertical middle falls inside the current line's box join it, otherwise a new line starts. */
private fun lineBoxes(codes: IntArray, boxes: FloatArray, first: Int, last: Int): List<FloatArray> {
    val lines = ArrayList<FloatArray>()
    var cur: FloatArray? = null
    for (i in first..last) {
        if (isBlank(codes[i])) continue // spaces have no useful box; the words around them make the line box
        val l = boxes[i * 4]; val b = boxes[i * 4 + 1]; val r = boxes[i * 4 + 2]; val t = boxes[i * 4 + 3]
        if (r - l <= 0f || t - b <= 0f) continue
        val c = cur
        val mid = (b + t) / 2
        if (c != null && mid >= c[1] && mid <= c[3]) {
            c[0] = minOf(c[0], l); c[1] = minOf(c[1], b); c[2] = maxOf(c[2], r); c[3] = maxOf(c[3], t)
        } else {
            cur = floatArrayOf(l, b, r, t); lines += cur
        }
    }
    return lines
}
