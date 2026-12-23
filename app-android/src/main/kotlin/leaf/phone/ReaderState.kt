package leaf.phone

import android.graphics.Bitmap
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.PageLink
import leaf.pdf.TextMatch
import leaf.pdf.android.PdfiumAndroidView
import leaf.ui.theme.LeafMotion
import kotlin.math.abs

/** A part of a page drawn sharp for the zoom it was made at: [left]/[top] in pixels of the page laid out [zoomAt] times wider. */
class Tile(val image: ImageBitmap, val zoomAt: Float, val left: Int, val top: Int, val version: Int = 0)

/** One search match: its page and what was found. */
class Hit(val page: Int, val match: TextMatch)

/**
 * The reader's scrolling, zoom, drawn pages and search. All pages sit one under the other, as wide as the screen at zoom 1
 * ("base" coordinates); at zoom z a base point (x, y) is shown at (x * z - scrollX, y * z - scrollY).
 */
class ReaderState(private val viewOf: () -> PdfiumAndroidView, startPage: Int) {
    /** The page view of the version showing now: an edit, undo or redo replaces it (and closes the old one), so it is read afresh each time. */
    val view: PdfiumAndroidView get() = viewOf()
    // Android's UI dispatcher carries the frame clock that glides (scroll to a match, fling, double-tap zoom) need
    private val scope = CoroutineScope(SupervisorJob() + androidx.compose.ui.platform.AndroidUiDispatcher.Main)
    val pageCount = view.pageCount

    /** Goes up after every edit, undo or redo: pages are drawn again, and the old picture of a page stays until its new one is ready (no blank flash). */
    var version by mutableIntStateOf(0); private set

    /** Call after the document changed with the same page count and sizes (otherwise OpenFile makes a new ReaderState). */
    fun changed() { old += base.keys; links.clear(); version++; drawn++ }

    /** Pages whose picture is from before the last change. */
    private val old = HashSet<Int>()
    /** Page [i] shows the newest version, sharp parts included. */
    fun upToDate(i: Int) = base.containsKey(i) && i !in old && (zoom <= 1.05f || tiles[i]?.version == version)

    /** Runs [draw] on the current view; null when the view was closed under it by an edit (the new version draws on the next pass). */
    private suspend fun <T> onView(draw: (PdfiumAndroidView) -> T): T? = withContext(Dispatchers.IO) {
        try { draw(view) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (e is IllegalStateException || e is NullPointerException) null else throw e }
    }

    // ---- layout ----
    var viewportW by mutableIntStateOf(0); private set
    var viewportH by mutableIntStateOf(0); private set
    var zoom by mutableFloatStateOf(1f); private set
    var scrollX by mutableFloatStateOf(0f); private set
    var scrollY by mutableFloatStateOf(0f); private set
    var margin = 0f; private set
    var pageW = 0f; private set
    var top = 0f; private set
    private var bottomPad = 0f
    private var gap = 0f
    val tops = FloatArray(pageCount)
    val heights = FloatArray(pageCount)
    var contentH = 0f; private set
    private var pending: Int? = startPage
    /** Changes whenever a drawn page or tile arrives, so the page canvas draws again. */
    var drawn by mutableIntStateOf(0); private set

    fun layout(w: Int, h: Int, marginPx: Float, gapPx: Float, topPx: Float, bottomPx: Float) {
        if (w <= 0 || h <= 0) return
        if (w == viewportW && h == viewportH && topPx == top && bottomPx == bottomPad && marginPx == margin) return
        val keep = if (viewportW > 0) currentPage else null
        viewportW = w; viewportH = h; margin = marginPx; gap = gapPx; top = topPx; bottomPad = bottomPx
        pageW = w - 2 * marginPx
        var y = topPx
        for (i in 0 until pageCount) {
            val s = view.pageSize(i)
            tops[i] = y; heights[i] = pageW * s.heightPt / s.widthPt
            y += heights[i] + gapPx
        }
        contentH = y - gapPx + bottomPx
        val target = pending ?: keep
        pending = null
        if (target != null) jumpTo(target) else clamp()
        startDrawing()
    }

    private fun maxX() = maxOf(0f, viewportW * zoom - viewportW)
    private fun maxY() = maxOf(0f, contentH * zoom - viewportH)
    private fun clamp() { scrollX = scrollX.coerceIn(0f, maxX()); scrollY = scrollY.coerceIn(0f, maxY()) }

    /** The page under the middle of the screen. */
    val currentPage: Int get() {
        if (viewportH == 0 || pageCount == 0) return pending ?: 0
        val yc = (scrollY + viewportH / 2f) / zoom
        var lo = 0; var hi = pageCount - 1
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (tops[mid] - gap / 2 <= yc) lo = mid else hi = mid - 1 }
        return lo
    }

    /** The page that shows most completely (the first of them when several show whole): where to stay when the pages are laid out again. */
    val mostShown: Int get() {
        if (viewportH == 0 || pageCount == 0) return currentPage
        val a = (scrollY + top) / zoom; val b = (scrollY + viewportH) / zoom
        return visible().maxByOrNull { i -> (minOf(b, tops[i] + heights[i]) - maxOf(a, tops[i])) / heights[i] } ?: currentPage
    }

    /** The pages at least partly on screen. */
    fun visible(): IntRange {
        if (viewportH == 0 || pageCount == 0) return IntRange.EMPTY
        val a = scrollY / zoom; val b = (scrollY + viewportH) / zoom
        var first = currentPage; var last = first
        while (first > 0 && tops[first - 1] + heights[first - 1] > a) first--
        while (first < pageCount - 1 && tops[first] + heights[first] < a) first++
        while (last < pageCount - 1 && tops[last + 1] < b) last++
        return first..last
    }

    // ---- moving ----
    private var motion: Job? = null

    fun stop() { motion?.cancel(); motion = null }

    fun panBy(dx: Float, dy: Float) { scrollX = (scrollX - dx).coerceIn(0f, maxX()); scrollY = (scrollY - dy).coerceIn(0f, maxY()) }

    /** Pinch: [factor] times the zoom, keeping the point under the fingers ([cx], [cy] on screen) still. Zoom stays 1 to 5. */
    fun zoomBy(factor: Float, cx: Float, cy: Float) {
        val z2 = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val bx = (scrollX + cx) / zoom; val by = (scrollY + cy) / zoom
        zoom = z2
        scrollX = (bx * z2 - cx).coerceIn(0f, maxX()); scrollY = (by * z2 - cy).coerceIn(0f, maxY())
    }

    fun fling(vx: Float, vy: Float, decay: DecayAnimationSpec<Float>) {
        stop()
        motion = scope.launch {
            launch { var last = 0f; AnimationState(0f, vx).animateDecay(decay) { panBy(value - last, 0f); last = value } }
            var last = 0f
            AnimationState(0f, vy).animateDecay(decay) { panBy(0f, value - last); last = value }
        }
    }

    /** Double tap: zoom in to 2.5 around the tap, or back to the whole width. */
    fun toggleZoom(at: Offset, reduceMotion: Boolean) {
        stop()
        val to = if (zoom < 1.5f) 2.5f else 1f
        if (reduceMotion) { zoomBy(to / zoom, at.x, at.y); return }
        motion = scope.launch {
            var cur = zoom
            animate(cur, to, animationSpec = tween(LeafMotion.base, easing = LeafMotion.standardEasing)) { v, _ -> zoomBy(v / cur, at.x, at.y); cur = v }
        }
    }

    private fun jumpTo(page: Int, frac: Float? = null, fracX: Float? = null) {
        val i = page.coerceIn(0, pageCount - 1)
        scrollY = if (frac == null) tops[i] * zoom - top else (tops[i] + frac * heights[i]) * zoom - viewportH / 3f
        if (fracX != null && zoom > 1f) scrollX = (margin + fracX * pageW) * zoom - viewportW / 2f
        clamp()
    }

    /** Shows [page] (its top, or the spot [frac] down it), gliding when it is near and motion is allowed. */
    fun goToPage(page: Int, frac: Float? = null, fracX: Float? = null, reduceMotion: Boolean = false) {
        if (viewportH == 0) { pending = page; return }
        stop()
        val fromY = scrollY; val fromX = scrollX
        jumpTo(page, frac, fracX)
        val toY = scrollY; val toX = scrollX
        if (reduceMotion || abs(toY - fromY) > viewportH * 3) return
        scrollY = fromY; scrollX = fromX
        motion = scope.launch {
            animate(0f, 1f, animationSpec = tween(LeafMotion.base, easing = LeafMotion.standardEasing)) { t, _ ->
                scrollY = fromY + (toY - fromY) * t; scrollX = fromX + (toX - fromX) * t
            }
        }
    }

    /** Where a point on screen is on a page: the page and fractions across and down it, or null between pages. */
    fun pageAt(p: Offset): Triple<Int, Float, Float>? {
        val bx = (scrollX + p.x) / zoom; val by = (scrollY + p.y) / zoom
        for (i in visible()) {
            if (by in tops[i]..(tops[i] + heights[i]) && bx in margin..(margin + pageW)) return Triple(i, (bx - margin) / pageW, (by - tops[i]) / heights[i])
        }
        return null
    }

    // ---- drawing ----
    private val base = LinkedHashMap<Int, ImageBitmap>(16, 0.75f, true)
    private var baseWidth = 0
    val tiles = HashMap<Int, Tile>()
    fun pageImage(i: Int): ImageBitmap? = base[i]
    private var drawing: Job? = null

    private fun startDrawing() {
        val w = minOf(pageW.toInt(), MAX_BASE_WIDTH).coerceAtLeast(1)
        if (w != baseWidth) { base.clear(); baseWidth = w }
        if (drawing != null) return
        drawing = scope.launch {
            launch {
                snapshotFlow { Triple(visible(), baseWidth, version) }.collectLatest { (range, width) ->
                    if (range.isEmpty()) return@collectLatest
                    val wanted = range.toList() + listOf(range.last + 1, range.first - 1, range.last + 2).filter { it in 0 until pageCount }
                    for (i in wanted) {
                        if (base.containsKey(i) && i !in old) { base[i]; continue }
                        val v = version
                        val b = onView { it.renderBitmap(i, width) } ?: continue
                        base[i] = b.asImageBitmap()
                        if (v == version) old -= i
                        trim(range)
                        drawn++
                    }
                }
            }
            launch {
                snapshotFlow { listOf(zoom, scrollX, scrollY, viewportW.toFloat(), viewportH.toFloat(), version.toFloat()) }.collectLatest { (z) ->
                    if (z <= 1.05f) { if (tiles.isNotEmpty()) { tiles.clear(); drawn++ }; return@collectLatest }
                    val v = version
                    delay(TILE_SETTLE_MS)
                    val made = HashMap<Int, Tile>()
                    for (i in visible()) {
                        val pw = pageW * z
                        val left = maxOf(0f, scrollX - margin * z).toInt()
                        val topPx = maxOf(0f, scrollY - tops[i] * z).toInt()
                        val right = minOf(pw, scrollX + viewportW - margin * z).toInt()
                        val bottom = minOf(heights[i] * z, scrollY + viewportH - tops[i] * z).toInt()
                        if (right - left < 2 || bottom - topPx < 2) continue
                        val b: Bitmap = onView { it.renderPart(i, pw, left, topPx, right - left, bottom - topPx) } ?: continue
                        made[i] = Tile(b.asImageBitmap(), z, left, topPx, v)
                    }
                    tiles.clear(); tiles.putAll(made); drawn++
                }
            }
        }
    }

    /** Keeps drawn pages under about [MAX_BASE_BYTES], dropping the least recently shown ones off screen first. */
    private fun trim(keep: IntRange) {
        var bytes = base.values.sumOf { it.width.toLong() * it.height * 4 }
        val it = base.entries.iterator()
        while (bytes > MAX_BASE_BYTES && it.hasNext()) {
            val e = it.next()
            if (e.key in keep) continue
            bytes -= e.value.width.toLong() * e.value.height * 4
            it.remove()
        }
    }

    /** Where page point ([fx], [fy]) (fractions of page [page]) is on screen now: the reverse of [pointOn]. */
    fun screenOf(page: Int, fx: Float, fy: Float): Offset = Offset((margin + fx * pageW) * zoom - scrollX, (tops[page] + fy * heights[page]) * zoom - scrollY)

    /** Where screen point [p] falls on page [page], in fractions of the page, kept on the page (a stroke that runs off the edge stays on it). */
    fun pointOn(page: Int, p: Offset): Pair<Float, Float> {
        val bx = (scrollX + p.x) / zoom; val by = (scrollY + p.y) / zoom
        return ((bx - margin) / pageW).coerceIn(0f, 1f) to ((by - tops[page]) / heights[page]).coerceIn(0f, 1f)
    }

    // ---- words on a page (for highlighting), kept for the version showing ----
    private val charCache = HashMap<Int, leaf.pdf.PageChars>()
    private var charVersion = -1

    /** The characters of page [i] and their boxes, or null when the page has none (a picture of text). */
    suspend fun chars(i: Int): leaf.pdf.PageChars? {
        if (charVersion != version) { charCache.clear(); charVersion = version }
        charCache[i]?.let { return it }
        val v = version
        val c = onView { it.chars(i) } ?: return null
        if (v == version) charCache[i] = c
        return c.takeIf { it.codes.isNotEmpty() }
    }

    /** Page width over height, for finding the nearest letter under a finger. */
    fun aspect(i: Int) = pageW / heights[i]

    // ---- links ----
    private val links = HashMap<Int, List<PageLink>>()

    /** The link at a point on screen, if there is one (a little slack around small links for fingers). */
    suspend fun linkAt(p: Offset, slackPx: Float): PageLink? {
        val (i, fx, fy) = pageAt(p) ?: return null
        val list = links[i] ?: withContext(Dispatchers.IO) { view.links(i) }.also { links[i] = it }
        val sx = slackPx / (pageW * zoom); val sy = slackPx / (heights[i] * zoom)
        return list.firstOrNull { fx in (it.left - sx)..(it.right + sx) && fy in (it.top - sy)..(it.bottom + sy) }
    }

    // ---- search ----
    var query by mutableStateOf(""); private set
    var hits by mutableStateOf<List<Hit>>(emptyList()); private set
    var current by mutableIntStateOf(-1); private set
    /** Pages searched so far, and pages that had no text at all (pictures of text). */
    var searched by mutableIntStateOf(0); private set
    var noTextPages by mutableIntStateOf(0); private set
    var searching by mutableStateOf(false); private set
    private var searchJob: Job? = null

    fun search(q: String, reduceMotion: Boolean) {
        searchJob?.cancel()
        query = q; hits = emptyList(); current = -1; searched = 0; noTextPages = 0
        if (q.isBlank()) { searching = false; drawn++; return }
        searching = true
        searchJob = scope.launch {
            val from = currentPage
            val order = (from until pageCount) + (0 until from) // from here to the end, then the start
            val found = ArrayList<Hit>()
            for (i in order) {
                val r = withContext(Dispatchers.IO) { view.search(i, q) }
                if (!r.hasText) noTextPages++
                if (r.matches.isNotEmpty()) {
                    found += r.matches.map { Hit(i, it) }
                    hits = found.sortedWith(compareBy({ it.page }, { it.match.rects.firstOrNull()?.top ?: 0f }))
                    if (current < 0) goToHit(hits.indexOfFirst { it.page == i }, reduceMotion)
                    else current = hits.indexOf(shownHit).coerceAtLeast(0)
                    drawn++
                }
                searched++
            }
            searching = false
        }
    }

    private var shownHit: Hit? = null

    fun goToHit(k: Int, reduceMotion: Boolean) {
        if (hits.isEmpty()) return
        current = ((k % hits.size) + hits.size) % hits.size
        val h = hits[current]; shownHit = h
        val r = h.match.rects.firstOrNull()
        goToPage(h.page, r?.top, r?.let { (it.left + it.right) / 2 }, reduceMotion)
        drawn++
    }

    fun endSearch() { searchJob?.cancel(); query = ""; hits = emptyList(); current = -1; searching = false; shownHit = null; drawn++ }

    fun dispose() { scope.cancel(); base.clear(); tiles.clear() }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 5f
        const val MAX_BASE_WIDTH = 1600
        const val MAX_BASE_BYTES = 96L shl 20
        const val TILE_SETTLE_MS = 140L
    }
}
