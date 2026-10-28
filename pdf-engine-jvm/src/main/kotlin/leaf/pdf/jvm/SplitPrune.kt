package leaf.pdf.jvm

import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary
import org.apache.pdfbox.pdmodel.PDDestinationNameTreeNode
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Keeps only some pages of a document and lets go of everything that would still hold the others: a page that is removed but still pointed at by a
 * link, a named destination, a form field, the tag tree or the first-view action stays in the saved file with all its pictures. Used by Split (and by the
 * size measuring that decides where Split cuts), so the size measured is the size written.
 */
internal object PdfSplitPrune {
    private val KIDS = COSName.KIDS
    private val SUBTYPE = COSName.SUBTYPE
    private val WIDGET = COSName.getPDFName("Widget")
    private val CO = COSName.getPDFName("CO")
    private val DESTS = COSName.DESTS
    private val STRUCT_TREE = COSName.getPDFName("StructTreeRoot")
    private val THREADS = COSName.getPDFName("Threads")
    private val BEAD = COSName.getPDFName("B")

    private fun identitySet(): MutableSet<Any> = Collections.newSetFromMap(IdentityHashMap())

    /** Removes every page not in [keep] (zero-based) and everything that points at the removed pages. */
    fun keepOnly(d: PDDocument, keep: Set<Int>) {
        val keptPages = identitySet(); val keptWidgets = identitySet()
        val kept = (0 until d.numberOfPages).filter { it in keep }
        for (i in kept) keptPages += d.getPage(i).cosObject

        // links on the kept pages that go to a page that is going away are taken off (a contents page is the usual case)
        for (i in kept) {
            val page = d.getPage(i)
            val annots = page.annotations
            val live = annots.filter { a ->
                if (a is PDAnnotationLink) {
                    val target = try { targetPage(d, a.destination ?: (a.action as? PDActionGoTo)?.destination) } catch (_: Exception) { null }
                    target == null || target in keptPages
                } else true
            }
            if (live.size != annots.size) page.annotations = live
            for (a in page.annotations) if (a.subtype == "Widget") keptWidgets += a.cosObject
            page.cosObject.removeItem(BEAD) // article threads link pages to each other
        }

        val catalog = d.documentCatalog
        try { if (openActionTarget(d)?.let { it !in keptPages } == true) catalog.cosObject.removeItem(COSName.OPEN_ACTION) } catch (_: Exception) { catalog.cosObject.removeItem(COSName.OPEN_ACTION) }
        pruneNamedDestinations(d, keptPages)

        pruneForm(d, keptWidgets)

        for (p in d.numberOfPages - 1 downTo 0) if (p !in keep) d.removePage(p)
        catalog.documentOutline = null // bookmarks of the whole file would point at pages that are not here
        catalog.cosObject.removeItem(STRUCT_TREE) // the tag tree reaches every page; the pieces are saved without tags
        catalog.cosObject.removeItem(THREADS)
    }

    private fun targetPage(d: PDDocument, dest: PDDestination?): COSBase? {
        val explicit = when (dest) {
            is PDPageDestination -> dest
            is PDNamedDestination -> d.documentCatalog.findNamedDestinationPage(dest) ?: return null
            else -> return null
        }
        return (explicit.cosObject as? COSArray)?.getObject(0)
    }

    private fun openActionTarget(d: PDDocument): COSBase? = when (val oa = d.documentCatalog.openAction) {
        is PDPageDestination, is PDNamedDestination -> targetPage(d, oa as PDDestination)
        is PDActionGoTo -> targetPage(d, oa.destination)
        else -> null
    }

    private fun pruneNamedDestinations(d: PDDocument, keptPages: Set<Any>) {
        val catalog = d.documentCatalog
        // the old style list of destinations
        (catalog.cosObject.getDictionaryObject(DESTS) as? COSDictionary)?.let { dests ->
            for (key in dests.keySet().toList()) {
                val v = dests.getDictionaryObject(key)
                val arr = (v as? COSArray) ?: (v as? COSDictionary)?.getDictionaryObject(COSName.D) as? COSArray
                val page = arr?.getObject(0)
                if (page is COSDictionary && page !in keptPages) dests.removeItem(key)
            }
        }
        // the name tree of destinations: rebuilt with only the entries that go to kept pages
        val names: PDDocumentNameDictionary = catalog.names ?: return
        val tree = names.dests ?: return
        try {
            val keep = java.util.TreeMap<String, PDPageDestination>()
            fun walk(n: PDDestinationNameTreeNode) {
                n.names?.forEach { (k, v) -> if (v != null && ((v.cosObject as? COSArray)?.getObject(0)).let { it == null || it in keptPages }) keep[k] = v }
                n.kids?.forEach { walk(it as PDDestinationNameTreeNode) }
            }
            walk(tree)
            if (keep.isEmpty()) names.dests = null
            else names.dests = PDDestinationNameTreeNode().also { it.names = keep }
        } catch (_: Exception) { names.dests = null }
    }

    /** Takes out form fields with no widget on a kept page (and what lists them). Fields that have no widget at all are kept: they have no page. */
    private fun pruneForm(d: PDDocument, keptWidgets: Set<Any>) {
        val form = d.documentCatalog.acroForm ?: return
        val gone = identitySet()
        fun keepField(f: COSDictionary): Boolean {
            val kids = f.getDictionaryObject(KIDS) as? COSArray
            val ok = if (kids == null) f.getNameAsString(SUBTYPE) != "Widget" || f in keptWidgets
            else {
                val remaining = COSArray()
                for (i in 0 until kids.size()) { val k = kids.getObject(i) as? COSDictionary ?: continue; if (keepField(k)) remaining.add(kids.get(i)) }
                if (remaining.size() > 0 && remaining.size() != kids.size()) f.setItem(KIDS, remaining)
                remaining.size() > 0
            }
            if (!ok) gone += f
            return ok
        }
        val roots = form.cosObject.getDictionaryObject(COSName.FIELDS) as? COSArray ?: return
        val remaining = COSArray()
        for (i in 0 until roots.size()) { val f = roots.getObject(i) as? COSDictionary ?: continue; if (keepField(f)) remaining.add(roots.get(i)) }
        form.cosObject.setItem(COSName.FIELDS, remaining)
        // the calculation order lists fields; one left in it would keep the field, its widget and so its page
        (form.cosObject.getDictionaryObject(CO) as? COSArray)?.let { co ->
            val live = COSArray()
            for (i in 0 until co.size()) { val f = co.getObject(i); if (f !in gone) live.add(co.get(i)) }
            form.cosObject.setItem(CO, live)
        }
    }
}
