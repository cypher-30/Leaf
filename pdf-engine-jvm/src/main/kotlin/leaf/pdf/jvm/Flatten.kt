package leaf.pdf.jvm

import leaf.pdf.FlattenResult
import leaf.pdf.FlattenSurvey
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField
import org.apache.pdfbox.util.Matrix
import java.awt.geom.Point2D

/**
 * Makes notes and form answers part of the page. A note is drawn with the picture it already has (spec 12.5.5: its box, turned by its own matrix, is
 * stretched onto the note's rectangle), then removed together with its pop-up. Notes that cannot be drawn the way they look are left alone.
 */
internal object PdfFlatten {
    private const val HIDDEN = 2; private const val NO_VIEW = 32; private const val NO_ROTATE = 16
    private val POPUP = COSName.getPDFName("Popup")

    private fun isNote(a: PDAnnotation) = a.subtype !in setOf("Link", "Popup", "Widget")

    private enum class Look { Draw, NoPicture, StaysUpright, NotShown }

    private fun lookOf(a: PDAnnotation, page: PDPage): Look {
        if (a.cosObject.getInt(COSName.F, 0) and (HIDDEN or NO_VIEW) != 0) return Look.NotShown
        if (a.cosObject.getInt(COSName.F, 0) and NO_ROTATE != 0 && page.rotation % 360 != 0) return Look.StaysUpright
        val ap = runCatching { a.normalAppearanceStream }.getOrNull() ?: return Look.NoPicture
        val b = ap.bBox ?: return Look.NoPicture
        return if (b.width > 0f && b.height > 0f) Look.Draw else Look.NoPicture
    }

    private fun fieldCount(d: PDDocument): Int = d.documentCatalog.acroForm?.fieldTree?.count { it is PDTerminalField && it.widgets.isNotEmpty() } ?: 0

    fun survey(d: PDDocument): FlattenSurvey {
        var notes = 0; var left = 0
        for (page in d.pages) for (a in page.annotations) {
            if (!isNote(a)) continue
            when (lookOf(a, page)) { Look.Draw -> notes++; Look.NotShown -> {}; else -> left++ }
        }
        return FlattenSurvey(notes, left, fieldCount(d))
    }

    fun apply(d: PDDocument, notes: Boolean, forms: Boolean): FlattenResult {
        var drawn = 0; var left = 0; var fields = 0
        if (notes) for (page in d.pages) {
            val annots = page.annotations
            val flat = ArrayList<PDAnnotation>(); val done = identitySet()
            for (a in annots) {
                if (!isNote(a)) continue
                when (lookOf(a, page)) { Look.Draw -> flat += a; Look.NotShown -> {}; else -> left++ }
            }
            if (flat.isEmpty()) continue
            PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                for (a in flat) {
                    val ap = a.normalAppearanceStream
                    val m = fit(ap.matrix, ap.bBox, a.cosObject)
                    if (m == null) { left++; continue }
                    cs.saveGraphicsState(); cs.transform(m); cs.drawForm(ap); cs.restoreGraphicsState()
                    drawn++; done += a.cosObject
                }
            }
            val popups = identitySet()
            for (a in annots) if (a.cosObject in done) (a.cosObject.getDictionaryObject(POPUP) as? COSDictionary)?.let { popups += it }
            page.annotations = annots.filter { it.cosObject !in done && it.cosObject !in popups }
        }
        if (forms) {
            fields = fieldCount(d)
            d.documentCatalog.acroForm?.let { it.flatten() }
        }
        return FlattenResult(drawn, left, fields)
    }

    private fun identitySet(): MutableSet<COSDictionary> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    /** The matrix that puts a picture with box [bbox] and own [matrix] onto the note's rectangle, or null when the rectangle is empty. */
    private fun fit(matrix: Matrix, bbox: org.apache.pdfbox.pdmodel.common.PDRectangle, note: COSDictionary): Matrix? {
        val r = note.getDictionaryObject(COSName.RECT) as? COSArray ?: return null
        if (r.size() < 4) return null
        val v = r.toFloatArray(); val xs = listOf(v[0], v[2]); val ys = listOf(v[1], v[3])
        val rl = xs.min(); val rb = ys.min(); val rw = xs.max() - rl; val rh = ys.max() - rb
        val t = matrix.createAffineTransform()
        val corners = listOf(Point2D.Float(bbox.lowerLeftX, bbox.lowerLeftY), Point2D.Float(bbox.upperRightX, bbox.lowerLeftY), Point2D.Float(bbox.upperRightX, bbox.upperRightY), Point2D.Float(bbox.lowerLeftX, bbox.upperRightY))
            .map { t.transform(it, Point2D.Float()) as Point2D.Float }
        val tl = corners.minOf { it.x }; val tb = corners.minOf { it.y }
        val tw = corners.maxOf { it.x } - tl; val th = corners.maxOf { it.y } - tb
        if (tw <= 0f || th <= 0f || rw <= 0f || rh <= 0f) return null
        val sx = rw / tw; val sy = rh / th
        return Matrix(sx, 0f, 0f, sy, rl - sx * tl, rb - sy * tb)
    }
}
