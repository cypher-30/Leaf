package leaf.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** Who asked, most important first: pages on screen, pages just beyond the screen, thumbnails. */
enum class RenderPriority { Thumbnail, Ahead, Visible }

/**
 * Renders pages one at a time, most important first, and never renders a page nobody is waiting for any more.
 *
 * Why: PDFium renders on one thread, and a scanned page costs 60-100 ms. Scrolling fast used to queue a render for every page
 * that flew past, so the page you stopped on waited behind seconds of stale work. Here a request that is cancelled before it
 * starts (its page scrolled away) is simply dropped, and pages on screen always go before pre-fetch and thumbnails.
 * A render that has already started cannot be cancelled (it is a native call) but is short, and its result still goes to the cache.
 *
 * [cached] looks a key up in the cache; [work] renders it and stores it in the cache. Both run on the queue's own thread.
 */
class RenderQueue<T : Any>(
    scope: CoroutineScope,
    private val cached: (key: String) -> T?,
    private val work: (key: String, index: Int, widthPx: Int) -> T?,
) {
    private class Req<T>(val key: String, val index: Int, val widthPx: Int, var priority: RenderPriority, var seq: Long) {
        val result = CompletableDeferred<T?>()
        var waiters = 0
    }

    private val lock = Any()
    private val pending = ArrayList<Req<T>>()
    private var seq = 0L
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Keys in the order they were rendered; for tests and measuring only. */
    val renderedKeys: List<String> get() = synchronized(lock) { done.toList() }
    private val done = ArrayList<String>()

    val pendingCount: Int get() = synchronized(lock) { pending.size }

    init {
        val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "render-queue").apply { isDaemon = true } }.asCoroutineDispatcher()
        scope.launch(dispatcher) { for (signal in wake) drain() }
    }

    /** The most important request first; among equals, the one asked for first (so a screenful renders top to bottom). */
    private fun take(): Req<T>? = synchronized(lock) {
        val best = pending.minWithOrNull(compareByDescending<Req<T>> { it.priority }.thenBy { it.seq }) ?: return null
        pending.remove(best)
        best
    }

    private fun drain() {
        while (true) {
            val r = take() ?: return
            val out = cached(r.key) ?: try { work(r.key, r.index, r.widthPx) } catch (e: Exception) { null }
            synchronized(lock) { done += r.key }
            r.result.complete(out)
        }
    }

    /**
     * Waits for the rendered page. Cancelling the caller (the page left the screen) drops the request if it has not started.
     * Asking again for a key that is already waiting joins it, and raises its priority if the new ask is more important.
     */
    suspend fun request(key: String, index: Int, widthPx: Int, priority: RenderPriority): T? {
        val req = synchronized(lock) {
            val existing = pending.firstOrNull { it.key == key }
            val r = existing ?: Req<T>(key, index, widthPx, priority, ++seq).also { pending += it }
            if (priority > r.priority) r.priority = priority
            r.waiters++
            r
        }
        wake.trySend(Unit)
        try {
            return req.result.await()
        } catch (e: CancellationException) {
            synchronized(lock) { if (--req.waiters == 0) pending.remove(req) }
            throw e
        }
    }
}
