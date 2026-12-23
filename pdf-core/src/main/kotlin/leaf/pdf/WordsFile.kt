package leaf.pdf

/** A paragraph read from a text, Markdown or web page file. [heading] is 1..6, or 0 for ordinary words; [mark] is what a list item starts with. */
data class WordsBlock(val text: String, val heading: Int = 0, val mark: String? = null, val depth: Int = 0, val asTyped: Boolean = false)

/** What was made from a words file: how many pages, and which characters Leaf's font does not have (they show as "?"). */
class WordsPdfResult(val pages: Int, val missing: Set<String>)

/** Reads text, Markdown and web page files as plain paragraphs (F056). Pictures, colours and page design of a web page are left out. */
object WordsFile {
    val EXTENSIONS = listOf("txt", "md", "markdown", "html", "htm")
    const val MAX_BYTES = 20_000_000L

    /** The words in [bytes]: UTF-8, or UTF-16 when the file says so, or else the older Windows letters. */
    fun decode(bytes: ByteArray): String {
        fun at(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
        val s = when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            at(0) == 0xFF && at(1) == 0xFE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            at(0) == 0xFE && at(1) == 0xFF -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: java.nio.charset.CharacterCodingException) { String(bytes, charset("windows-1252")) }
        }
        return s.replace("\r\n", "\n").replace('\r', '\n')
    }

    fun read(name: String, words: String): List<WordsBlock> = when (name.substringAfterLast('.', "").lowercase()) {
        "md", "markdown" -> markdown(words)
        "html", "htm" -> web(words)
        else -> words.split('\n').map { WordsBlock(it.trimEnd(), asTyped = true) }
    }

    fun markdown(s: String): List<WordsBlock> {
        val out = ArrayList<WordsBlock>(); val para = ArrayList<String>(); var code = false
        fun flush() { if (para.isNotEmpty()) { out += WordsBlock(plain(para.joinToString(" "))); para.clear() } }
        for (line in s.split('\n')) {
            val t = line.trim()
            if (t.startsWith("```")) { flush(); code = !code; continue }
            if (code) { out += WordsBlock(line.trimEnd(), asTyped = true); continue }
            val head = Regex("^(#{1,6})\\s+(.*?)\\s*#*$").find(t); val item = Regex("^(\\s*)([-*+]|\\d{1,9}[.)])\\s+(.*)$").find(line)
            when {
                t.isEmpty() -> flush()
                head != null -> { flush(); out += WordsBlock(plain(head.groupValues[2]), head.groupValues[1].length) }
                Regex("^([-*_])(\\s*\\1){2,}$").matches(t) -> flush()
                item != null -> { flush(); val m = item.groupValues[2]; out += WordsBlock(plain(item.groupValues[3]), mark = if (m[0].isDigit()) m else "•", depth = (item.groupValues[1].replace("\t", "    ").length / 2).coerceAtMost(4)) }
                t.startsWith(">") -> { flush(); out += WordsBlock(plain(t.trimStart('>', ' ')), depth = 1) }
                else -> para += t
            }
        }
        flush(); return out
    }

    /** Markdown words without their marks; a link keeps its address in brackets. */
    private fun plain(s: String): String = s
        .replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\[([^\\]]+)]\\(([^)\\s]+)[^)]*\\)")) { if (it.groupValues[1] == it.groupValues[2]) it.groupValues[1] else "${it.groupValues[1]} (${it.groupValues[2]})" }
        .replace(Regex("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1"), "$2").replace(Regex("(?<![\\w*])\\*(?=\\S)([^*]+?)(?<=\\S)\\*(?![\\w*])"), "$1").replace(Regex("`([^`]+)`"), "$1").trim()

    private val SKIP = setOf("script", "style", "head", "template", "noscript", "svg")
    private val BREAKS = setOf("p", "div", "section", "article", "header", "footer", "main", "nav", "aside", "ul", "ol", "table", "tr", "blockquote", "figure", "figcaption", "form", "hr", "dl", "dt", "dd", "body", "pre", "li", "h1", "h2", "h3", "h4", "h5", "h6")

    fun web(s: String): List<WordsBlock> {
        val out = ArrayList<WordsBlock>(); val now = StringBuilder()
        var heading = 0; var mark: String? = null; var pre = 0; var quote = 0
        val lists = ArrayList<Int>() // for each open list the last number, or -1 for bullets
        fun flush() {
            if (pre > 0) { val t = now.toString().trim('\n'); if (t.isNotBlank()) t.split('\n').forEach { out += WordsBlock(it.trimEnd(), asTyped = true) } }
            else { val t = now.toString().split('\n').joinToString("\n") { it.replace(Regex("[ \\t\\u000C]+"), " ").trim() }.trim(); if (t.isNotEmpty()) { out += WordsBlock(t, heading, mark, (lists.size - 1).coerceIn(0, 4) + quote.coerceAtMost(3)); mark = null } }
            now.setLength(0)
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '<') { val e = s.indexOf('<', i).let { if (it < 0) s.length else it }; val t = entities(s.substring(i, e)); now.append(if (pre > 0) t else t.replace('\n', ' ')); i = e; continue }
            if (s.startsWith("<!--", i)) { i = s.indexOf("-->", i).let { if (it < 0) s.length else it + 3 }; continue }
            val next = s.getOrNull(i + 1)
            if (next == null || !(next.isLetter() || next == '/' || next == '!' || next == '?')) { now.append('<'); i++; continue }
            val e = tagEnd(s, i); val closing = next == '/'
            val name = s.substring(i + if (closing) 2 else 1, e).takeWhile { it.isLetterOrDigit() }.lowercase()
            i = minOf(e + 1, s.length)
            if (!closing && name in SKIP) { val end = s.indexOf("</$name", i, ignoreCase = true); i = if (end < 0) s.length else minOf(tagEnd(s, end) + 1, s.length); continue }
            when {
                name == "br" -> now.append('\n')
                name == "td" || name == "th" -> if (!closing && now.isNotBlank()) now.append("  |  ")
                name in BREAKS -> {
                    flush()
                    when (name) {
                        "h1", "h2", "h3", "h4", "h5", "h6" -> heading = if (closing) 0 else name[1] - '0'
                        "ul" -> if (closing) lists.removeLastOrNullSafe() else lists += -1
                        "ol" -> if (closing) lists.removeLastOrNullSafe() else lists += 0
                        "li" -> mark = if (closing) null else if (lists.isEmpty() || lists.last() < 0) "•" else { lists[lists.lastIndex]++; "${lists.last()}." }
                        "pre" -> pre = maxOf(0, pre + if (closing) -1 else 1)
                        "blockquote" -> quote = maxOf(0, quote + if (closing) -1 else 1)
                    }
                }
            }
        }
        flush(); return out
    }

    // Kotlin's own removeLast turns into a call older Androids do not have
    private fun ArrayList<Int>.removeLastOrNullSafe() { if (isNotEmpty()) removeAt(lastIndex) }

    /** Where the tag starting at [from] ends; a ">" inside quotes does not end it. */
    private fun tagEnd(s: String, from: Int): Int {
        var q = '\u0000'
        for (k in from until s.length) { val c = s[k]; if (q != '\u0000') { if (c == q) q = '\u0000' } else if (c == '"' || c == '\'') q = c else if (c == '>') return k }
        return s.indexOf('>', from).let { if (it < 0) s.length else it } // a stray quote: the first ">" will do
    }

    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "copy" to "©", "reg" to "®", "trade" to "™", "hellip" to "…", "mdash" to "—", "ndash" to "–", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "bull" to "•", "middot" to "·", "euro" to "€", "pound" to "£", "deg" to "°", "times" to "×", "eacute" to "é", "egrave" to "è", "agrave" to "à", "ccedil" to "ç", "uuml" to "ü", "ouml" to "ö", "auml" to "ä", "ntilde" to "ñ", "szlig" to "ß")
    private fun entities(s: String): String = if ('&' !in s) s else s.replace(Regex("&(#[xX][0-9a-fA-F]{1,6}|#\\d{1,7}|\\w{2,8});")) { m ->
        val e = m.groupValues[1]
        if (e[0] != '#') NAMED[e] ?: m.value
        else (if (e[1] == 'x' || e[1] == 'X') e.drop(2).toInt(16) else e.drop(1).toInt()).let { if (it in 32..0x10FFFF && it !in 0xD800..0xDFFF) String(Character.toChars(it)) else " " }
    }
}
