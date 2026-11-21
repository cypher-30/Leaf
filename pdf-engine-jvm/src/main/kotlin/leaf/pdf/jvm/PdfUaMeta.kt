package leaf.pdf.jvm

import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.common.PDMetadata
import org.apache.pdfbox.pdmodel.interactive.viewerpreferences.PDViewerPreferences
import java.util.Calendar

/**
 * F072: the document-level parts of PDF/UA: a title (from the details, else the first heading, else the file's name), the window
 * showing that title, and XMP metadata with dc:title. The PDF/UA claim (pdfuaid:part 1) is written only by [claim], which Leaf
 * calls when its own checks pass. A PDF/A claim already in the metadata is kept.
 */
internal object PdfUaMeta {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun existing(d: PDDocument): String = runCatching { d.documentCatalog.metadata?.exportXMPMetadata()?.readBytes()?.toString(Charsets.UTF_8) }.getOrNull() ?: ""

    /** The title a screen reader will say first. */
    fun title(d: PDDocument, fallback: String?): String {
        val info = d.documentInformation
        info.title?.takeIf { it.isNotBlank() }?.let { return it }
        val t = (fallback?.takeIf { it.isNotBlank() } ?: "Untitled document").take(200)
        info.title = t
        return t
    }

    fun settle(d: PDDocument, fallbackTitle: String? = null, ua: Boolean? = null) {
        val cat = d.documentCatalog
        val vp = cat.viewerPreferences ?: PDViewerPreferences(COSDictionary()).also { cat.viewerPreferences = it }
        vp.setDisplayDocTitle(true)
        val old = existing(d)
        val title = title(d, fallbackTitle ?: firstHeading(d))
        val keepUa = ua ?: old.contains("pdfuaid:part")
        write(d, title, old, keepUa)
    }

    /** Writes the PDF/UA claim (or takes it away). */
    fun claim(d: PDDocument, on: Boolean) = settle(d, ua = on)

    fun claimed(d: PDDocument): Boolean = existing(d).let { Regex("pdfuaid:part(>|=\")\\s*1").containsMatchIn(it) }

    private fun firstHeading(d: PDDocument): String? {
        val root = d.documentCatalog.structureTreeRoot ?: return null
        var found: org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement? = null
        fun walk(o: Any?) {
            if (found != null) return
            if (o is org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement) {
                if (o.structureType.matches(Regex("H1?"))) { found = o; return }
                o.kids.forEach { walk(it) }
            }
        }
        root.kids.forEach { walk(it) }
        val e = found ?: return null
        return TagText.of(d, e).trim().take(200).ifBlank { null }
    }

    private fun write(d: PDDocument, title: String, old: String, ua: Boolean) {
        val info = d.documentInformation
        val pdfaPart = Regex("pdfaid:part(?:>|=\")\\s*(\\d)").find(old)?.groupValues?.get(1)
        val pdfaConf = Regex("pdfaid:conformance(?:>|=\")\\s*([ABUabu])").find(old)?.groupValues?.get(1)?.uppercase()
        fun date(c: Calendar?) = c?.let { java.time.ZonedDateTime.ofInstant(it.toInstant(), it.timeZone.toZoneId()).format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME) }
        val lang = d.documentCatalog.language?.takeIf { it.isNotBlank() } ?: "x-default"
        val sb = StringBuilder()
        sb.append("<?xpacket begin=\"﻿\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n")
        sb.append("<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n<dc:format>application/pdf</dc:format>\n")
        sb.append("<dc:title><rdf:Alt><rdf:li xml:lang=\"x-default\">${esc(title)}</rdf:li>${if (lang != "x-default") "<rdf:li xml:lang=\"${esc(lang)}\">${esc(title)}</rdf:li>" else ""}</rdf:Alt></dc:title>\n")
        info.author?.takeIf { it.isNotBlank() }?.let { sb.append("<dc:creator><rdf:Seq><rdf:li>${esc(it)}</rdf:li></rdf:Seq></dc:creator>\n") }
        info.subject?.takeIf { it.isNotBlank() }?.let { sb.append("<dc:description><rdf:Alt><rdf:li xml:lang=\"x-default\">${esc(it)}</rdf:li></rdf:Alt></dc:description>\n") }
        sb.append("</rdf:Description>\n")
        sb.append("<rdf:Description rdf:about=\"\" xmlns:pdf=\"http://ns.adobe.com/pdf/1.3/\">\n")
        info.producer?.takeIf { it.isNotBlank() }?.let { sb.append("<pdf:Producer>${esc(it)}</pdf:Producer>\n") }
        info.keywords?.takeIf { it.isNotBlank() }?.let { sb.append("<pdf:Keywords>${esc(it)}</pdf:Keywords>\n") }
        sb.append("</rdf:Description>\n")
        sb.append("<rdf:Description rdf:about=\"\" xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\">\n")
        date(info.creationDate)?.let { sb.append("<xmp:CreateDate>$it</xmp:CreateDate>\n") }
        date(info.modificationDate)?.let { sb.append("<xmp:ModifyDate>$it</xmp:ModifyDate>\n") }
        info.creator?.takeIf { it.isNotBlank() }?.let { sb.append("<xmp:CreatorTool>${esc(it)}</xmp:CreatorTool>\n") }
        sb.append("</rdf:Description>\n")
        if (pdfaPart != null) sb.append("<rdf:Description rdf:about=\"\" xmlns:pdfaid=\"http://www.aiim.org/pdfa/ns/id/\">\n<pdfaid:part>$pdfaPart</pdfaid:part>\n${if (pdfaConf != null) "<pdfaid:conformance>$pdfaConf</pdfaid:conformance>\n" else ""}</rdf:Description>\n")
        if (ua) sb.append("<rdf:Description rdf:about=\"\" xmlns:pdfuaid=\"http://www.aiim.org/pdfua/ns/id/\">\n<pdfuaid:part>1</pdfuaid:part>\n</rdf:Description>\n")
        sb.append("</rdf:RDF>\n</x:xmpmeta>\n<?xpacket end=\"w\"?>")
        val m = PDMetadata(d)
        m.importXMPMetadata(sb.toString().toByteArray(Charsets.UTF_8))
        d.documentCatalog.metadata = m
    }
}
