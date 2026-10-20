import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import leaf.app.RenderPriority
import leaf.app.RenderQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RenderQueueTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val gate = CountDownLatch(1)
    private val firstStarted = CountDownLatch(1)
    private val cache = HashMap<String, String>()

    /** "first" blocks the worker until [gate] opens, so everything else queues up behind it. */
    private val queue = RenderQueue<String>(
        scope,
        cached = { synchronized(cache) { cache[it] } },
        work = { key, _, _ -> if (key == "first") { firstStarted.countDown(); gate.await(5, TimeUnit.SECONDS) }; "img-$key" },
    )

    @AfterTest fun stop() { gate.countDown() }

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!cond()) { check(System.nanoTime() < end) { "timed out waiting for $what" }; Thread.sleep(5) }
    }

    /** Starts the worker on "first" and returns once it is busy rendering it, so later requests queue. */
    private fun CoroutineScope.blockWorker(): Job {
        val j = scope.launch { queue.request("first", 0, 100, RenderPriority.Visible) }
        check(firstStarted.await(5, TimeUnit.SECONDS)) { "the worker never started 'first'" }
        return j
    }

    /** Launches the request and gives it a moment to reach the queue, so requests are queued in the order they are asked (launch order alone is not guaranteed on a busy machine). */
    private fun CoroutineScope.ask(key: String, p: RenderPriority, index: Int = 1) = scope.launch { queue.request(key, index, 100, p) }.also { Thread.sleep(30) }

    @Test fun onScreenPagesGoBeforePrefetchAndThumbnails() = runBlocking {
        val first = blockWorker()
        val jobs = listOf(ask("thumb", RenderPriority.Thumbnail), ask("ahead", RenderPriority.Ahead), ask("v1", RenderPriority.Visible), ask("v2", RenderPriority.Visible))
        waitUntil("4 pending") { queue.pendingCount == 4 }
        gate.countDown()
        (jobs + first).forEach { it.join() }
        assertEquals(listOf("first", "v1", "v2", "ahead", "thumb"), queue.renderedKeys)
    }

    /** The reported defect: flying past 100 pages used to render all 100 before the page you stopped on. */
    @Test fun pagesScrolledPastBeforeTheyStartAreNeverRendered() = runBlocking {
        val first = blockWorker()
        val stale = (1..100).map { ask("stale$it", RenderPriority.Visible, it) }
        waitUntil("100 pending") { queue.pendingCount == 100 }
        stale.forEach { it.cancelAndJoin() } // the user scrolled on
        assertEquals(0, queue.pendingCount, "cancelled requests are dropped from the queue")
        val now = ask("current", RenderPriority.Visible)
        waitUntil("current pending") { queue.pendingCount == 1 }
        gate.countDown()
        now.join(); first.join()
        assertEquals(listOf("first", "current"), queue.renderedKeys)
    }

    @Test fun aKeyAlreadyInTheCacheIsNotRenderedAgain() = runBlocking {
        synchronized(cache) { cache["hit"] = "from-cache" }
        gate.countDown()
        assertEquals("from-cache", queue.request("hit", 1, 100, RenderPriority.Visible))
        assertEquals("img-miss", queue.request("miss", 1, 100, RenderPriority.Visible))
    }

    @Test fun twoWaitersShareOneRenderAndOneCancelDoesNotStarveTheOther() = runBlocking {
        val first = blockWorker()
        val a = scope.async { queue.request("shared", 1, 100, RenderPriority.Visible) }
        val b = scope.async { queue.request("shared", 1, 100, RenderPriority.Visible) }
        waitUntil("shared pending") { queue.pendingCount == 1 }
        a.cancelAndJoin()
        assertEquals(1, queue.pendingCount, "the other waiter keeps it alive")
        gate.countDown()
        assertEquals("img-shared", b.await())
        first.join()
        assertEquals(1, queue.renderedKeys.count { it == "shared" })
    }

    @Test fun askingAgainMoreImportantlyRaisesAnExistingRequest() = runBlocking {
        val first = blockWorker()
        val thumb = ask("page", RenderPriority.Thumbnail)
        val ahead = ask("ahead", RenderPriority.Ahead)
        waitUntil("2 pending") { queue.pendingCount == 2 }
        val visible = ask("page", RenderPriority.Visible) // the same page is now on screen
        Thread.sleep(50)
        gate.countDown()
        listOf(first, thumb, ahead, visible).forEach { it.join() }
        assertEquals(listOf("first", "page", "ahead"), queue.renderedKeys)
    }

    @Test fun aFailedRenderGivesNullAndTheQueueKeepsGoing() = runBlocking {
        val q = RenderQueue<String>(scope, cached = { null }, work = { k, _, _ -> if (k == "bad") error("boom") else "ok-$k" })
        assertNull(q.request("bad", 1, 100, RenderPriority.Visible))
        assertEquals("ok-good", q.request("good", 1, 100, RenderPriority.Visible))
        assertTrue(q.renderedKeys.containsAll(listOf("bad", "good")))
        assertFalse(q.pendingCount > 0)
    }
}
