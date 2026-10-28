package leaf.pdf.jvm

import leaf.pdf.PageMargins
import leaf.pdf.PdfView

/** Finds where a page's printed area starts and ends by looking at the page as it is drawn, so "crop to content" works on any PDF, scans included. */
internal object PdfContentBounds {
    private const val WIDTH = 600
    private const val TOLERANCE = 24

    /**
     * The margins (points, as the page is shown) that leave [paddingPt] of empty page around everything drawn on page [index], or null when
     * the page is empty or nothing could be gained (less than a point on every side).
     */
    fun margins(view: PdfView, index: Int, paddingPt: Float): PageMargins? {
        val size = view.pageSize(index)
        val bmp = view.render(index, WIDTH)
        val w = bmp.width; val h = bmp.height
        if (w < 4 || h < 4) return null
        fun px(x: Int, y: Int, k: Int) = bmp.bgra[(y * w + x) * 4 + k].toInt() and 255
        // the background is the colour all four corners share; a page whose corners disagree is taken to be on white
        val corners = listOf(0 to 0, w - 1 to 0, 0 to h - 1, w - 1 to h - 1)
        val same = corners.all { (x, y) -> (0..2).all { k -> kotlin.math.abs(px(x, y, k) - px(0, 0, k)) <= TOLERANCE } }
        val bg = if (same) IntArray(3) { px(0, 0, it) } else intArrayOf(255, 255, 255)
        fun ink(x: Int, y: Int) = (0..2).any { k -> kotlin.math.abs(px(x, y, k) - bg[k]) > TOLERANCE }
        var minX = w; var maxX = -1; var minY = h; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) if (ink(x, y)) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y }
        if (maxX < 0) return null
        val ptX = size.widthPt / w; val ptY = size.heightPt / h
        val left = (minX * ptX - paddingPt).coerceAtLeast(0f); val right = ((w - 1 - maxX) * ptX - paddingPt).coerceAtLeast(0f)
        val top = (minY * ptY - paddingPt).coerceAtLeast(0f); val bottom = ((h - 1 - maxY) * ptY - paddingPt).coerceAtLeast(0f)
        if (left + top + right + bottom < 1f) return null
        // never leave less than a usable page
        val room = PdfCrop.MIN_SIDE
        if (size.widthPt - left - right < room || size.heightPt - top - bottom < room) return null
        return PageMargins(left, top, right, bottom)
    }
}
