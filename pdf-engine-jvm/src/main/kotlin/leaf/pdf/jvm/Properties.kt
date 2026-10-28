package leaf.pdf.jvm

import leaf.pdf.DocProperties
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.common.PDMetadata
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Calendar
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/** Reads and writes the details of a PDF: the Info dictionary and, when the file has one, the matching XMP copy (edited with the JDK's XML, no extra library). */
internal object PdfProperties {
    const val MAX_LENGTH = 2000
    private const val NS_RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    private const val NS_DC = "http://purl.org/dc/elements/1.1/"
    private const val NS_PDF = "http://ns.adobe.com/pdf/1.3/"
    private const val NS_XMP = "http://ns.adobe.com/xap/1.0/"
    private const val NS_XML = "http://www.w3.org/XML/1998/namespace"
    const val XMP_NOT_UPDATED = "The title, author and other details were changed, but the second copy of them inside this file could not be updated, so some programs may still show the old ones."

    fun read(d: PDDocument, fileBytes: Long): DocProperties {
        val info = d.documentInformation
        val first = if (d.numberOfPages > 0) d.getPage(0).mediaBox else null
        val rotated = d.numberOfPages > 0 && d.getPage(0).rotation % 180 != 0
        val w = first?.width ?: 0f; val h = first?.height ?: 0f
        return DocProperties(
            title = info.title.orEmpty(), author = info.author.orEmpty(), subject = info.subject.orEmpty(), keywords = info.keywords.orEmpty(),
            madeWith = info.creator.orEmpty(), producer = info.producer.orEmpty(),
            createdMillis = info.creationDate?.timeInMillis, changedMillis = info.modificationDate?.timeInMillis,
            pdfVersion = String.format(java.util.Locale.ROOT, "%.1f", d.document.version),
            pageCount = d.numberOfPages,
            firstPageWidthPt = if (rotated) h else w, firstPageHeightPt = if (rotated) w else h,
            fileBytes = fileBytes,
            hasForm = d.documentCatalog.acroForm?.fields?.isNotEmpty() == true,
            hasNotes = d.pages.any { p -> p.annotations.any { it.subtype !in setOf("Link", "Widget", "Popup") } },
            hasBookmarks = d.documentCatalog.documentOutline?.hasChildren() == true,
        )
    }

    /** Writes the four details and the changed date. Returns [XMP_NOT_UPDATED] when the file has an XMP copy that could not be brought in line. */
    fun write(d: PDDocument, title: String, author: String, subject: String, keywords: String): String? {
        for (v in listOf(title, author, subject, keywords)) require(v.length <= MAX_LENGTH) { "Each detail can have at most $MAX_LENGTH characters." }
        val info = d.documentInformation
        val now = Calendar.getInstance()
        fun clean(s: String) = s.trim().ifEmpty { null }
        info.title = clean(title); info.author = clean(author); info.subject = clean(subject); info.keywords = clean(keywords)
        info.modificationDate = now
        val meta = d.documentCatalog.metadata ?: return null
        return try {
            val bytes = meta.createInputStream().use { it.readBytes() }
            val updated = updateXmp(bytes, clean(title), clean(author), clean(subject), clean(keywords), now)
            val replacement = PDMetadata(d); replacement.importXMPMetadata(updated)
            d.documentCatalog.metadata = replacement
            null
        } catch (_: Exception) { XMP_NOT_UPDATED }
    }

    private fun isoDate(c: Calendar): String {
        val z = java.time.ZonedDateTime.ofInstant(c.toInstant(), c.timeZone.toZoneId())
        return z.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    internal fun updateXmp(xmp: ByteArray, title: String?, author: String?, subject: String?, keywords: String?, changed: Calendar): ByteArray {
        val f = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        }
        val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(xmp))
        val descriptions = doc.getElementsByTagNameNS(NS_RDF, "Description")
        require(descriptions.length > 0) { "No description in the XMP" }
        val first = descriptions.item(0) as Element

        /** Removes [local] from every description, whether it is written as an attribute or as a child element. */
        fun clear(ns: String, local: String) {
            for (i in 0 until descriptions.length) {
                val e = descriptions.item(i) as Element
                if (e.hasAttributeNS(ns, local)) e.removeAttributeNS(ns, local)
                val kids = e.childNodes
                for (k in kids.length - 1 downTo 0) {
                    val n = kids.item(k)
                    if (n is Element && n.namespaceURI == ns && n.localName == local) e.removeChild(n)
                }
            }
        }
        fun simple(ns: String, prefix: String, local: String, value: String?) {
            clear(ns, local)
            if (value == null) return
            first.appendChild(doc.createElementNS(ns, "$prefix:$local").also { it.textContent = value })
        }
        fun list(ns: String, prefix: String, local: String, value: String?, kind: String) {
            clear(ns, local)
            if (value == null) return
            val outer = doc.createElementNS(ns, "$prefix:$local")
            val container = doc.createElementNS(NS_RDF, "rdf:$kind")
            val li = doc.createElementNS(NS_RDF, "rdf:li")
            if (kind == "Alt") li.setAttributeNS(NS_XML, "xml:lang", "x-default")
            li.textContent = value
            container.appendChild(li); outer.appendChild(container); first.appendChild(outer)
        }
        list(NS_DC, "dc", "title", title, "Alt")
        list(NS_DC, "dc", "creator", author, "Seq")
        list(NS_DC, "dc", "description", subject, "Alt")
        simple(NS_PDF, "pdf", "Keywords", keywords)
        simple(NS_XMP, "xmp", "ModifyDate", isoDate(changed))

        val out = ByteArrayOutputStream()
        TransformerFactory.newInstance().apply { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }.newTransformer().apply {
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        }.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }
}
