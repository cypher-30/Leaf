package leaf.pdf.jvm

import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDType3Font
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationPopup
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget

/** F072: the PDF/UA points a program can check on a tagged file (from the Matterhorn Protocol), beyond the basic checks. */
internal object MatterhornChecks {
    private val SHOW = setOf("Tj", "TJ", "'", "\"")
    private val PAINT = setOf("S", "s", "f", "F", "f*", "B", "B*", "b", "b*", "Do", "BI", "sh")

    /** Pages (1-based) where something is drawn outside both tagged content and decoration. */
    fun untaggedPages(d: PDDocument): List<Int> {
        val out = ArrayList<Int>()
        for (p in 0 until d.numberOfPages) {
            val stack = ArrayList<Boolean>() // true: tagged (MCID) or decoration
            var bad = false
            var last: Any? = null; var before: Any? = null
            for (t in runCatching { PDFStreamParser(d.getPage(p)).parse() }.getOrDefault(emptyList())) {
                if (t is Operator) {
                    when (t.name) {
                        "BMC" -> stack += (last as? COSName)?.name == "Artifact"
                        "BDC" -> stack += (before as? COSName)?.name == "Artifact" || ((last as? org.apache.pdfbox.cos.COSDictionary)?.containsKey(COSName.MCID) == true)
                        "EMC" -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                        else -> if ((t.name in SHOW || t.name in PAINT) && stack.none { it }) bad = true
                    }
                }
                before = last; last = t
                if (bad) break
            }
            if (bad) out += p + 1
        }
        return out
    }

    /** Fonts that draw letters (on the pages, and in the look of visible notes and fields) but are not embedded, or have no way back to letters. */
    fun badFonts(d: PDDocument): List<String> {
        val used = LinkedHashSet<PDFont>()
        for (p in 0 until d.numberOfPages) used += PageRecorder.of(d, p).fontsUsed
        // notes and fields: the font named by Tf before text is shown in their appearance
        for (page in d.pages) for (a in page.annotations) {
            if (a is PDAnnotationPopup || a.isHidden) continue
            val ap = a.normalAppearanceStream ?: continue
            val tokens = runCatching { PDFStreamParser(ap).parse() }.getOrDefault(emptyList())
            var current: COSName? = null
            for (i in tokens.indices) {
                val t = tokens[i]
                if (t is Operator && t.name == "Tf" && i >= 2) current = tokens[i - 2] as? COSName
                if (t is Operator && t.name in SHOW && current != null) {
                    val s = tokens.getOrNull(i - 1)
                    if ((s as? org.apache.pdfbox.cos.COSString)?.bytes?.isNotEmpty() == true || s is org.apache.pdfbox.cos.COSArray) { runCatching { ap.resources?.getFont(current) }.getOrNull()?.let { used += it } }
                }
            }
        }
        val bad = LinkedHashSet<String>()
        for (f in used) {
            if (f is PDType3Font) continue
            val name = f.name ?: "a font"
            if (!f.isEmbedded) bad += "$name (not embedded)"
            else if (f is PDType0Font && !f.cosObject.containsKey(COSName.TO_UNICODE)) bad += "$name (no letter map)"
        }
        return bad.toList()
    }

    fun run(d: PDDocument, tags: List<leaf.pdf.TagNode>, add: (String, String, Boolean, String, String?) -> Unit) {
        val untagged = untaggedPages(d)
        add("content", "Everything on the pages is tagged or marked as decoration", untagged.isEmpty(),
            if (untagged.isEmpty()) "Every word, picture and line is either in the reading structure or marked as decoration." else "Page${if (untagged.size == 1) "" else "s"} ${untagged.take(12).joinToString(", ")}${if (untagged.size > 12) " and more" else ""} ${if (untagged.size == 1) "has" else "have"} things a screen reader cannot place. Tagging the file again from scratch fixes this.", null)
        val fonts = badFonts(d)
        add("fonts", "Fonts are inside the file", fonts.isEmpty(),
            if (fonts.isEmpty()) "Every font is embedded, so the letters can be read out exactly." else "${fonts.take(5).joinToString(", ")}${if (fonts.size > 5) " and ${fonts.size - 5} more" else ""}. Leaf cannot embed fonts; make the PDF again with \"embed fonts\" switched on.", null)
        val tables = tags.filter { it.type == "Table" }
        val noHead = tables.firstOrNull { t -> tags.none { it.id.startsWith(t.id + ".") && it.type == "TH" } }
        add("tables", "Tables have header cells", noHead == null,
            if (tables.isEmpty()) "No tables are tagged. If the file has tables, mark them in the list of tags." else if (noHead == null) "Every table has header cells." else "A table has no header cells, so a screen reader cannot say what each column means. Mark it again with a header row.", noHead?.id)
        var untaggedNotes = 0; var noWords = 0
        for (p in d.pages) for (a in p.annotations) {
            if (a is PDAnnotationPopup || a.isHidden || a.subtype == "PrinterMark") continue
            if (a.structParent < 0 && !a.cosObject.containsKey(COSName.STRUCT_PARENT)) untaggedNotes++
            if (a !is PDAnnotationWidget && a.contents.isNullOrBlank()) noWords++
        }
        add("annots", "Links, fields and notes are tagged and described", untaggedNotes == 0 && noWords == 0,
            when {
                untaggedNotes == 0 && noWords == 0 -> "Every link, field and note is in the reading structure, with words a screen reader can say."
                untaggedNotes > 0 -> "$untaggedNotes link${if (untaggedNotes == 1) ", field or note is" else "s, fields or notes are"} not in the reading structure. Tagging the file again adds them."
                else -> "$noWords link${if (noWords == 1) " or note has" else "s or notes have"} no words for a screen reader to say."
            }, null)
    }
}
