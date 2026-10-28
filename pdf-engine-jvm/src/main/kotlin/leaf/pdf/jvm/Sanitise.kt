package leaf.pdf.jvm

import leaf.pdf.SanitiseItem
import leaf.pdf.SanitiseItem.*
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSStream
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.pdfwriter.ContentStreamWriter
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDDocumentInformation
import org.apache.pdfbox.pdmodel.common.PDStream
import java.util.Collections
import java.util.EnumMap
import java.util.IdentityHashMap

/**
 * Finds and removes hidden details (see [SanitiseItem]) with PDFBox. One [Run] either only counts ([apply] false) or also removes what is in [items].
 * Nothing here may change how a page looks: hidden layers are cut out of the page drawing only where the cut is clean, and a layer is dropped from the
 * file only when no place that uses it was left behind.
 */
internal object PdfSanitise {
    private fun n(s: String) = COSName.getPDFName(s)
    private val OC = n("OC"); private val A = n("A"); private val AA = n("AA"); private val S = n("S"); private val NEXT = n("Next")
    private val SUBTYPE = n("Subtype"); private val RESOURCES = n("Resources"); private val XOBJECT = n("XObject"); private val PROPERTIES = n("Properties")
    private val ANNOTS = n("Annots"); private val METADATA = n("Metadata"); private val OCPROPS = n("OCProperties"); private val NAMES = n("Names"); private val KIDS = n("Kids")

    class Outcome(val found: Map<SanitiseItem, Int>, val removed: Map<SanitiseItem, Int>, val notRemoved: Int)

    private fun identitySet(): MutableSet<COSBase> = Collections.newSetFromMap(IdentityHashMap())

    class Run(private val d: PDDocument, private val items: Set<SanitiseItem>, private val apply: Boolean) {
        private val found = EnumMap<SanitiseItem, Int>(SanitiseItem::class.java)
        private val removed = EnumMap<SanitiseItem, Int>(SanitiseItem::class.java)
        private var notRemoved = 0
        private val catalog = d.documentCatalog.cosObject
        private fun want(i: SanitiseItem) = apply && i in items
        /** Counts [count] things of kind [i] that are present, and as removed when [i] was chosen (callers remove them when [want]). */
        private fun hit(i: SanitiseItem, count: Int = 1) {
            found.merge(i, count, Int::plus)
            if (want(i)) removed.merge(i, count, Int::plus)
        }

        fun go(): Outcome {
            details(); catalogScripts(); outlines(); pages(); layers()
            return Outcome(found, removed, notRemoved)
        }

        // ---- Details ----
        private fun details() {
            val info = d.documentInformation.cosObject
            val has = info.keySet().size + (if (catalog.getDictionaryObject(METADATA) != null) 1 else 0)
            if (has > 0) hit(Details, has)
            if (want(Details)) { d.documentInformation = PDDocumentInformation(); catalog.removeItem(METADATA) }
        }

        // ---- Actions ----
        /** Scripts if the action (or one that follows it) is JavaScript, Launch for the ones that open files or send data, else null. */
        private fun kindOf(action: COSBase?, depth: Int = 0): SanitiseItem? {
            if (depth > 20) return null
            if (action is COSArray) { var r: SanitiseItem? = null; for (i in 0 until action.size()) { val k = kindOf(action.getObject(i), depth + 1); if (k == Scripts) return k; if (k != null) r = k }; return r }
            val a = action as? COSDictionary ?: return null
            var result: SanitiseItem? = null
            when (a.getNameAsString(S)) { "JavaScript" -> return Scripts; "Launch", "GoToR", "ImportData", "SubmitForm" -> result = Launch }
            val next = kindOf(a.getDictionaryObject(NEXT), depth + 1)
            return if (next == Scripts) Scripts else result ?: next
        }

        private fun action(holder: COSDictionary, key: COSName, scriptItem: SanitiseItem) {
            val kind = kindOf(holder.getDictionaryObject(key)) ?: return
            val item = if (kind == Scripts) scriptItem else Launch
            hit(item); if (want(item)) holder.removeItem(key)
        }

        private fun additional(holder: COSDictionary, scriptItem: SanitiseItem) {
            val aa = holder.getDictionaryObject(AA) as? COSDictionary ?: return
            for (k in aa.keySet().toList()) action(aa, k, scriptItem)
            if (aa.keySet().isEmpty() && apply) holder.removeItem(AA)
        }

        private fun nameTreeCount(node: COSDictionary?, depth: Int = 0): Int {
            if (node == null || depth > 30) return 0
            var c = (node.getDictionaryObject(NAMES) as? COSArray)?.size()?.div(2) ?: 0
            (node.getDictionaryObject(KIDS) as? COSArray)?.let { for (i in 0 until it.size()) c += nameTreeCount(it.getObject(i) as? COSDictionary, depth + 1) }
            return c
        }

        private fun catalogScripts() {
            action(catalog, n("OpenAction"), Scripts)
            additional(catalog, Scripts)
            val names = catalog.getDictionaryObject(NAMES) as? COSDictionary
            if (names != null) {
                val js = nameTreeCount(names.getDictionaryObject(n("JavaScript")) as? COSDictionary)
                if (js > 0) { hit(Scripts, js); if (want(Scripts)) names.removeItem(n("JavaScript")) }
                val files = nameTreeCount(names.getDictionaryObject(n("EmbeddedFiles")) as? COSDictionary)
                if (files > 0) { hit(Attachments, files); if (want(Attachments)) names.removeItem(n("EmbeddedFiles")) }
            }
            (catalog.getDictionaryObject(n("AF")) as? COSArray)?.let { if (it.size() > 0) { hit(Attachments, it.size()); if (want(Attachments)) catalog.removeItem(n("AF")) } }
            catalog.getDictionaryObject(n("PieceInfo"))?.let { hit(Leftovers); if (want(Leftovers)) catalog.removeItem(n("PieceInfo")) }
            // fields that have no place on any page
            d.documentCatalog.acroForm?.fieldTree?.forEach { f -> val fd = f.cosObject; if (seen.add(fd)) { action(fd, A, FieldScripts); additional(fd, FieldScripts) } }
        }

        private val seen = identitySet()

        private fun outlines() {
            val root = catalog.getDictionaryObject(n("Outlines")) as? COSDictionary ?: return
            val visited = identitySet()
            fun walk(first: COSBase?) {
                var item = first as? COSDictionary
                while (item != null && visited.add(item)) {
                    action(item, A, Scripts)
                    walk(item.getDictionaryObject(n("First")))
                    item = item.getDictionaryObject(NEXT) as? COSDictionary
                }
            }
            walk(root.getDictionaryObject(n("First")))
        }

        // ---- Pages and notes ----
        private fun pages() {
            val layers = layerState
            for (page in d.pages) {
                val pd = page.cosObject
                additional(pd, Scripts)
                if (pd.getDictionaryObject(n("Thumb")) != null) { hit(Leftovers); if (want(Leftovers)) pd.removeItem(n("Thumb")) }
                if (pd.getDictionaryObject(n("PieceInfo")) != null) { hit(Leftovers); if (want(Leftovers)) pd.removeItem(n("PieceInfo")) }
                if (pd.getDictionaryObject(METADATA) != null) { hit(Details); if (want(Details)) pd.removeItem(METADATA) }
                annotations(pd, layers)
                if (layers != null && want(HiddenLayers)) layers.page(page)
            }
        }

        private fun annotations(pd: COSDictionary, layers: Layers?) {
            val arr = pd.getDictionaryObject(ANNOTS) as? COSArray ?: return
            val keep = COSArray(); var changed = false
            for (i in 0 until arr.size()) {
                val a = arr.getObject(i) as? COSDictionary
                if (a == null) { keep.add(arr.get(i)); continue }
                val type = a.getNameAsString(SUBTYPE)
                var drop = false
                if (type == "Widget") { if (seen.add(a)) { action(a, A, FieldScripts); additional(a, FieldScripts) } }
                else { action(a, A, Scripts); additional(a, Scripts) }
                when (type) {
                    "FileAttachment" -> { hit(Attachments); if (want(Attachments)) drop = true }
                    "Link", "Widget", "Popup" -> {}
                    else -> { hit(Notes); if (want(Notes)) drop = true }
                }
                if (type == "Popup" && want(Notes)) drop = true
                val oc = a.getDictionaryObject(OC) as? COSDictionary
                if (oc != null && layers != null && layers.hidden(oc)) {
                    if (type == "Widget") layers.failed++ else if (want(HiddenLayers)) { drop = true; layers.removedThings++ }
                }
                if (drop) changed = true else keep.add(arr.get(i))
                if (!drop && layers != null && want(HiddenLayers)) layers.appearance(a)
            }
            if (changed) pd.setItem(ANNOTS, keep)
        }

        // ---- Hidden layers ----
        private val layerState: Layers? by lazy { Layers.of(catalog, this) }
        private fun layers() {
            val l = layerState ?: return
            if (l.off.isNotEmpty()) found[HiddenLayers] = l.off.size
            if (want(HiddenLayers)) { removed.remove(HiddenLayers); l.finish() }
        }

        /** The layers (optional content groups) of the file that are switched off, and the work of cutting them out. */
        class Layers(private val catalog: COSDictionary, private val run: Run, val off: Set<COSBase>, private val props: COSDictionary) {
            var failed = 0; var removedThings = 0
            private val stillUsed = identitySet()
            private val neutralised = ArrayList<COSStream>()
            private val propertyDicts = ArrayList<COSDictionary>()
            private val visitedStreams = identitySet()
            private val visitedResources = identitySet()
            private val d get() = run.d

            /** True when [oc] (a group, or a membership dictionary) is hidden. A visible membership dictionary that lists hidden groups keeps them in use. */
            fun hidden(oc: COSDictionary): Boolean {
                if (oc in off) return true
                if (oc.getNameAsString(COSName.TYPE) != "OCMD") return false
                if (oc.getDictionaryObject(n("VE")) != null) { stillUsed += groupsOf(oc); return false } // expressions are not evaluated: left alone
                val groups = groupsOf(oc)
                if (groups.isEmpty()) return false
                val isOff = groups.map { it in off }
                val hide = when (oc.getNameAsString(n("P")) ?: "AnyOn") {
                    "AllOn" -> isOff.any { it }
                    "AnyOff" -> isOff.none { it }
                    "AllOff" -> isOff.any { !it }
                    else -> isOff.all { it }
                }
                if (!hide) stillUsed += groups
                return hide
            }

            private fun groupsOf(ocmd: COSDictionary): List<COSDictionary> {
                val g = ocmd.getDictionaryObject(n("OCGs"))
                return when (g) {
                    is COSDictionary -> listOf(g)
                    is COSArray -> (0 until g.size()).mapNotNull { g.getObject(it) as? COSDictionary }
                    else -> emptyList()
                }
            }

            fun page(page: org.apache.pdfbox.pdmodel.PDPage) {
                val res = page.resources.cosObject
                if (page.hasContents()) {
                    val bytes = page.contents.use { it.readBytes() }
                    strip(bytes, res)?.let { tokens ->
                        val ns = PDStream(d)
                        ns.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
                        page.setContents(ns)
                    }
                }
                resources(res)
            }

            /** The pictures a note is drawn with. */
            fun appearance(annot: COSDictionary) {
                val ap = annot.getDictionaryObject(n("AP")) as? COSDictionary ?: return
                for (k in ap.keySet().toList()) when (val v = ap.getDictionaryObject(k)) {
                    is COSStream -> form(v, null)
                    is COSDictionary -> for (k2 in v.keySet().toList()) (v.getDictionaryObject(k2) as? COSStream)?.let { form(it, null) }
                }
            }

            /** The drawing instructions with every hidden marked-content block cut out, or null when nothing was cut. */
            private fun strip(bytes: ByteArray, res: COSDictionary?): List<Any>? {
                val tokens = PDFStreamParser(bytes).parse()
                val properties = res?.getDictionaryObject(PROPERTIES) as? COSDictionary
                val drop = BooleanArray(tokens.size)
                var changed = false
                var i = 0
                while (i < tokens.size) {
                    val t = tokens[i]
                    if (t is Operator && t.name == "BDC" && i >= 2 && tokens[i - 2] == OC) {
                        val prop = tokens[i - 1]
                        val dict = when (prop) { is COSName -> properties?.getDictionaryObject(prop) as? COSDictionary; else -> null }
                        if (dict != null && hidden(dict)) {
                            var depth = 0; var j = i + 1; var q = 0; var bt = 0
                            while (j < tokens.size) {
                                val o = tokens[j]
                                if (o is Operator) when (o.name) {
                                    "BMC", "BDC" -> depth++
                                    "EMC" -> { if (depth == 0) break; depth-- }
                                    "q" -> q++; "Q" -> q--; "BT" -> bt++; "ET" -> bt--
                                }
                                j++
                            }
                            if (j < tokens.size && q == 0 && bt == 0) {
                                for (k in i - 2..j) drop[k] = true
                                changed = true; removedThings++
                                i = j + 1; continue
                            }
                            failed++
                        }
                    }
                    i++
                }
                return if (changed) tokens.filterIndexed { k, _ -> !drop[k] } else null
            }

            private fun form(s: COSStream, parent: COSDictionary?) {
                if (!visitedStreams.add(s)) return
                val res = (s.getDictionaryObject(RESOURCES) as? COSDictionary) ?: parent
                strip(s.createInputStream().use { it.readBytes() }, res)?.let { tokens ->
                    s.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
                }
                resources(res)
            }

            private fun resources(res: COSDictionary?) {
                if (res == null || !visitedResources.add(res)) return
                (res.getDictionaryObject(PROPERTIES) as? COSDictionary)?.let { propertyDicts += it }
                (res.getDictionaryObject(XOBJECT) as? COSDictionary)?.let { xo ->
                    for (k in xo.keySet().toList()) {
                        val s = xo.getDictionaryObject(k) as? COSStream ?: continue
                        val oc = s.getDictionaryObject(OC) as? COSDictionary
                        if (oc != null && hidden(oc)) { neutralise(s); continue }
                        if (s.getNameAsString(SUBTYPE) == "Form") form(s, res)
                    }
                }
                (res.getDictionaryObject(n("Pattern")) as? COSDictionary)?.let { pd ->
                    for (k in pd.keySet().toList()) { val s = pd.getDictionaryObject(k) as? COSStream ?: continue; if (s.getInt(n("PatternType")) == 1) form(s, res) }
                }
                (res.getDictionaryObject(n("Font")) as? COSDictionary)?.let { fd ->
                    for (k in fd.keySet().toList()) if ((fd.getDictionaryObject(k) as? COSDictionary)?.getNameAsString(SUBTYPE) == "Type3") failed++ // glyph drawings are not searched
                }
            }

            /** A hidden picture or form keeps its place but loses its content, so the hidden material is really gone. */
            private fun neutralise(s: COSStream) {
                if (!visitedStreams.add(s)) return
                if (s.getNameAsString(SUBTYPE) == "Image") {
                    for (k in listOf("Filter", "DecodeParms", "SMask", "Mask", "Decode", "Intent", "Alternates", "OPI", "ImageMask", "Metadata")) s.removeItem(n(k))
                    s.setInt(COSName.WIDTH, 1); s.setInt(COSName.HEIGHT, 1); s.setInt(n("BitsPerComponent"), 8); s.setItem(n("ColorSpace"), n("DeviceGray"))
                    s.createOutputStream().use { it.write(0xFF) }
                } else {
                    s.removeItem(RESOURCES)
                    s.createOutputStream(COSName.FLATE_DECODE).close()
                }
                neutralised += s; removedThings++
            }

            /** Drops the hidden layers from the file when nothing that uses them was left behind. */
            fun finish() {
                if (failed > 0) { run.notRemoved += failed; return }
                val drop = off.filter { it !in stillUsed }
                if (stillUsed.isNotEmpty()) run.notRemoved += off.count { it in stillUsed }
                if (drop.isEmpty()) return
                val gone = identitySet().also { it.addAll(drop) }
                fun filter(arr: COSArray?) {
                    if (arr == null) return
                    for (i in arr.size() - 1 downTo 0) { val e = arr.getObject(i); if (e in gone) arr.remove(i) else if (e is COSArray) filter(e) }
                }
                filter(props.getDictionaryObject(n("OCGs")) as? COSArray)
                (props.getDictionaryObject(n("D")) as? COSDictionary)?.let { cfg ->
                    for (k in listOf("OFF", "ON", "Locked", "Order", "RBGroups")) filter(cfg.getDictionaryObject(n(k)) as? COSArray)
                    (cfg.getDictionaryObject(n("AS")) as? COSArray)?.let { arr -> for (i in 0 until arr.size()) filter((arr.getObject(i) as? COSDictionary)?.getDictionaryObject(n("OCGs")) as? COSArray) }
                }
                // Property entries that point at a dropped layer are unused now: anything still drawn with a layer would have kept it in [stillUsed].
                for (p in propertyDicts) for (k in p.keySet().toList()) {
                    val v = p.getDictionaryObject(k)
                    if (v in gone || (v is COSDictionary && v.getNameAsString(COSName.TYPE) == "OCMD" && groupsOf(v).any { it in gone })) p.removeItem(k)
                }
                for (s in neutralised) s.removeItem(OC)
                if ((props.getDictionaryObject(n("OCGs")) as? COSArray)?.size() == 0) catalog.removeItem(OCPROPS)
                run.removed[HiddenLayers] = drop.size
            }

            companion object {
                /** The layers of this file, or null when it has none. */
                fun of(catalog: COSDictionary, run: Run): Layers? {
                    val props = catalog.getDictionaryObject(OCPROPS) as? COSDictionary ?: return null
                    val all = (props.getDictionaryObject(n("OCGs")) as? COSArray)?.let { a -> (0 until a.size()).mapNotNull { a.getObject(it) as? COSDictionary } }.orEmpty()
                    val cfg = props.getDictionaryObject(n("D")) as? COSDictionary
                    fun list(key: String) = (cfg?.getDictionaryObject(n(key)) as? COSArray)?.let { a -> (0 until a.size()).mapNotNull { a.getObject(it) as? COSDictionary } }.orEmpty()
                    val off = identitySet()
                    if (cfg?.getNameAsString(n("BaseState")) == "OFF") { off.addAll(all); list("ON").forEach { off.remove(it) } } else off.addAll(list("OFF"))
                    off.retainAll(identitySet().also { it.addAll(all) })
                    return Layers(catalog, run, off, props)
                }
            }
        }
    }
}
