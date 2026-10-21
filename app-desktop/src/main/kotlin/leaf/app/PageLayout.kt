package leaf.app

/**
 * How the reader lays pages out. [paged] layouts show one row at a time (Page Down or the wheel at the edge turns to the next);
 * the others scroll. [columns] is how many pages sit side by side in a row.
 */
enum class PageLayout(val label: String, val help: String, val paged: Boolean, val columns: Int) {
    Continuous("Continuous", "Pages one under another. Scroll to read.", false, 1),
    Single("Single page", "One page at a time, fitted to the window.", true, 1),
    FacingContinuous("Two pages, continuous", "Pages side by side. Scroll to read.", false, 2),
    Facing("Two pages", "Two pages at a time, like an open book.", true, 2),
}

/**
 * The rows of a document of [n] pages in [layout]: each row is the page numbers (from 0) shown side by side. With [coverAlone] a two-page
 * layout shows the first page by itself, so later pages pair up as 2-3, 4-5 like the spreads of a printed book.
 */
fun pageRows(layout: PageLayout, n: Int, coverAlone: Boolean): List<List<Int>> {
    if (n <= 0) return emptyList()
    if (layout.columns == 1) return List(n) { listOf(it) }
    val rows = ArrayList<List<Int>>()
    var i = 0
    if (coverAlone) { rows += listOf(0); i = 1 }
    while (i < n) { rows += (i until minOf(i + layout.columns, n)).toList(); i += layout.columns }
    return rows
}

/** The row holding [page] (clamped into the document). */
fun rowOfPage(rows: List<List<Int>>, page: Int): Int {
    if (rows.isEmpty()) return 0
    val i = rows.indexOfFirst { page in it }
    return if (i >= 0) i else if (page < 0) 0 else rows.lastIndex
}

/**
 * Sizes, in the same unit as [availW] (pixels or dp), of the pages in one row. [aspects] are width / height of each page. The row fills
 * [availW] (less [gap] between pages); when [availH] is given (paged layouts) the row is also kept within that height, so a whole page
 * or spread is visible. A lone page in a two-column row gets the size it would have beside a page like itself, so the first page does not
 * jump to double size. [zoom] then scales the result (1 = fit).
 */
fun rowSizes(aspects: List<Float>, columns: Int, availW: Float, availH: Float?, zoom: Float, gap: Float): List<Pair<Float, Float>> {
    if (aspects.isEmpty()) return emptyList()
    val slots = maxOf(columns, aspects.size)
    val sumA = aspects.sum() + aspects.last() * (slots - aspects.size)
    var h = (availW - gap * (slots - 1)).coerceAtLeast(1f) / sumA
    if (availH != null) h = minOf(h, availH.coerceAtLeast(1f))
    h *= zoom
    return aspects.map { (it * h) to h }
}
