package leaf.pdf.jvm

import leaf.pdf.LinkSpot
import leaf.pdf.PageRect
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSFloat
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import java.util.Calendar

/** Reads, adds, retargets and deletes the link boxes that are real annotations in the file. */
internal object LinkEdit {
    private val schemeAt = Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*:(?!\\d+(?:/|\\?|#|$))")
    private val allowed = setOf("http", "https", "mailto")

    /**
     * Turns what a person typed into an address Leaf will write: "www.example.org" gets https://, "me@example.org" becomes mailto:, and only
     * web and email addresses are accepted (a link that opens a file or runs a program is what Remove hidden details takes out).
     * Returns the address, or throws with a plain sentence.
     */
    fun cleanAddress(typed: String): String {
        val t = typed.trim()
        require(t.isNotEmpty()) { "Type a web or email address for the link to open." }
        require(t.none { it.isWhitespace() || it.isISOControl() }) { "A web address cannot have spaces in it. Check it for a stray space or a line break." }
        val scheme = schemeAt.find(t)?.value?.dropLast(1)?.lowercase()
        if (scheme != null) {
            require(scheme in allowed) { "Leaf only links to web (http, https) and email (mailto) addresses, not \"$scheme:\". Links that open files or run programs are kept out on purpose." }
            val rest = t.substring(scheme.length + 1)
            require(rest.removePrefix("//").isNotEmpty()) { "That address is only \"$scheme:\" with nothing after it." }
            return scheme + ":" + rest
        }
        if ('@' in t && "://" !in t && '/' !in t) return "mailto:$t"
        require('.' in t || t.startsWith("localhost", ignoreCase = true)) { "\"$t\" does not look like a web address. Try something like www.example.org." }
        return "https://$t"
    }

    private fun pageOf(d: PDDocument, dest: org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination?): Int? {
        val explicit: PDPageDestination = when (dest) {
            is PDPageDestination -> dest
            is PDNamedDestination -> d.documentCatalog.findNamedDestinationPage(dest) ?: return null
            else -> return null
        }
        val byPage = explicit.page?.let { p -> d.pages.indexOf(p) }?.takeIf { it >= 0 }
        return byPage ?: explicit.pageNumber.takeIf { it in 0 until d.numberOfPages }
    }

    fun read(d: PDDocument): List<LinkSpot> {
        val out = ArrayList<LinkSpot>()
        for ((pi, page) in d.pages.withIndex()) {
            val f = PageFrame(page)
            page.annotations.forEachIndexed { ai, a ->
                if (a !is PDAnnotationLink) return@forEachIndexed
                val r = a.rectangle ?: return@forEachIndexed
                val action = a.action
                val uri = (action as? PDActionURI)?.uri?.takeIf { it.isNotBlank() }
                val dest = if (uri != null) null else try { pageOf(d, a.destination ?: (action as? PDActionGoTo)?.destination) } catch (_: Exception) { null }
                out += LinkSpot(NoteReader.id(pi, ai, a), pi, f.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), uri, dest, uri == null && dest == null)
            }
        }
        return out
    }

    private fun check(d: PDDocument, uri: String?, destPage: Int?): Pair<String?, Int?> {
        require((uri != null) != (destPage != null)) { "Choose either a web or email address or a page for the link." }
        if (destPage != null) require(destPage in 0 until d.numberOfPages) { "This file has ${d.numberOfPages} page${if (d.numberOfPages == 1) "" else "s"}, so a link cannot go to page ${destPage + 1}." }
        return (uri?.let { cleanAddress(it) }) to destPage
    }

    private fun target(d: PDDocument, link: PDAnnotationLink, uri: String?, destPage: Int?) {
        link.cosObject.removeItem(COSName.DEST)
        if (uri != null) {
            link.action = PDActionURI().also { it.uri = uri }
        } else {
            link.action = PDActionGoTo().also { g -> g.destination = PDPageFitDestination().also { it.page = d.getPage(destPage!!) } }
        }
    }

    fun add(d: PDDocument, page: Int, rect: PageRect, uri: String?, destPage: Int?) {
        require(page in 0 until d.numberOfPages) { "Page ${page + 1} does not exist." }
        val (u, p) = check(d, uri, destPage)
        val pg = d.getPage(page)
        val f = PageFrame(pg)
        val a = f.point(rect.left, rect.top); val b = f.point(rect.right, rect.bottom)
        val l = minOf(a.first, b.first); val r = maxOf(a.first, b.first); val bot = minOf(a.second, b.second); val top = maxOf(a.second, b.second)
        require(r - l >= 2f && top - bot >= 2f) { "That box is too small to click. Drag a bigger one." }
        val link = PDAnnotationLink()
        link.rectangle = PDRectangle(l, bot, r - l, top - bot)
        // with no /Border many readers draw a black outline (the default is a 1 point line); say "no line" outright
        link.cosObject.setItem(COSName.BORDER, COSArray().also { arr -> repeat(3) { arr.add(COSFloat(0f)) } })
        target(d, link, u, p)
        pg.annotations = ArrayList(pg.annotations).also { it.add(link) }
    }

    private fun find(d: PDDocument, id: String): PDAnnotationLink {
        val a = NoteWriter.find(d, id)?.second
        require(a is PDAnnotationLink) { "That link is not in the document any more." }
        return a
    }

    fun change(d: PDDocument, id: String, uri: String?, destPage: Int?) {
        val link = find(d, id)
        val (u, p) = check(d, uri, destPage)
        target(d, link, u, p)
        link.setModifiedDate(Calendar.getInstance())
    }

    fun delete(d: PDDocument, id: String) {
        val (page, a) = requireNotNull(NoteWriter.find(d, id)?.takeIf { it.second is PDAnnotationLink }) { "That link is not in the document any more." }
        page.annotations = ArrayList(page.annotations).also { l -> l.removeAll { it.cosObject === a.cosObject } }
    }
}
