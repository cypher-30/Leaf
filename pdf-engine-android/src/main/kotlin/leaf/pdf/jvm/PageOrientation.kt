package leaf.pdf.jvm

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import leaf.pdf.PageTurn
import leaf.pdf.PdfView
import java.io.File

/*
 * Finding sideways and upside-down pages, PHONE version. Pages with text are judged exactly as on Windows (the direction their letters
 * run). Scans are left alone: on Windows Tesseract's orientation model judges them, but the phone's Tesseract library has no call for it.
 */
internal object PageOrientation {
    private const val MIN_CHARS = 20
    private const val TEXT_SHARE = 0.6f

    fun turnFor(dir: Int, rotation: Int): Int = ((dir - rotation) % 360 + 360) % 360

    private class Directions : PDFTextStripper() {
        val counts = HashMap<Int, Int>()
        override fun writeString(text: String?, positions: MutableList<TextPosition>?) {
            positions?.forEach { p -> if (p.unicode?.isNotBlank() == true) { val d = (Math.round(p.dir / 90f) * 90) % 360; counts[d] = (counts[d] ?: 0) + 1 } }
        }
    }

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

    /** Every text page that needs turning, in page order. Scans are not judged on the phone (see the note above). */
    @Suppress("UNUSED_PARAMETER")
    fun find(d: PDDocument, view: PdfView, dataDir: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): List<PageTurn> {
        val n = d.numberOfPages
        val out = ArrayList<PageTurn>()
        for (p in 0 until n) {
            if (cancelled()) break
            fromText(d, p)?.let { (deg, sure) -> if (deg != 0) out += PageTurn(p, deg, sure, false) }
            onProgress(p + 1, n)
        }
        return out
    }
}
