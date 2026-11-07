package leaf.pdf.jvm

import leaf.pdf.TextExportOptions
import leaf.pdf.TextExportResult
import leaf.pdf.TextFormat
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException

/**
 * Saves the words of a PDF as plain text, Markdown or a web page. PDFBox reads every line with its font size, bold and italic and position; Leaf then
 * rebuilds what the page layout says: headings (bigger type), paragraphs (lines close together, joined), lists (a bullet or number at the start) and
 * bold and italic. Tables and columns are not understood and come out as lines. The file is written through a temporary file and renamed.
 */
internal object PdfTextExport {
    // ---- What is read ----
    class Run(val text: String, val bold: Boolean, val italic: Boolean)
    class Line(val page: Int, val runs: List<Run>, val size: Float, val x: Float, val y: Float, val pageHeight: Float) {
        /** In the top or bottom tenth of the page, where running headers, footers and page numbers sit. */
        val inMargin: Boolean get() = pageHeight > 0f && (y < pageHeight * 0.1f || y > pageHeight * 0.9f)
        val text: String get() = runs.joinToString("") { it.text }.trim()
        val allBold: Boolean get() = runs.filter { it.text.isNotBlank() }.let { r -> r.isNotEmpty() && r.all { it.bold } }
    }

    private class Collector : PDFTextStripper() {
        val lines = ArrayList<Line>()
        /** One word of the line being read: where it starts and how it is set. */
        private class Piece(val x: Float, val runs: List<Run>, val rtl: Boolean)
        private var pieces = ArrayList<Piece>(); private var size = 0f; private var y = 0f

        init { setSortByPosition(false); setSuppressDuplicateOverlappingText(true) }

        /** Ends the line: words a PDF draws out of order (a right-aligned page number drawn first, say) are put back left to right, unless the line has right-to-left script. */
        private fun flush() {
            if (pieces.isNotEmpty()) {
                val ordered = if (pieces.none { it.rtl } && pieces.zipWithNext().any { (a, b) -> b.x < a.x - 1f }) pieces.sortedBy { it.x } else pieces
                val runs = ArrayList<Run>()
                for ((i, p) in ordered.withIndex()) { if (i > 0) runs += Run(" ", false, false); runs += p.runs }
                if (runs.any { it.text.isNotBlank() }) lines += Line(currentPageNo - 1, merge(runs), size, ordered.minOf { it.x }, y, displayedHeight())
            }
            pieces = ArrayList(); size = 0f
        }
        /** Height of the page as it is shown (the lines' y values are measured in that frame, so a page turned a quarter turn is as tall as it is wide). */
        private fun displayedHeight(): Float {
            val page = currentPage ?: return 0f
            val box = page.cropBox ?: page.mediaBox
            return if (page.rotation % 180 != 0) box.width else box.height
        }
        private fun merge(list: List<Run>): List<Run> {
            val out = ArrayList<Run>()
            for (r in list) { val last = out.lastOrNull(); if (last != null && last.bold == r.bold && last.italic == r.italic) out[out.size - 1] = Run(last.text + r.text, r.bold, r.italic) else out += r }
            return out
        }
        private fun bold(t: TextPosition): Boolean {
            val n = t.font?.name.orEmpty().lowercase()
            return "bold" in n || "black" in n || "heavy" in n || (t.font?.fontDescriptor?.fontWeight ?: 0f) >= 700f
        }
        private fun italic(t: TextPosition): Boolean {
            val n = t.font?.name.orEmpty().lowercase()
            return "italic" in n || "oblique" in n || t.font?.fontDescriptor?.isItalic == true
        }

        override fun startPage(page: PDPage) { pieces = ArrayList(); size = 0f; super.startPage(page) }
        override fun endPage(page: PDPage) { flush(); super.endPage(page) }
        override fun writeLineSeparator() { flush() }
        override fun writeWordSeparator() {}
        override fun writeString(text: String, positions: List<TextPosition>) {
            if (positions.isEmpty()) return
            if (pieces.isEmpty()) y = positions[0].yDirAdj
            for (p in positions) size = maxOf(size, p.fontSizeInPt)
            val rtl = text.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
            // a jump back to the left inside one word means the PDF drew a later part of the line first: keep the parts apart so they can be put in order
            val parts = ArrayList<List<TextPosition>>(); var from = 0
            if (!rtl) for (i in 1 until positions.size) if (positions[i].xDirAdj < positions[i - 1].xDirAdj - 2f) { parts += positions.subList(from, i); from = i }
            parts += positions.subList(from, positions.size)
            for (part in parts) {
                val joined = part.joinToString("") { it.unicode.orEmpty() }
                val runs = if (parts.size == 1 && joined != text) listOf(Run(text, bold(part[0]), italic(part[0]))) else part.map { Run(it.unicode.orEmpty(), bold(it), italic(it)) }
                pieces += Piece(part.minOf { it.xDirAdj }, runs, rtl)
            }
        }
        override fun writeString(text: String) {}
    }

    private val LIGATURES = mapOf('ﬀ' to "ff", 'ﬁ' to "fi", 'ﬂ' to "fl", 'ﬃ' to "ffi", 'ﬄ' to "ffl")
    private fun clean(s: String): String {
        val sb = StringBuilder()
        for (ch in s) when {
            ch == '­' || ch == '​' || ch == '﻿' -> {}
            ch == ' ' || ch == ' ' || ch == ' ' || ch == ' ' -> sb.append(' ')
            LIGATURES.containsKey(ch) -> sb.append(LIGATURES[ch])
            ch < ' ' && ch != '\t' -> {}
            else -> sb.append(ch)
        }
        return sb.toString().replace(Regex("(?:\\s*[.\u2026]){4,}\\s*"), " ").replace(Regex("[ \\t]{2,}"), " ")
    }

    // ---- What is built ----
    private sealed class Block {
        class Page(val number: Int) : Block()
        class Heading(val level: Int, val runs: List<Run>) : Block()
        class Para(val runs: List<Run>) : Block()
        class Item(val ordered: Boolean, val number: String?, val runs: List<Run>) : Block()
        class Raw(val text: String, val gapBefore: Boolean) : Block()
    }

    private val PAGE_NUMBER = Regex("^(?:[-–—]\\s*)?(?:page\\s+)?\\d{1,5}(?:\\s*(?:of|/)\\s*\\d{1,5})?(?:\\s*[-–—])?$", RegexOption.IGNORE_CASE)
    private val BULLET = Regex("^([•◦▪▫‣●○■□·◆◇▶►–—*-])\\s+(\\S.*)$")
    private val NUMBERED = Regex("^(\\d{1,3}|[a-z])[.)]\\s+(\\S.*)$")

    private fun shape(text: String) = text.replace(Regex("\\d+"), "#").trim()

    /** Lines of the chosen pages with page numbers and running headers or footers (lines in the top or bottom tenth of the page) dropped when asked. */
    private fun withoutRunning(pages: Map<Int, List<Line>>, drop: Boolean): Map<Int, List<Line>> {
        if (!drop) return pages
        val seen = HashMap<String, Int>()
        for (l in pages.values) for (line in l.filter { it.inMargin }.map { shape(it.text) }.distinct()) seen.merge(line, 1, Int::plus)
        val need = maxOf(3, pages.size / 2 + 1)
        return pages.mapValues { (_, l) -> l.filterNot { it.inMargin && (PAGE_NUMBER.matches(it.text) || (pages.size >= 3 && (seen[shape(it.text)] ?: 0) >= need)) } }
    }

    private fun endsSentence(t: String) = t.trimEnd().lastOrNull()?.let { it in ".?!:;\"”’)" } == true

    private fun joinRuns(a: List<Run>, b: List<Run>): List<Run> {
        val at = a.joinToString("") { it.text }; val bt = b.joinToString("") { it.text }
        val hyphen = at.length >= 2 && at.endsWith("-") && at[at.length - 2].isLetter() && bt.firstOrNull()?.isLowerCase() == true
        val left = if (hyphen) a.dropLastChars(1) else a
        return left + (if (hyphen) emptyList() else listOf(Run(" ", false, false))) + b
    }
    private fun List<Run>.dropLastChars(n: Int): List<Run> {
        if (isEmpty()) return this
        val last = last(); return dropLast(1) + Run(last.text.dropLast(n), last.bold, last.italic)
    }
    private fun List<Run>.trimmed(): List<Run> {
        val r = ArrayList(this)
        while (r.isNotEmpty() && r.first().text.isBlank()) r.removeAt(0)
        while (r.isNotEmpty() && r.last().text.isBlank()) r.removeAt(r.size - 1)
        if (r.isNotEmpty()) { r[0] = Run(r[0].text.trimStart(), r[0].bold, r[0].italic); r[r.size - 1] = r.last().let { Run(it.text.trimEnd(), it.bold, it.italic) } }
        return r
    }
    private fun List<Run>.plain() = joinToString("") { it.text }

    private fun build(pages: Map<Int, List<Line>>): List<Block> {
        val all = pages.values.flatten()
        // the usual size of type: the one most characters are set in
        val weights = HashMap<Float, Int>()
        for (l in all) weights.merge((Math.round(l.size * 2) / 2f), l.text.length, Int::plus)
        val body = weights.maxByOrNull { it.value }?.key ?: 10f
        fun candidate(l: Line) = l.size >= body * 1.12f && l.text.length <= 100
        val sizes = all.filter { candidate(it) }.map { Math.round(it.size * 2) / 2f }.distinct().sortedDescending()
        fun levelOf(size: Float) = (sizes.indexOf(Math.round(size * 2) / 2f) + 1).coerceIn(1, 4)

        val blocks = ArrayList<Block>()
        for ((page, lines) in pages) {
            blocks += Block.Page(page + 1)
            var cur: Block? = null; var prev: Line? = null; var margin = lines.minOfOrNull { it.x } ?: 0f
            var curLast: Line? = null
            fun close() { cur?.let { blocks += it }; cur = null; curLast = null }
            for (l in lines) {
                val text = clean(l.text)
                if (text.isBlank()) continue
                val runs = l.runs.map { Run(clean(it.text), it.bold, it.italic) }.trimmed()
                val p = prev
                val gap = if (p == null) 0f else l.y - p.y
                val bullet = BULLET.matchEntire(text); val numbered = NUMBERED.matchEntire(text)
                val head = candidate(l) && bullet == null && numbered == null
                val loneBold = !head && l.allBold && text.length <= 80 && !endsSentence(text) && (p == null || gap > 1.4f * l.size) && l.size >= body * 0.95f
                val c = cur
                when {
                    head || loneBold -> {
                        val level = if (head) levelOf(l.size) else minOf(sizes.size + 1, 4)
                        if (c is Block.Heading && c.level == level && gap in 0f..(1.5f * l.size) && p != null && Math.abs(p.size - l.size) < 0.6f) cur = joinRuns(c.runs, runs).let { j -> if (j.plain().length > 120) Block.Para(j) else Block.Heading(level, j) }
                        else { close(); cur = Block.Heading(level, runs) }
                    }
                    bullet != null || numbered != null -> {
                        close()
                        val markLen = (bullet ?: numbered)!!.groupValues[1].length
                        val trimmed = if (markLen > 0) dropMarker(runs, text, bullet?.groupValues?.get(1) ?: numbered!!.groupValues[1], numbered != null) else runs
                        cur = Block.Item(numbered != null, numbered?.groupValues?.get(1), trimmed)
                    }
                    c is Block.Item && p != null && gap in 0f..(1.5f * l.size) && l.x > margin + 0.5f * l.size && Math.abs(p.size - l.size) < 0.6f -> cur = Block.Item(c.ordered, c.number, joinRuns(c.runs, runs))
                    c is Block.Para && p != null && gap in 0f..(1.7f * l.size) && Math.abs(p.size - l.size) < 0.6f && !(endsSentence(c.runs.plain()) && l.x - margin > 1.2f * l.size) -> cur = Block.Para(joinRuns(c.runs, runs))
                    else -> { close(); cur = Block.Para(runs) }
                }
                prev = l; curLast = l
            }
            close()
        }
        return blocks
    }

    /** Without page markers the page boundaries go; a paragraph that stops mid-sentence at the end of a page and goes on at the top of the next becomes one paragraph. */
    private fun settle(blocks: List<Block>, marks: Boolean): List<Block> {
        if (marks) return blocks
        val out = ArrayList<Block>(); var boundary = false
        for (b in blocks) {
            if (b is Block.Page) { boundary = true; continue }
            val last = out.lastOrNull()
            if (boundary && b is Block.Para && last is Block.Para && !endsSentence(last.runs.plain()) && b.runs.plain().firstOrNull()?.isLowerCase() == true) out[out.size - 1] = Block.Para(joinRuns(last.runs, b.runs)) else out += b
            boundary = false
        }
        return out
    }

    private fun dropMarker(runs: List<Run>, text: String, marker: String, numbered: Boolean): List<Run> {
        var toDrop = text.indexOf(marker) + marker.length + (if (numbered) 1 else 0)
        while (toDrop < text.length && text[toDrop] == ' ') toDrop++
        val out = ArrayList<Run>(); var left = toDrop
        for (r in runs) {
            if (left <= 0) { out += r; continue }
            if (r.text.length <= left) left -= r.text.length else { out += Run(r.text.substring(left), r.bold, r.italic); left = 0 }
        }
        return out.trimmed()
    }

    // ---- What is written ----
    private val URL = Regex("(?:https?://|www\\.)[^\\s<>\"]+")
    private fun splitUrl(s: String): Pair<String, String> { var u = s; var tail = ""; while (u.isNotEmpty() && u.last() in ".,;:!?)]}'\"") { tail = u.last() + tail; u = u.dropLast(1) }; return u to tail }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun escAttr(s: String) = esc(s).replace("\"", "&quot;")
    private fun escMd(s: String) = s.replace(Regex("([\\\\`*_\\[\\]<>])")) { "\\" + it.value }
    /** In a paragraph, words that would read as a list or heading when they start the line are escaped too. */
    private fun escStart(s: String) = s.replace(Regex("^(#{1,6} |[-+] |\\d+[.)] )")) { "\\" + it.value }

    private fun inlineMd(runs: List<Run>): String {
        val sb = StringBuilder()
        for (r in runs) {
            if (r.text.isEmpty()) continue
            val lead = r.text.takeWhile { it == ' ' }; val tail = r.text.trimStart().takeLastWhile { it == ' ' }; val core = r.text.trim()
            sb.append(lead)
            if (core.isNotEmpty()) {
                var out = ""; var at = 0
                for (m in URL.findAll(core)) {
                    val (u, t) = splitUrl(m.value); out += escMd(core.substring(at, m.range.first)) + "<" + (if (u.startsWith("www.")) "https://$u" else u) + ">" + escMd(t); at = m.range.last + 1
                }
                out += escMd(core.substring(at))
                val mark = (if (r.bold) "**" else "") + (if (r.italic) "*" else "")
                val closing = (if (r.italic) "*" else "") + (if (r.bold) "**" else "")
                sb.append(mark).append(out).append(closing)
            }
            sb.append(tail)
        }
        return sb.toString().replace("****", "").replace(Regex("\\*\\*\\s+\\*\\*"), " ")
    }

    private fun inlineHtml(runs: List<Run>): String {
        val sb = StringBuilder()
        for (r in runs) {
            if (r.text.isEmpty()) continue
            var out = ""; var at = 0
            for (m in URL.findAll(r.text)) {
                val (u, t) = splitUrl(m.value); val href = if (u.startsWith("www.")) "https://$u" else u
                out += esc(r.text.substring(at, m.range.first)) + "<a href=\"${escAttr(href)}\">${esc(u)}</a>" + esc(t); at = m.range.last + 1
            }
            out += esc(r.text.substring(at))
            if (r.bold && r.text.isNotBlank()) out = "<strong>$out</strong>"
            if (r.italic && r.text.isNotBlank()) out = "<em>$out</em>"
            sb.append(out)
        }
        return sb.toString()
    }

    private fun words(blocks: List<Block>, raw: List<String>): Int =
        blocks.sumOf { b -> when (b) { is Block.Heading -> b.runs.plain(); is Block.Para -> b.runs.plain(); is Block.Item -> b.runs.plain(); else -> "" }.split(Regex("\\s+")).count { it.isNotEmpty() } } +
            raw.sumOf { it.split(Regex("\\s+")).count { w -> w.isNotEmpty() } }

    private fun writeText(blocks: List<Block>, o: TextExportOptions): String {
        val sb = StringBuilder()
        fun para(s: String) { if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append(if (sb.endsWith("\n")) "\n" else "\n\n"); sb.append(s).append("\n") }
        for (b in blocks) when (b) {
            is Block.Page -> para("[Page ${b.number}]")
            is Block.Heading -> para(b.runs.plain())
            is Block.Para -> para(b.runs.plain())
            is Block.Item -> { if (sb.isNotEmpty() && !sb.endsWith("\n")) sb.append("\n"); sb.append(if (b.ordered) "${b.number}. " else "- ").append(b.runs.plain()).append("\n") }
            is Block.Raw -> { if (b.gapBefore && !sb.endsWith("\n\n") && sb.isNotEmpty()) sb.append("\n"); sb.append(b.text).append("\n") }
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun writeMarkdown(blocks: List<Block>): String {
        val sb = StringBuilder()
        var inList = false
        fun gap() { if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append(if (sb.endsWith("\n")) "\n" else "\n\n") }
        for (b in blocks) {
            if (b !is Block.Item && inList) { inList = false; gap() }
            when (b) {
                is Block.Page -> { gap(); sb.append("---\n\n<!-- Page ${b.number} -->\n") }
                is Block.Heading -> { gap(); sb.append("#".repeat(b.level)).append(' ').append(inlineMd(b.runs.map { Run(it.text, false, it.italic) }).trim()).append("\n") }
                is Block.Para -> { gap(); sb.append(escStart(inlineMd(b.runs).trim())).append("\n") }
                is Block.Item -> { if (!inList) gap(); inList = true; sb.append(if (b.ordered && b.number?.all { it.isDigit() } == true) "${b.number}. " else "- ").append(inlineMd(b.runs).trim()).append("\n") }
                is Block.Raw -> sb.append(escMd(b.text)).append("\n")
            }
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun writeHtml(blocks: List<Block>, title: String): String {
        val sb = StringBuilder()
        sb.append("<!doctype html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>").append(esc(title)).append("</title>\n<style>\n")
        sb.append(":root { color-scheme: light dark; }\nbody { font-family: system-ui, \"Segoe UI\", sans-serif; line-height: 1.6; max-width: 46rem; margin: 2rem auto; padding: 0 1rem; }\n")
        sb.append("h1, h2, h3, h4 { line-height: 1.25; margin: 1.6em 0 0.5em; }\n.page-mark { margin: 2rem 0 1rem; padding-top: 0.5rem; border-top: 1px solid #8884; font-size: 0.85rem; opacity: 0.7; }\n</style>\n</head>\n<body>\n")
        var list: String? = null
        fun closeList() { list?.let { sb.append("</$it>\n") }; list = null }
        for (b in blocks) {
            if (b !is Block.Item) closeList()
            when (b) {
                is Block.Page -> sb.append("<div class=\"page-mark\" id=\"page-${b.number}\">Page ${b.number}</div>\n")
                is Block.Heading -> sb.append("<h${b.level}>").append(inlineHtml(b.runs.map { Run(it.text, false, it.italic) }).trim()).append("</h${b.level}>\n")
                is Block.Para -> sb.append("<p>").append(inlineHtml(b.runs).trim()).append("</p>\n")
                is Block.Item -> {
                    val kind = if (b.ordered) "ol" else "ul"
                    if (list != kind) { closeList(); sb.append(if (b.ordered && b.number?.all { it.isDigit() } == true && b.number != "1") "<ol start=\"${b.number}\">\n" else "<$kind>\n"); list = kind }
                    sb.append("<li>").append(inlineHtml(b.runs).trim()).append("</li>\n")
                }
                is Block.Raw -> sb.append("<p>").append(esc(b.text)).append("</p>\n")
            }
        }
        closeList()
        sb.append("</body>\n</html>\n")
        return sb.toString()
    }

    fun export(source: File, pages: List<Int>, format: TextFormat, options: TextExportOptions, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, ownerPassword: String? = null): TextExportResult {
        if (PdfProtect.copyLimited(source, "")) {
            val typed = ownerPassword.orEmpty()
            require(typed.isNotEmpty()) { PdfProtect.COPY_LIMITED }
            require(PdfProtect.mayCopy(source, typed)) { PdfProtect.WRONG }
        }
        require(!target.exists()) { "${target.name} already exists. Choose a different name." }
        require(pages.isNotEmpty()) { "Choose at least one page." }
        val tmp = File(target.path + ".leaf-tmp")
        try {
            val read = LinkedHashMap<Int, List<Line>>(); var title = source.nameWithoutExtension
            try {
                Loader.loadPDF(RandomAccessReadBufferedFile(source), ownerPassword.orEmpty()).use { d ->
                    require(pages.all { it in 0 until d.numberOfPages }) { "One of the chosen pages is not in this document." }
                    d.documentInformation.title?.takeIf { it.isNotBlank() }?.let { title = it.trim() }
                    for ((n, p) in pages.sorted().distinct().withIndex()) {
                        if (cancelled()) throw CancellationException()
                        val c = Collector(); c.startPage = p + 1; c.endPage = p + 1
                        c.getText(d)
                        read[p] = c.lines.filter { it.page == p }
                        onProgress(n + 1, pages.size)
                    }
                }
            } catch (e: InvalidPasswordException) { throw IllegalArgumentException("This PDF is protected by a password, so Leaf cannot read its words. Remove the password first with Protect.") }

            val withoutText = read.filter { (_, l) -> l.none { clean(it.text).isNotBlank() } }.keys.toList()
            require(withoutText.size < read.size) { "These pages have no words Leaf can read: they are pictures of text, such as a scan. Use \"Scan to text\" first, then save the words of the copy it makes." }
            val kept = withoutRunning(read, options.dropRunningText)

            val marks = options.pageMarkers && read.size > 1
            val text: String
            val count: Int
            if (format == TextFormat.Text && options.keepLineBreaks) {
                val sb = StringBuilder(); var n = 0
                for ((p, lines) in kept) {
                    if (marks) { if (sb.isNotEmpty()) sb.append("\n"); sb.append("[Page ${p + 1}]\n\n") }
                    var prev: Line? = null
                    for (l in lines) { val t = clean(l.text).trim(); if (t.isEmpty()) continue; if (prev != null && l.y - prev.y > 1.7f * l.size) sb.append("\n"); sb.append(t).append("\n"); n += t.split(Regex("\\s+")).size; prev = l }
                }
                text = sb.toString().trimEnd() + "\n"; count = n
            } else {
                val blocks = settle(build(kept), marks)
                count = words(blocks, emptyList())
                text = when (format) { TextFormat.Text -> writeText(blocks, options); TextFormat.Markdown -> writeMarkdown(blocks); TextFormat.Web -> writeHtml(blocks, title) }
            }
            tmp.writeText(text, Charsets.UTF_8)
            check(tmp.length() > 0) { "Leaf could not write the words, so it did not keep the file." }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return TextExportResult(read.size, count, withoutText)
        } finally { if (tmp.exists()) tmp.delete() }
    }
}
