package leaf.pdf.jvm

import leaf.pdf.PageTurn
import leaf.pdf.PdfView
import net.sourceforge.tess4j.Tesseract
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.File

/**
 * F042: finds pages that show sideways or upside down, and how far each must turn clockwise to read upright.
 * Pages with real text are judged from the direction their letters run (fast, exact). Pages without text (scans) are drawn at
 * about 150 dpi and given to Tesseract's orientation model. Nothing is turned here: the person looks and decides.
 */
internal object PageOrientation {
    private const val MIN_CHARS = 20
    /** Share of the letters that must run the same way before a text page counts. */
    private const val TEXT_SHARE = 0.6f
    /** Tesseract's orientation confidence below this is a guess, so the page is left alone. */
    private const val SCAN_CONFIDENCE = 2f
    private const val SCAN_DPI = 150f

    /** The clockwise turn (0, 90, 180, 270) that would make text running in [dir] (PDFBox's direction, in the page's own space) read upright on a page with /Rotate [rotation]. */
    fun turnFor(dir: Int, rotation: Int): Int = ((dir - rotation) % 360 + 360) % 360

    private class Directions : PDFTextStripper() {
        val counts = HashMap<Int, Int>()
        override fun writeString(text: String?, positions: MutableList<TextPosition>?) {
            positions?.forEach { p -> if (p.unicode?.isNotBlank() == true) { val d = (Math.round(p.dir / 90f) * 90) % 360; counts[d] = (counts[d] ?: 0) + 1 } }
        }
    }

    /** From the text: the turn and how sure (share of letters), or null when the page has too little text to tell. */
    fun fromText(d: PDDocument, page: Int): Pair<Int, Float>? {
        val s = Directions(); s.startPage = page + 1; s.endPage = page + 1; s.sortByPosition = false
        try { s.getText(d) } catch (_: Exception) { return null }
        val total = s.counts.values.sum()
        if (total < MIN_CHARS) return null
        val (dir, n) = s.counts.maxBy { it.value }
        val share = n.toFloat() / total
        if (share < TEXT_SHARE) return null
        return turnFor(dir, ((d.getPage(page).rotation % 360) + 360) % 360) to share
    }

    /** From the page as drawn (as shown, so /Rotate is already applied): the clockwise turn and Tesseract's confidence, or null when it cannot tell. */
    fun fromPicture(t: Tesseract, view: PdfView, page: Int): Pair<Int, Float>? {
        val size = view.pageSize(page)
        val width = (size.widthPt / 72f * SCAN_DPI).toInt().coerceIn(200, 2400)
        val bmp = view.render(page, width)
        if (bmp.width < 50 || bmp.height < 50) return null
        val img = java.awt.image.BufferedImage(bmp.width, bmp.height, java.awt.image.BufferedImage.TYPE_BYTE_GRAY)
        val raster = img.raster
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
            val i = (y * bmp.width + x) * 4
            val b = bmp.bgra[i].toInt() and 255; val g = bmp.bgra[i + 1].toInt() and 255; val r = bmp.bgra[i + 2].toInt() and 255
            raster.setSample(x, y, 0, (r * 299 + g * 587 + b * 114) / 1000)
        }
        val osd = try { t.getOSD(img) } catch (_: Throwable) { return null } ?: return null
        if (osd.orientConf < SCAN_CONFIDENCE) return null
        // Tesseract reports how far the picture is turned clockwise; turning it back is the rest of the circle
        return ((360 - osd.orientDeg) % 360) to osd.orientConf
    }

    fun tesseract(dataDir: File): Tesseract = Tesseract().apply {
        setDatapath(OcrData.folder(dataDir).absolutePath)
        setLanguage("osd")
        setPageSegMode(0) // orientation and script only
        setVariable("debug_file", "NUL")
    }

    /** Every page that needs turning, in page order. [onProgress] gets (pages checked, pages); [cancelled] stops early with what was found so far. */
    fun find(d: PDDocument, view: PdfView, dataDir: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): List<PageTurn> {
        val n = d.numberOfPages
        val out = ArrayList<PageTurn>()
        var t: Tesseract? = null
        for (p in 0 until n) {
            if (cancelled()) break
            val text = fromText(d, p)
            val found = if (text != null) PageTurn(p, text.first, text.second, false)
            else {
                val tess = t ?: tesseract(dataDir).also { t = it }
                fromPicture(tess, view, p)?.let { PageTurn(p, it.first, it.second, true) }
            }
            if (found != null && found.degrees != 0) out += found
            onProgress(p + 1, n)
        }
        return out
    }
}
