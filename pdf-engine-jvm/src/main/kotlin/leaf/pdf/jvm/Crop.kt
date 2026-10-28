package leaf.pdf.jvm

import leaf.pdf.PageMargins
import leaf.pdf.ResizeFit
import leaf.pdf.ResizeSpec
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSFloat
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.common.PDStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Crop (hide the edges of a page by setting its visible box, so nothing is deleted and it can be brought back) and resize (new paper size; the contents,
 * notes, form fields and links are moved and scaled to suit).
 */
internal object PdfCrop {
    /** A page may not be cropped smaller than this, in points. */
    const val MIN_SIDE = 20f

    private val TRIM = COSName.getPDFName("TrimBox")
    private val BLEED = COSName.getPDFName("BleedBox")
    private val ART = COSName.getPDFName("ArtBox")

    private fun pagesOf(d: PDDocument, pages: List<Int>): List<Int> {
        require(pages.isNotEmpty()) { "Choose at least one page." }
        require(pages.all { it in 0 until d.numberOfPages }) { "One of the chosen pages is not in this document." }
        return pages.distinct().sorted()
    }

    private fun turn(page: PDPage) = ((page.rotation % 360) + 360) % 360

    /** Margins as the page is shown to the page's own sides: left, bottom, right, top of the unturned page. */
    internal fun userSides(rotation: Int, m: PageMargins): FloatArray = when (rotation) {
        90 -> floatArrayOf(m.top, m.left, m.bottom, m.right)
        180 -> floatArrayOf(m.right, m.top, m.left, m.bottom)
        270 -> floatArrayOf(m.bottom, m.right, m.top, m.left)
        else -> floatArrayOf(m.left, m.bottom, m.right, m.top)
    }

    private fun intersect(a: PDRectangle, b: PDRectangle) = PDRectangle(
        maxOf(a.lowerLeftX, b.lowerLeftX), maxOf(a.lowerLeftY, b.lowerLeftY),
        (minOf(a.upperRightX, b.upperRightX) - maxOf(a.lowerLeftX, b.lowerLeftX)).coerceAtLeast(0f),
        (minOf(a.upperRightY, b.upperRightY) - maxOf(a.lowerLeftY, b.lowerLeftY)).coerceAtLeast(0f),
    )

    /** Crops each page in [pages] by the margins at the same place in [margins]. Nothing is changed if any page would be left too small. */
    fun crop(d: PDDocument, pages: List<Int>, margins: List<PageMargins>) {
        require(pages.size == margins.size) { "Each page needs its margins." }
        require(pages.isNotEmpty()) { "Choose at least one page." }
        val order = pages.indices.sortedBy { pages[it] }
        val sorted = pagesOf(d, pages)
        require(sorted.size == pages.size) { "A page was chosen twice." }
        for (i in order) {
            val m = margins[i]
            require(listOf(m.left, m.top, m.right, m.bottom).all { it >= 0f && it.isFinite() }) { "Margins cannot be negative." }
        }
        val plan = ArrayList<Pair<PDPage, PDRectangle>>()
        for (i in order) {
            val page = d.getPage(pages[i]); val cb = page.cropBox; val u = userSides(turn(page), margins[i])
            val box = PDRectangle(cb.lowerLeftX + u[0], cb.lowerLeftY + u[1], cb.width - u[0] - u[2], cb.height - u[1] - u[3])
            require(box.width >= MIN_SIDE && box.height >= MIN_SIDE) { "Page ${pages[i] + 1} would be left almost empty. Cut less from the sides." }
            plan += page to box
        }
        for ((page, box) in plan) {
            page.cropBox = box
            for (key in listOf(TRIM, BLEED, ART)) page.cosObject.getDictionaryObject(key)?.let { page.cosObject.setItem(key, intersect(PDRectangle(it as COSArray), box).cosArray) }
        }
    }

    /** Takes the hidden edges back on [pages]; returns how many were cropped. */
    fun reset(d: PDDocument, pages: List<Int>): Int {
        var n = 0
        for (i in pagesOf(d, pages)) {
            val page = d.getPage(i)
            if (!isCropped(page)) continue
            page.cosObject.removeItem(COSName.CROP_BOX)
            // a crop box handed down by the page tree comes back as soon as the page's own one is gone: give the page its own, as big as the paper
            if (isCropped(page)) page.cropBox = page.mediaBox
            n++
        }
        return n
    }

    /** A page is cropped when its visible box is smaller than its paper, whether the box is its own or handed down from the page tree. */
    private fun isCropped(page: PDPage): Boolean {
        val c = page.cropBox; val m = page.mediaBox
        return abs(c.lowerLeftX - m.lowerLeftX) > 0.5f || abs(c.lowerLeftY - m.lowerLeftY) > 0.5f || abs(c.upperRightX - m.upperRightX) > 0.5f || abs(c.upperRightY - m.upperRightY) > 0.5f
    }

    fun cropped(d: PDDocument): List<Int> = (0 until d.numberOfPages).filter { isCropped(d.getPage(it)) }

    // ---- resize ----

    private fun num(v: Float) = String.format(Locale.ROOT, "%.4f", v).trimEnd('0').trimEnd('.').ifEmpty { "0" }

    private fun mapRect(a: COSArray, s: Float, tx: Float, ty: Float) {
        if (a.size() < 4) return
        val v = (0 until 4).map { (a.getObject(it) as? COSNumber)?.floatValue() ?: return }
        val x1 = s * v[0] + tx; val x2 = s * v[2] + tx; val y1 = s * v[1] + ty; val y2 = s * v[3] + ty
        a.set(0, COSFloat(minOf(x1, x2))); a.set(1, COSFloat(minOf(y1, y2))); a.set(2, COSFloat(maxOf(x1, x2))); a.set(3, COSFloat(maxOf(y1, y2)))
    }

    /** Moves every x, y pair of a flat number array (QuadPoints, Vertices, a line's L). */
    private fun mapPairs(a: COSArray, s: Float, tx: Float, ty: Float) {
        var i = 0
        while (i + 1 < a.size()) {
            val x = (a.getObject(i) as? COSNumber)?.floatValue(); val y = (a.getObject(i + 1) as? COSNumber)?.floatValue()
            if (x != null && y != null) { a.set(i, COSFloat(s * x + tx)); a.set(i + 1, COSFloat(s * y + ty)) }
            i += 2
        }
    }

    private fun mapAnnotations(page: PDPage, s: Float, tx: Float, ty: Float, done: MutableSet<Any>) {
        for (a in page.annotations) {
            val dict = a.cosObject
            if (!done.add(dict)) continue // a note, field or link shared with another page (a copied page does this) is moved once
            (dict.getDictionaryObject(COSName.RECT) as? COSArray)?.let { mapRect(it, s, tx, ty) }
            for (key in listOf("QuadPoints", "Vertices", "L", "CL")) (dict.getDictionaryObject(COSName.getPDFName(key)) as? COSArray)?.let { mapPairs(it, s, tx, ty) }
            (dict.getDictionaryObject(COSName.getPDFName("InkList")) as? COSArray)?.let { list -> for (k in 0 until list.size()) (list.getObject(k) as? COSArray)?.let { mapPairs(it, s, tx, ty) } }
        }
    }

    private fun stream(d: PDDocument, text: String) = PDStream(d).also { st -> st.createOutputStream().use { it.write(text.toByteArray(Charsets.ISO_8859_1)) } }

    fun targetSize(spec: ResizeSpec, shownWidth: Float, shownHeight: Float): Pair<Float, Float> = spec.sizeFor(shownWidth, shownHeight)

    fun resize(d: PDDocument, spec: ResizeSpec, pages: List<Int>) {
        require(spec.widthPt >= 72f / 4 && spec.heightPt >= 72f / 4 && spec.widthPt <= 14400f && spec.heightPt <= 14400f) { "That paper size is not possible. Use between 9 mm and 5 metres." }
        val chosen = pagesOf(d, pages)
        val moved: MutableSet<Any> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())
        for (i in chosen) {
            val page = d.getPage(i); val cb = page.cropBox; val rot = turn(page)
            val shownW = if (rot == 90 || rot == 270) cb.height else cb.width; val shownH = if (rot == 90 || rot == 270) cb.width else cb.height
            val (w, h) = targetSize(spec, shownW, shownH)
            val uw = if (rot == 90 || rot == 270) h else w; val uh = if (rot == 90 || rot == 270) w else h
            val s = if (spec.fit == ResizeFit.Fit) min(uw / cb.width, uh / cb.height) else 1f
            val tx = (uw - s * cb.width) / 2f - s * cb.lowerLeftX; val ty = (uh - s * cb.height) / 2f - s * cb.lowerLeftY

            val before = stream(d, "q\n${num(s)} 0 0 ${num(s)} ${num(tx)} ${num(ty)} cm\n${num(cb.lowerLeftX)} ${num(cb.lowerLeftY)} ${num(cb.width)} ${num(cb.height)} re W n\n")
            val after = stream(d, "\nQ\n")
            val mine = ArrayList<PDStream>(); mine += before
            page.contentStreams.forEach { mine += it }
            mine += after
            page.setContents(mine)
            mapAnnotations(page, s, tx, ty, moved)
            val box = PDRectangle(0f, 0f, uw, uh)
            page.mediaBox = box; page.cropBox = box
            page.cosObject.removeItem(COSName.CROP_BOX); for (key in listOf(TRIM, BLEED, ART)) page.cosObject.removeItem(key)
        }
    }
}
