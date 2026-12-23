package leaf.app

// How pages are laid out is shared with the phone (pdf-core's PageLayout.kt); these names keep the Windows code as it was.
typealias PageLayout = leaf.pdf.PageLayout
fun pageRows(layout: PageLayout, n: Int, coverAlone: Boolean): List<List<Int>> = leaf.pdf.pageRows(layout, n, coverAlone)
fun rowOfPage(rows: List<List<Int>>, page: Int): Int = leaf.pdf.rowOfPage(rows, page)
fun rowSizes(aspects: List<Float>, columns: Int, availW: Float, availH: Float?, zoom: Float, gap: Float): List<Pair<Float, Float>> = leaf.pdf.rowSizes(aspects, columns, availW, availH, zoom, gap)
