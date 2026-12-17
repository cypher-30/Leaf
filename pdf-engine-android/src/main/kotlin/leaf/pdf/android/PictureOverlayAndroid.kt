package leaf.pdf.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File

/**
 * The phone version of Windows' PictureOverlay: PDFium draws form fields in a last pass, on top of every other annotation, so a signature
 * placed over a form field would be half hidden by the field's white box. Other readers draw annotations in file order, so the file itself
 * is right; this only puts Leaf's own pictures back on top in Leaf's view. Only documents with a form are read (once per view).
 */
internal class PictureOverlayAndroid(private val file: File?) {
    private class Pic(val left: Float, val top: Float, val right: Float, val bottom: Float, val image: Bitmap)

    private val byPage: Map<Int, List<Pic>> by lazy { scan() }

    private fun scan(): Map<Int, List<Pic>> = try {
        val f = file ?: return emptyMap()
        PDDocument.load(f).use { d ->
            if (d.documentCatalog.acroForm == null) return@use emptyMap<Int, List<Pic>>()
            val out = HashMap<Int, List<Pic>>()
            d.pages.forEachIndexed { i, page ->
                val frame = leaf.pdf.jvm.PageFrame(page)
                val pics = page.annotations.filter { it.subtype == "Stamp" && it.cosObject.getNameAsString(com.tom_roush.pdfbox.cos.COSName.NAME) == leaf.pdf.jvm.NotePicture.NAME }.mapNotNull { a ->
                    val res = a.appearance?.normalAppearance?.appearanceStream?.resources ?: return@mapNotNull null
                    val image = res.xObjectNames.asSequence().mapNotNull { res.getXObject(it) as? PDImageXObject }.firstOrNull()?.image ?: return@mapNotNull null
                    val r = a.rectangle ?: return@mapNotNull null
                    val shown = frame.fractions(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY)
                    Pic(shown.left, shown.top, shown.right, shown.bottom, leaf.pdf.jvm.uprightPicture(image, frame.turn))
                }
                if (pics.isNotEmpty()) out[i] = pics
            }
            out
        }
    } catch (_: Exception) { emptyMap() }

    /**
     * Draws the pictures of [page] over [b], which shows the page laid out [pageW] x [pageH] pixels from ([left], [top]) onwards
     * (0, 0 and the bitmap's own size for a whole page).
     */
    fun apply(page: Int, b: Bitmap, pageW: Float, pageH: Float, left: Int = 0, top: Int = 0) {
        val pics = byPage[page] ?: return
        val c = Canvas(b)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (p in pics) c.drawBitmap(p.image, null, RectF(p.left * pageW - left, p.top * pageH - top, p.right * pageW - left, p.bottom * pageH - top), paint)
    }
}
