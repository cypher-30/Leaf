package leaf.pdf.jvm

import leaf.pdf.PageMargins
import leaf.pdf.PdfView

/** Finds where a page's printed area starts and ends by looking at the page as it is drawn, so "crop to content" works on any PDF, scans too: a lone speck or a thin dark edge from the scanner does not count as printing. */
internal object PdfContentBounds {
    private const val WIDTH = 600
    private const val TOLERANCE = 56

    /**
     * The margins (points, as the page is shown) that leave [paddingPt] of empty page around everything drawn on page [index], or null when
     * the page is empty or nothing could be gained (less than a point on every side).
     */
    fun margins(view: PdfView, index: Int, paddingPt: Float): PageMargins? {
        val size = view.pageSize(index)
        val box = inkBox(view, index) ?: return null
        val w = box.w; val h = box.h; val minX = box.minX; val maxX = box.maxX; val minY = box.minY; val maxY = box.maxY
        val ptX = size.widthPt / w; val ptY = size.heightPt / h
        val left = (minX * ptX - paddingPt).coerceAtLeast(0f); val right = ((w - 1 - maxX) * ptX - paddingPt).coerceAtLeast(0f)
        val top = (minY * ptY - paddingPt).coerceAtLeast(0f); val bottom = ((h - 1 - maxY) * ptY - paddingPt).coerceAtLeast(0f)
        if (left + top + right + bottom < 1f) return null
        // never leave less than a usable page
        val room = PdfCrop.MIN_SIDE
        if (size.widthPt - left - right < room || size.heightPt - top - bottom < room) return null
        return PageMargins(left, top, right, bottom)
    }

    /** True when page [index] shows nothing but paper: no real printing once specks and scanner edge lines are ignored (the same test crop uses). */
    fun isBlank(view: PdfView, index: Int): Boolean = inkBox(view, index) == null

    private class InkBox(val w: Int, val h: Int, val minX: Int, val minY: Int, val maxX: Int, val maxY: Int)

    /** Where the real printing on page [index] sits in the [WIDTH]-pixel picture of it, or null when there is none. */
    private fun inkBox(view: PdfView, index: Int): InkBox? {
        val bmp = view.render(index, WIDTH)
        val w = bmp.width; val h = bmp.height
        if (w < 4 || h < 4) return null
        fun px(x: Int, y: Int, k: Int) = bmp.bgra[(y * w + x) * 4 + k].toInt() and 255
        // the background is the page's most common colour (paper, a coloured sheet, a scan's tinted paper), found per channel from a sample of the pixels
        val bg = IntArray(3) { k ->
            val seen = IntArray(256)
            for (y in 0 until h step 3) for (x in 0 until w step 3) seen[px(x, y, k)]++
            var best = 0; for (v in 1..255) if (seen[v] > seen[best]) best = v
            best
        }
        fun ink(x: Int, y: Int) = (0..2).any { k -> kotlin.math.abs(px(x, y, k) - bg[k]) > TOLERANCE }
        val inkInRow = IntArray(h); val inkInColumn = IntArray(w)
        for (y in 0 until h) for (x in 0 until w) if (ink(x, y)) { inkInRow[y]++; inkInColumn[x]++ }
        // a lone speck must not count as printing: a line needs a few ink pixels (0.5% of its length, at least 5)
        val needRow = maxOf(5, (w * 0.005f).toInt()); val needColumn = maxOf(5, (h * 0.005f).toInt())
        // and a thin line hugging the very edge (a scanner shadow, a page border hairline) is not what the page is about
        val minY = firstReal(inkInRow, needRow, (h * 0.02f).toInt()); val maxY = h - 1 - firstReal(inkInRow.reversedArray(), needRow, (h * 0.02f).toInt())
        val minX = firstReal(inkInColumn, needColumn, (w * 0.02f).toInt()); val maxX = w - 1 - firstReal(inkInColumn.reversedArray(), needColumn, (w * 0.02f).toInt())
        if (minX < 0 || minY < 0 || minX > maxX || minY > maxY) return null
        return InkBox(w, h, minX, minY, maxX, maxY)
    }

    /**
     * Index of the first row (or column) of [counts] that holds real printing, looking in from the edge: it has at least [need] ink pixels, and is not
     * a line of 3 pixels or less within [band] pixels of the edge. Returns -1 - [counts].size when there is none, so the reversed form still reads as "none".
     */
    private fun firstReal(counts: IntArray, need: Int, band: Int): Int {
        var i = 0
        while (i < counts.size) {
            if (counts[i] >= need) {
                var j = i
                while (j < counts.size && counts[j] >= need) j++
                if (!(j - i <= 3 && i <= band)) return i
                i = j
            } else i++
        }
        return -1 - counts.size
    }
}
