package leaf.pdf.jvm

import leaf.pdf.AttachmentInfo
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment
import org.apache.pdfbox.pdmodel.common.filespecification.PDFileSpecification
import java.util.Calendar

/** Files carried inside a PDF (F016): the document's "embedded files" list and file-attachment notes on pages. */
internal object PdfAttachments {
    private fun fileName(spec: PDComplexFileSpecification) = spec.fileUnicode ?: spec.file ?: "attachment"

    private fun specs(d: PDDocument): List<Pair<String, PDComplexFileSpecification>> {
        val out = ArrayList<Pair<String, PDComplexFileSpecification>>()
        val tree = d.documentCatalog.names?.embeddedFiles
        fun walk(n: org.apache.pdfbox.pdmodel.common.PDNameTreeNode<PDComplexFileSpecification>?) {
            if (n == null) return
            n.names?.forEach { (k, v) -> out += k to v }
            n.kids?.forEach { walk(it) }
        }
        walk(tree)
        for (p in d.pages) for (a in p.annotations) if (a is PDAnnotationFileAttachment) (a.file as? PDComplexFileSpecification)?.let { out += fileName(it) to it }
        return out
    }

    fun list(d: PDDocument): List<AttachmentInfo> = specs(d).mapNotNull { (key, spec) ->
        val ef = spec.embeddedFileUnicode ?: spec.embeddedFile ?: return@mapNotNull null
        AttachmentInfo(key, fileName(spec), ef.length.takeIf { it >= 0 } ?: runCatching { ef.toByteArray().size }.getOrDefault(0), spec.fileDescription ?: "")
    }

    fun bytes(d: PDDocument, key: String): ByteArray {
        val spec = specs(d).firstOrNull { it.first == key }?.second ?: throw IllegalArgumentException("That attached file is no longer in the PDF.")
        val ef = spec.embeddedFileUnicode ?: spec.embeddedFile ?: throw IllegalArgumentException("That attached file has no contents.")
        return ef.toByteArray()
    }

    fun add(d: PDDocument, name: String, data: ByteArray, description: String) {
        require(name.isNotBlank()) { "The file has no name." }
        val names = d.documentCatalog.names ?: PDDocumentNameDictionary(d.documentCatalog).also { d.documentCatalog.names = it }
        val tree = names.embeddedFiles ?: PDEmbeddedFilesNameTreeNode().also { names.embeddedFiles = it }
        val existing = HashMap<String, PDComplexFileSpecification>(); tree.names?.let { existing.putAll(it) }
        var key = name; var n = 2
        while (key in existing) { key = name.substringBeforeLast('.', name).let { b -> val ext = name.substringAfterLast('.', ""); if (ext.isEmpty()) "$b ($n)" else "$b ($n).$ext" }; n++ }
        val ef = PDEmbeddedFile(d, data.inputStream())
        ef.size = data.size; ef.creationDate = Calendar.getInstance()
        val spec = PDComplexFileSpecification(); spec.file = key; spec.fileUnicode = key; spec.embeddedFile = ef; spec.embeddedFileUnicode = ef
        if (description.isNotBlank()) spec.fileDescription = description
        existing[key] = spec; tree.names = existing
    }

    fun remove(d: PDDocument, key: String) {
        val tree = d.documentCatalog.names?.embeddedFiles
        var done = false
        fun walk(n: org.apache.pdfbox.pdmodel.common.PDNameTreeNode<PDComplexFileSpecification>?) {
            if (n == null || done) return
            val m = n.names
            if (m != null && key in m) { val c = HashMap(m); c.remove(key); n.names = c; done = true; return }
            n.kids?.forEach { walk(it) }
        }
        walk(tree)
        if (!done) for (p in d.pages) { val an = p.annotations; val hit = an.firstOrNull { it is PDAnnotationFileAttachment && ((it.file as? PDComplexFileSpecification)?.let(::fileName) == key) }; if (hit != null) { an.remove(hit); p.annotations = an; done = true; break } }
        require(done) { "That attached file is no longer in the PDF." }
    }
}
