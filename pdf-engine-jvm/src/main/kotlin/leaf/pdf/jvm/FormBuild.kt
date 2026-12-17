package leaf.pdf.jvm

import leaf.pdf.FieldChange
import leaf.pdf.FieldKind
import leaf.pdf.FieldSpec
import leaf.pdf.PageRect
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.color.PDColor
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceCharacteristicsDictionary
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.interactive.form.PDCheckBox
import org.apache.pdfbox.pdmodel.interactive.form.PDChoice
import org.apache.pdfbox.pdmodel.interactive.form.PDComboBox
import org.apache.pdfbox.pdmodel.interactive.form.PDField
import org.apache.pdfbox.pdmodel.interactive.form.PDListBox
import org.apache.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import org.apache.pdfbox.pdmodel.interactive.form.PDRadioButton
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField
import org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField

/**
 * Creates and edits form fields: text (one line or several), tick boxes, radio groups, drop-down lists and lists.
 *
 * Text and choice appearances are made by PDFBox from the field's default appearance (Helvetica, which is always available). PDFBox does not draw
 * ticks and radio buttons, so their On and Off pictures are drawn here, by hand. The form font is Helvetica, so words in it use Latin letters only
 * (the same plain refusal text boxes give). The tab order is the order of the widgets in the page's /Annots (`/Tabs` is left alone: `/S` means
 * "structure order" and needs a tag tree).
 */
internal object PdfFormBuild {
    private val HELV = COSName.getPDFName("Helv")
    private const val MIN_SIDE = 6f
    private val helvetica by lazy { PDType1Font(Standard14Fonts.FontName.HELVETICA) }

    private fun latin(text: String, what: String) {
        try { helvetica.encode(text) } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("The form font can only draw Latin letters, so $what cannot hold \"${text.take(20)}\". Letters used in English and other Latin-alphabet languages work.")
        }
    }

    private fun checkName(form: PDAcroForm?, name: String, except: PDField? = null) {
        require(name.isNotBlank()) { "Give the field a name." }
        require('.' !in name) { "A field name cannot have a full stop in it. Use a word or words, such as \"Home address\"." }
        require(name.length <= 120) { "That field name is too long. Keep it under 120 letters." }
        latin(name, "a field name")
        val clash = form?.getField(name)
        require(clash == null || clash === except || clash.cosObject === except?.cosObject) { "A field called \"$name\" already exists. Choose a different name." }
    }

    /** The form, made if the file has none, with Helvetica ready as "Helv" in its default resources. */
    private fun formOf(d: PDDocument): PDAcroForm {
        val form = d.documentCatalog.acroForm ?: PDAcroForm(d).also { d.documentCatalog.acroForm = it }
        val dr = form.defaultResources ?: PDResources().also { form.defaultResources = it }
        if (dr.getFont(HELV) == null) dr.put(HELV, helvetica)
        if (form.defaultAppearance.isNullOrBlank()) form.defaultAppearance = "/Helv 0 Tf 0 g"
        return form
    }

    /** PDFBox draws the text or choice appearance of [f] again (its own method is not open to us). */
    private fun redraw(d: PDDocument, f: PDField) { d.documentCatalog.acroForm?.refreshAppearances(listOf(f)) }

    private fun rgb(v: Float) = PDColor(floatArrayOf(v, v, v), PDDeviceRGB.INSTANCE)

    private fun widgetFor(d: PDDocument, page: Int, rect: PageRect): PDAnnotationWidget {
        require(page in 0 until d.numberOfPages) { "Page ${page + 1} does not exist." }
        val pg = d.getPage(page); val f = PageFrame(pg)
        val a = f.point(rect.left, rect.top); val b = f.point(rect.right, rect.bottom)
        val l = minOf(a.first, b.first); val r = maxOf(a.first, b.first); val bot = minOf(a.second, b.second); val top = maxOf(a.second, b.second)
        require(r - l >= MIN_SIDE && top - bot >= MIN_SIDE) { "That box is too small for a form field. Drag a bigger one." }
        return PDAnnotationWidget().also {
            it.rectangle = PDRectangle(l, bot, r - l, top - bot)
            it.page = pg; it.isPrinted = true
        }
    }

    private fun addToPage(d: PDDocument, page: Int, w: PDAnnotationWidget) {
        val pg = d.getPage(page)
        pg.annotations = ArrayList(pg.annotations).also { it.add(w) }
    }

    private fun frameStyle(w: PDAnnotationWidget) {
        w.appearanceCharacteristics = PDAppearanceCharacteristicsDictionary(COSDictionary()).also { mk -> mk.borderColour = rgb(0.4f); mk.background = rgb(0.97f) }
    }

    // ---- ticks and radio buttons: the pictures PDFBox does not draw ----

    private fun circle(c: PDPageContentStream, cx: Float, cy: Float, r: Float) {
        val k = 0.5523f * r
        c.moveTo(cx + r, cy)
        c.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r); c.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        c.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r); c.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        c.closePath()
    }

    private fun picture(d: PDDocument, w: Float, h: Float, round: Boolean, on: Boolean): PDAppearanceStream {
        val s = PDAppearanceStream(d); s.bBox = PDRectangle(w, h); s.resources = PDResources()
        PDPageContentStream(d, s, s.stream.createOutputStream()).use { c ->
            c.setNonStrokingColor(0.97f, 0.97f, 0.97f); c.setStrokingColor(0.4f, 0.4f, 0.4f); c.setLineWidth(1f)
            if (round) { circle(c, w / 2, h / 2, minOf(w, h) / 2 - 0.5f); c.fillAndStroke() } else { c.addRect(0.5f, 0.5f, w - 1, h - 1); c.fillAndStroke() }
            if (on) {
                if (round) { c.setNonStrokingColor(0.1f, 0.1f, 0.1f); circle(c, w / 2, h / 2, minOf(w, h) * 0.22f); c.fill() }
                else {
                    c.setStrokingColor(0.1f, 0.1f, 0.1f); c.setLineWidth(maxOf(1.4f, minOf(w, h) * 0.12f)); c.setLineCapStyle(1); c.setLineJoinStyle(1)
                    c.moveTo(w * 0.2f, h * 0.52f); c.lineTo(w * 0.42f, h * 0.26f); c.lineTo(w * 0.8f, h * 0.76f); c.stroke()
                }
            }
        }
        return s
    }

    /** Draws the On picture (under [onName]) and the Off picture of a tick box or radio button into [w]'s normal appearance, and sets it to Off. */
    private fun buttonPictures(d: PDDocument, w: PDAnnotationWidget, onName: String, round: Boolean, keepState: Boolean = false) {
        val box = w.rectangle
        val n = COSDictionary()
        n.setItem(COSName.getPDFName(onName), picture(d, box.width, box.height, round, true).cosObject)
        n.setItem(COSName.getPDFName("Off"), picture(d, box.width, box.height, round, false).cosObject)
        val ap = COSDictionary(); ap.setItem(COSName.N, n)
        w.cosObject.setItem(COSName.AP, ap)
        if (!keepState) w.cosObject.setName(COSName.AS, "Off")
    }

    /** The look of an empty signature box: a light box, a line to sign on and the words "Sign here" (PDFBox draws nothing for these). */
    internal fun signHere(d: PDDocument, w: PDAnnotationWidget) {
        val box = w.rectangle
        val s = PDAppearanceStream(d); s.bBox = PDRectangle(box.width, box.height); s.resources = PDResources()
        PDPageContentStream(d, s, s.stream.createOutputStream()).use { c ->
            c.setNonStrokingColor(0.97f, 0.97f, 0.97f); c.setStrokingColor(0.4f, 0.4f, 0.4f); c.setLineWidth(1f)
            c.addRect(0.5f, 0.5f, box.width - 1, box.height - 1); c.fillAndStroke()
            val size = minOf(9f, box.height * 0.3f).coerceAtLeast(4f)
            val lineY = size + 6f
            if (box.height > lineY + 4f) { c.setStrokingColor(0.55f, 0.55f, 0.55f); c.setLineWidth(0.75f); c.moveTo(6f, lineY); c.lineTo(box.width - 6f, lineY); c.stroke() }
            c.beginText(); c.setFont(helvetica, size); c.setNonStrokingColor(0.4f, 0.4f, 0.4f); c.newLineAtOffset(6f, 4f); c.showText("Sign here"); c.endText()
        }
        w.appearance = org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary().apply { setNormalAppearance(s) }
    }

    private fun signedRefusal(f: PDField) {
        if (f is PDSignatureField && f.signature != null) throw IllegalArgumentException("This signature box is already signed. Changing it would break the signature, so Leaf leaves it as it is.")
    }

    // ---- adding ----

    fun add(d: PDDocument, spec: FieldSpec) {
        val form0 = d.documentCatalog.acroForm
        val name = spec.name.trim()
        if (spec.kind == FieldKind.Radio) { addRadioChoice(d, formOf(d), spec, name); return }
        checkName(form0, name)
        spec.defaultValue.takeIf { it.isNotEmpty() }?.let { latin(it, "this field") }
        spec.options.forEach { latin(it, "a choice") }
        if (spec.kind == FieldKind.Dropdown || spec.kind == FieldKind.List) require(spec.options.any { it.isNotBlank() }) { "Type at least one choice, one on each line." }
        val form = formOf(d)
        val w = widgetFor(d, spec.page, spec.rect)
        frameStyle(w)
        val field: PDTerminalField = when (spec.kind) {
            FieldKind.Text -> PDTextField(form).also { it.isMultiline = spec.multiline; it.defaultAppearance = if (spec.multiline) "/Helv 11 Tf 0 g" else "/Helv 0 Tf 0 g" }
            FieldKind.Check -> PDCheckBox(form)
            FieldKind.Dropdown -> PDComboBox(form).also { it.defaultAppearance = "/Helv 0 Tf 0 g" }
            FieldKind.List -> PDListBox(form).also { it.defaultAppearance = "/Helv 11 Tf 0 g"; it.isMultiSelect = spec.multiSelect }
            FieldKind.Signature -> PDSignatureField(form)
            FieldKind.Radio -> error("handled above")
        }
        field.partialName = name
        field.isRequired = spec.required
        field.widgets = listOf(w)
        if (field is PDChoice) field.options = spec.options.map { it.trim() }.filter { it.isNotEmpty() }
        if (field is PDCheckBox) buttonPictures(d, w, "Yes", round = false)
        if (field is PDSignatureField) signHere(d, w)
        form.fields.add(field)
        addToPage(d, spec.page, w)
        form.needAppearances = false
        when (field) {
            is PDCheckBox -> if (spec.defaultValue.isNotEmpty()) field.check()
            is PDChoice -> { if (spec.defaultValue.isNotEmpty() && spec.defaultValue in field.options) field.setValue(spec.defaultValue); redraw(d, field) }
            is PDTextField -> { if (spec.defaultValue.isNotEmpty()) field.value = spec.defaultValue else redraw(d, field) }
            else -> {}
        }
    }

    /** A radio group is made one choice at a time: the first choice makes the group, later ones with the same name add a button to it. */
    private fun addRadioChoice(d: PDDocument, form: PDAcroForm, spec: FieldSpec, name: String) {
        checkName(null, name) // the name's own rules; a group that exists is wanted here
        val choice = spec.options.firstOrNull()?.trim().orEmpty()
        require(choice.isNotEmpty()) { "Give this choice a name, such as \"Yes\" or \"Monday\"." }
        latin(choice, "a choice")
        require(choice != "Off") { "\"Off\" is kept for a radio button that is not chosen. Pick another name for this choice." }
        val w = widgetFor(d, spec.page, spec.rect)
        frameStyle(w)
        val existing = form.getField(name)
        val group: PDRadioButton = when {
            existing == null -> PDRadioButton(form).also { it.partialName = name; it.isRequired = spec.required }
            existing is PDRadioButton -> existing
            else -> throw IllegalArgumentException("A field called \"$name\" already exists and is not a group of radio buttons. Choose a different name.")
        }
        if (existing != null) require(choice !in group.onValues) { "This group already has a choice called \"$choice\". Choose a different name." }
        buttonPictures(d, w, choice, round = true)
        // a brand-new field answers for itself as its own widget until it is given some, so it must not be asked for the old ones
        group.widgets = if (existing == null) listOf(w) else group.widgets + w
        if (existing == null) form.fields.add(group)
        addToPage(d, spec.page, w)
        form.needAppearances = false
        if (spec.defaultValue == choice) group.value = choice
    }

    // ---- finding, changing, moving, deleting ----

    private fun find(d: PDDocument, name: String): PDField = d.documentCatalog.acroForm?.getField(name) ?: throw IllegalArgumentException("That form field is not in the document any more.")

    fun change(d: PDDocument, name: String, c: FieldChange) {
        val f = find(d, name)
        signedRefusal(f)
        c.newName?.trim()?.let { n -> if (n != name) { checkName(d.documentCatalog.acroForm, n, f); f.partialName = n } }
        c.required?.let { f.isRequired = it }
        c.defaultValue?.takeIf { it.isNotEmpty() }?.let { latin(it, "this field") }
        c.options?.forEach { latin(it, "a choice") }
        when (f) {
            is PDTextField -> {
                c.multiline?.let { f.isMultiline = it; f.defaultAppearance = if (it) "/Helv 11 Tf 0 g" else "/Helv 0 Tf 0 g" }
                c.defaultValue?.let { f.value = it }
                redraw(d, f)
            }
            is PDChoice -> {
                c.options?.let { o ->
                    val kept = o.map { it.trim() }.filter { it.isNotEmpty() }
                    require(kept.isNotEmpty()) { "Type at least one choice, one on each line." }
                    f.options = kept
                    if (f.value.any { it !in kept }) f.setValue(emptyList<String>())
                }
                if (f is PDListBox) c.multiSelect?.let { f.isMultiSelect = it }
                c.defaultValue?.let { v -> if (v.isEmpty()) f.setValue(emptyList<String>()) else if (v in f.options) f.setValue(v) else throw IllegalArgumentException("\"$v\" is not one of the choices.") }
                redraw(d, f)
            }
            is PDCheckBox -> c.defaultValue?.let { if (it.isEmpty()) f.unCheck() else f.check() }
            is PDRadioButton -> c.defaultValue?.let { v ->
                if (v.isEmpty()) f.setValue("Off") else if (v in f.onValues) f.value = v else throw IllegalArgumentException("\"$v\" is not one of this group's choices.")
            }
            is PDSignatureField -> {} // name and "must be filled in" only; it is signed with a certificate, never filled in

            else -> throw IllegalArgumentException("Leaf cannot change this kind of field yet.")
        }
    }

    /** Moves or resizes one place a field is drawn ([spot] counts a radio group's buttons from 0). Its pictures are drawn again to fit. */
    fun move(d: PDDocument, name: String, spot: Int, rect: PageRect, page: Int? = null) {
        val f = find(d, name) as? PDTerminalField ?: throw IllegalArgumentException("Leaf cannot move this kind of field yet.")
        signedRefusal(f)
        val w = f.widgets.getOrNull(spot) ?: throw IllegalArgumentException("That form field is not in the document any more.")
        val pageIndex = page ?: w.page?.let { p -> d.pages.indexOf(p) }?.takeIf { it >= 0 } ?: throw IllegalArgumentException("That form field is not on a page.")
        val fresh = widgetFor(d, pageIndex, rect)
        w.rectangle = fresh.rectangle
        when (f) {
            is PDCheckBox -> buttonPictures(d, w, f.onValue, round = false, keepState = true)
            is PDRadioButton -> buttonPictures(d, w, w.appearance?.normalAppearance?.subDictionary?.keys?.map { it.name }?.firstOrNull { it != "Off" } ?: "Yes", round = true, keepState = true)
            is PDSignatureField -> signHere(d, w)
            else -> redraw(d, f)
        }
    }

    fun delete(d: PDDocument, name: String) {
        val f = find(d, name)
        signedRefusal(f)
        val form = d.documentCatalog.acroForm!!
        val widgets = (f as? PDTerminalField)?.widgets.orEmpty()
        for (pg in d.pages) {
            val mine = pg.annotations.filter { a -> widgets.any { it.cosObject === a.cosObject } }
            if (mine.isNotEmpty()) pg.annotations = ArrayList(pg.annotations).also { l -> l.removeAll { a -> mine.any { it.cosObject === a.cosObject } } }
        }
        val parent = f.parent
        if (parent == null) form.fields = form.fields.filter { it.cosObject !== f.cosObject }
        else (parent as? PDNonTerminalField)?.let { p -> p.children = p.children.filter { it.cosObject !== f.cosObject } }
    }

    /** The fields on [page] in the order of its widgets (the Tab order), a group of radio buttons named once. */
    fun tabNames(d: PDDocument, page: Int): List<String> {
        require(page in 0 until d.numberOfPages) { "Page ${page + 1} does not exist." }
        val form = d.documentCatalog.acroForm ?: return emptyList()
        val terminals = form.fieldTree.filterIsInstance<PDTerminalField>()
        val out = ArrayList<String>()
        for (a in d.getPage(page).annotations) {
            if (a !is PDAnnotationWidget) continue
            val f = terminals.firstOrNull { t -> t.widgets.any { it.cosObject === a.cosObject } } ?: continue
            if (f.fullyQualifiedName !in out) out += f.fullyQualifiedName
        }
        return out
    }

    /** Puts the form fields of [page] in the order of [names] (the Tab key goes through them in that order); fields not named keep their place before them. */
    fun tabOrder(d: PDDocument, page: Int, names: List<String>) {
        require(page in 0 until d.numberOfPages) { "Page ${page + 1} does not exist." }
        val form = d.documentCatalog.acroForm ?: return
        val ordered = names.flatMap { n -> (form.getField(n) as? PDTerminalField)?.widgets.orEmpty() }
        val pg: PDPage = d.getPage(page)
        val mine = ordered.filter { w -> pg.annotations.any { it.cosObject === w.cosObject } }
        if (mine.isEmpty()) return
        pg.annotations = ArrayList(pg.annotations.filter { a -> mine.none { it.cosObject === a.cosObject } }).also { l -> mine.forEach { l.add(it) } }
    }

}
