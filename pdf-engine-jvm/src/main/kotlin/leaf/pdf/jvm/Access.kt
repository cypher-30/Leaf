package leaf.pdf.jvm

import leaf.pdf.AccessCheck
import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.interactive.form.PDField
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.text.PDFTextStripper

/**
 * Checks a PDF against the basics of accessibility for people who use screen readers (F072): tagged structure, language, title, real text,
 * pictures described, form fields named, reading order, bookmarks and permissions; on tagged files also the machine-checkable PDF/UA
 * (Matterhorn) points: every part tagged or marked as decoration, fonts embedded, heading order, table headers, notes and links tagged.
 * It cannot judge whether the reading order or the descriptions make sense. The PDF/UA claim is offered only when every check passes.
 */
internal object PdfAccess {
    private val TABS = COSName.getPDFName("Tabs")
    private fun structRoot(d: PDDocument) = d.documentCatalog.structureTreeRoot
    private fun tagged(d: PDDocument) = d.documentCatalog.markInfo?.isMarked == true && structRoot(d) != null

    /** Every structure element (type, alt text) under the root, depth first. */
    private fun elements(d: PDDocument): List<Pair<String, String?>> {
        val out = ArrayList<Pair<String, String?>>()
        fun walk(o: Any?, depth: Int) {
            if (depth > 60 || out.size > 200_000) return
            when (o) {
                is org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement -> { out += (o.structureType ?: "") to o.alternateDescription; o.kids?.forEach { walk(it, depth + 1) } }
                is org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureTreeRoot -> o.kids?.forEach { walk(it, depth + 1) }
                else -> {}
            }
        }
        structRoot(d)?.let { walk(it, 0) }
        return out
    }

    fun check(d: PDDocument): List<AccessCheck> {
        val out = ArrayList<AccessCheck>()
        fun add(id: String, title: String, status: AccessStatus, detail: String, fix: AccessFix? = null, tag: String? = null) { out += AccessCheck(id, title, status, detail, fix, tag) }
        val tags = if (tagged(d)) TagEditor.list(d) else emptyList()
        val pages = d.numberOfPages

        // 1. tagged
        val isTagged = tagged(d)
        add("tagged", "The file has a reading structure (tags)", if (isTagged) AccessStatus.Pass else AccessStatus.Fail,
            if (isTagged) "The file is marked as tagged, so a screen reader can follow headings, lists and tables." else "The file has no tags, so a screen reader has to guess the order of the page. Press \"Tag this file\" and Leaf adds them; then look through the list of tags.")

        // 2. language
        val lang = d.documentCatalog.language
        if (lang.isNullOrBlank()) add("lang", "The language is set", AccessStatus.Fail, "No language is set, so a screen reader may read it in the wrong accent.", AccessFix.Language)
        else add("lang", "The language is set", AccessStatus.Pass, "The language is \"$lang\".")

        // 3. title
        val title = d.documentInformation?.title
        if (title.isNullOrBlank()) add("title", "The file has a title", AccessStatus.Fail, "There is no title. Screen readers read the title first; without it they read the file name. Set it in Document details.")
        else add("title", "The file has a title", AccessStatus.Pass, "The title is \"$title\".")
        val show = d.documentCatalog.viewerPreferences?.displayDocTitle() == true
        add("titlebar", "The window shows the title, not the file name", if (show) AccessStatus.Pass else AccessStatus.Warn,
            if (show) "The file asks readers to show its title." else "The file does not ask readers to show its title in the window's title bar.", if (show) null else AccessFix.TitleBar)

        // 4. real text
        var noText = 0
        val stripper = PDFTextStripper()
        for (i in 1..pages) { stripper.startPage = i; stripper.endPage = i; if (stripper.getText(d).isBlank()) noText++ }
        add("text", "The pages have real text", if (noText == 0) AccessStatus.Pass else if (noText == pages) AccessStatus.Fail else AccessStatus.Warn,
            if (noText == 0) "Every page has text a screen reader can read." else "$noText of $pages page${if (pages == 1) "" else "s"} ${if (noText == 1) "has" else "have"} no text (a scan or a picture). Use Make scans searchable (OCR) first.")

        // 5. pictures described
        val els = elements(d)
        var pictures = 0
        for (p in d.pages) { val res = p.resources ?: continue; for (n in res.xObjectNames) if (res.isImageXObject(n)) pictures++ }
        if (!isTagged) add("alt", "Pictures have descriptions", if (pictures == 0) AccessStatus.Pass else AccessStatus.Warn,
            if (pictures == 0) "There are no pictures." else "There are $pictures picture${if (pictures == 1) "" else "s"}, but without tags Leaf cannot tell whether they are described.")
        else {
            val figs = els.filter { it.first == "Figure" }; val missing = figs.count { it.second.isNullOrBlank() }
            add("alt", "Pictures have descriptions", if (missing == 0) AccessStatus.Pass else AccessStatus.Fail,
                if (figs.isEmpty()) "No figures are tagged." else if (missing == 0) "All ${figs.size} figure${if (figs.size == 1) "" else "s"} have a description." else "$missing of ${figs.size} figure${if (figs.size == 1) " has" else "s have"} no description. Choose the picture in the list of tags and write what it shows.",
                tag = tags.firstOrNull { it.type == "Figure" && it.alt.isNullOrBlank() }?.id)
        }

        // 6. headings (tagged only): marked, and in order (the first is level 1, no level skipped)
        if (isTagged) {
            val heads = els.count { it.first.matches(Regex("H[1-6]?")) }
            add("headings", "Headings are marked", if (heads > 0) AccessStatus.Pass else if (pages > 3) AccessStatus.Warn else AccessStatus.Pass,
                if (heads > 0) "$heads heading${if (heads == 1) "" else "s"} found in the structure." else "No headings are marked, which makes a long file hard to move through.")
            var prev = 0; var bad: leaf.pdf.TagNode? = null
            for (t in tags) { val lv = t.type.removePrefix("H").toIntOrNull()?.takeIf { t.type.matches(Regex("H[1-6]")) } ?: continue; if (lv > prev + 1) { bad = t; break }; prev = lv }
            add("headingorder", "Headings go in order", if (bad == null) AccessStatus.Pass else AccessStatus.Fail,
                if (bad == null) "No heading level is skipped." else "\"${bad.text.take(60)}\" is ${leaf.pdf.tagLabel(bad.type).lowercase()} but comes ${if (prev == 0) "first" else "after a level $prev heading"}. Change it so no level is skipped.", tag = bad?.id)
            MatterhornChecks.run(d, tags) { id, title, ok, detail, tag -> add(id, title, if (ok) AccessStatus.Pass else AccessStatus.Fail, detail, tag = tag) }
        }

        // 7. bookmarks on long files
        val marks = d.documentCatalog.documentOutline?.hasChildren() == true
        add("bookmarks", "Long files have bookmarks", if (pages <= 20 || marks) AccessStatus.Pass else AccessStatus.Warn,
            if (pages <= 20) "The file is short enough not to need bookmarks." else if (marks) "The file has bookmarks." else "The file has $pages pages and no bookmarks, so there is no quick way to jump around.")

        // 8. form fields named
        val fields = d.documentCatalog.acroForm?.fieldTree?.filterIsInstance<PDField>()?.filter { it.widgets.isNotEmpty() && it.fieldType != null } ?: emptyList()
        if (fields.isEmpty()) add("forms", "Form fields have names", AccessStatus.Pass, "There are no form fields.")
        else {
            val unnamed = fields.count { f -> f.alternateFieldName.isNullOrBlank() }
            add("forms", "Form fields have names", if (unnamed == 0) AccessStatus.Pass else AccessStatus.Warn,
                if (unnamed == 0) "All ${fields.size} fields have a name a screen reader can say." else "$unnamed of ${fields.size} field${if (fields.size == 1) " has" else "s have"} no tooltip text, so a screen reader may read only a code name.")
        }

        // 9. tab order
        val interactive = d.pages.filter { p -> p.annotations.any { it is PDAnnotationWidget || it.subtype == "Link" } }
        val badTabs = interactive.count { it.cosObject.getNameAsString(TABS) != "S" }
        add("tabs", "Tab order follows the reading order", if (badTabs == 0) AccessStatus.Pass else AccessStatus.Warn,
            if (interactive.isEmpty()) "No page has links or fields to tab through." else if (badTabs == 0) "Pages with links or fields tab in the order of the structure." else "$badTabs page${if (badTabs == 1) "" else "s"} with links or fields ${if (badTabs == 1) "does" else "do"} not say to tab in reading order.",
            if (badTabs == 0 || !isTagged) null else AccessFix.TabOrder)

        // 10. permission
        val ap = d.currentAccessPermission
        add("permission", "Screen readers may read the file", if (ap.canExtractForAccessibility()) AccessStatus.Pass else AccessStatus.Fail,
            if (ap.canExtractForAccessibility()) "The file does not block screen readers." else "The file's owner has blocked reading it with assistive tools.")

        // 11. the PDF/UA claim: offered only when every check above passes (a long file without bookmarks is still allowed)
        val ready = isTagged && out.all { it.status == AccessStatus.Pass || it.id == "bookmarks" }
        val claimed = PdfUaMeta.claimed(d)
        add("pdfua", "The file says it meets PDF/UA", when { claimed && ready -> AccessStatus.Pass; claimed -> AccessStatus.Fail; else -> AccessStatus.Warn },
            when {
                claimed && ready -> "The file says it meets PDF/UA (the standard for accessible PDF), and every check Leaf can make passes. Still try it with a screen reader: no program can tell whether the order and descriptions make sense."
                claimed -> "The file says it meets PDF/UA, but some checks above fail. Fix them, or a screen reader user may be misled."
                ready -> "Every check Leaf can make passes. Leaf can write the PDF/UA mark into the file, so other programs know it is meant to be accessible."
                else -> "Fix the checks above first; then Leaf can mark the file as meeting PDF/UA."
            }, if (ready && !claimed) AccessFix.ClaimUa else null)
        return out
    }

    fun fix(d: PDDocument, fix: AccessFix, value: String) {
        when (fix) {
            AccessFix.Language -> { require(value.isNotBlank() && value.length <= 20 && value.all { it.isLetterOrDigit() || it == '-' }) { "A language is written like en or en-GB." }; d.documentCatalog.language = value.trim() }
            AccessFix.TitleBar -> {
                val vp = d.documentCatalog.viewerPreferences ?: org.apache.pdfbox.pdmodel.interactive.viewerpreferences.PDViewerPreferences(org.apache.pdfbox.cos.COSDictionary()).also { d.documentCatalog.viewerPreferences = it }
                vp.setDisplayDocTitle(true)
            }
            AccessFix.TabOrder -> for (p: PDPage in d.pages) if (p.annotations.any { it is PDAnnotationWidget || it.subtype == "Link" }) p.cosObject.setName(TABS, "S")
            AccessFix.ClaimUa -> {
                require(check(d).all { it.status == AccessStatus.Pass || it.id == "bookmarks" || it.id == "pdfua" }) { "Some checks still fail, so Leaf will not mark the file as meeting PDF/UA." }
                PdfUaMeta.claim(d, true)
            }
        }
    }
}
