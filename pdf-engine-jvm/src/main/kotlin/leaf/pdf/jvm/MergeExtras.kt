package leaf.pdf.jvm

import leaf.pdf.HeaderFooterSpec
import leaf.pdf.ResizeSpec
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination

/** The optional extras of a merge (F045): one page size, a footer with each file's name, and a contents page at the front. */
internal object MergeExtras {
    /** One merged file: its name and where its pages are now. */
    class Part(val title: String, val first: Int, val count: Int)

    private const val MARGIN = 56f
    private const val ROW = 24f
    private const val SIZE = 12f

    /** Every page gets the size of the first one; a page lying on its side keeps its direction. */
    fun samePageSize(d: PDDocument) {
        if (d.numberOfPages < 2) return
        val p = d.getPage(0); val turned = p.rotation % 180 != 0
        val (w, h) = if (turned) p.cropBox.height to p.cropBox.width else p.cropBox.width to p.cropBox.height
        PdfCrop.resize(d, ResizeSpec(w, h), (1 until d.numberOfPages).toList())
    }

    /** A name Leaf's font can write, or [other] when it has letters the font lacks. */
    private fun writable(d: PDDocument, name: String, other: String) = name.replace(Regex("\\s+"), " ").trim().ifEmpty { other }.let { n -> if (runCatching { NoteText.stampFont(d, n) }.isSuccess) n else other }

    /** The file's name at the bottom left of its pages and the page number of the new file at the bottom right. */
    fun footer(d: PDDocument, parts: List<Part>) = parts.forEachIndexed { n, p ->
        val name = writable(d, p.title, "File ${n + 1}").replace("{", "(").replace("}", ")").let { if (it.length > 40) it.take(39) + "…" else it }
        PdfMarks.headerFooter(d, HeaderFooterSpec(footerLeft = name, footerRight = "{page} / {pages}", sizePt = 9f), (p.first until p.first + p.count).toList(), "")
    }

    private fun wide(f: PDFont, s: String) = f.getStringWidth(s) / 1000f * SIZE

    /** How many contents pages [parts] need on paper [high] points tall. */
    private fun rows(high: Float) = ((high - 2 * MARGIN - 48f) / ROW).toInt().coerceAtLeast(1)

    /** Puts a page (or several) listing the files at the front; a tap on a line goes to the file. Returns how many pages it added. */
    fun contents(d: PDDocument, parts: List<Part>): Int {
        val one = d.getPage(0).cropBox; val paper = if (one.width >= 300f && one.height >= 300f && d.getPage(0).rotation % 180 == 0) PDRectangle(one.width, one.height) else PDRectangle.A4
        val names = parts.mapIndexed { n, p -> writable(d, p.title, "File ${n + 1}") }
        val font = NoteText.stampFont(d, names.joinToString(" ") + " Contents 0123456789 …")
        val per = rows(paper.height); val added = (parts.size + per - 1) / per; val firstPage = d.getPage(0); val targets = parts.map { d.getPage(it.first) }
        repeat(added) { k ->
            val page = PDPage(paper); d.pages.insertBefore(page, firstPage)
            PDPageContentStream(d, page).use { c ->
                fun write(s: String, size: Float, x: Float, y: Float) { c.beginText(); c.setFont(font, size); c.newLineAtOffset(x, y); c.showText(s); c.endText() }
                val top = paper.height - MARGIN
                if (k == 0) write("Contents", 20f, MARGIN, top - 20f)
                for (i in k * per until minOf((k + 1) * per, parts.size)) {
                    val y = top - 48f - (i - k * per + 1) * ROW + 8f
                    val number = (parts[i].first + added + 1).toString(); val room = paper.width - 2 * MARGIN - wide(font, number) - 16f
                    var name = names[i]; if (wide(font, name) > room) { while (name.isNotEmpty() && wide(font, "$name…") > room) name = name.dropLast(1); name += "…" }
                    write(name, SIZE, MARGIN, y); write(number, SIZE, paper.width - MARGIN - wide(font, number), y)
                    page.annotations = page.annotations + PDAnnotationLink().apply {
                        rectangle = PDRectangle(MARGIN, y - 6f, paper.width - 2 * MARGIN, ROW)
                        borderStyle = org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().apply { width = 0f }
                        destination = PDPageFitDestination().also { it.page = targets[i] }
                    }
                }
            }
        }
        return added
    }
}
