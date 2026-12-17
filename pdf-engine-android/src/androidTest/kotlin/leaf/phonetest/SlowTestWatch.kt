package leaf.phonetest

import android.util.Log
import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * Writes where every thread is to the phone's log (tag LeafSlowTest) when one test has run longer than [LIMIT_MS], and again every
 * [LIMIT_MS] after that, so a test that waits forever on the phone shows what it waits for. Registered as the runner's listener.
 */
class SlowTestWatch : RunListener() {
    @Volatile private var current: Description? = null
    @Volatile private var since = 0L

    init {
        Thread({
            while (true) {
                Thread.sleep(5_000)
                val d = current ?: continue
                val ran = System.currentTimeMillis() - since
                if (ran < LIMIT_MS) continue
                Log.w(TAG, "${d.displayName} has run ${ran / 1000} s. Threads:")
                for ((t, stack) in Thread.getAllStackTraces()) {
                    if (stack.isEmpty()) continue
                    Log.w(TAG, "  ${t.name} (${t.state})")
                    stack.take(25).forEach { Log.w(TAG, "    at $it") }
                }
                since = System.currentTimeMillis() // next report after another LIMIT_MS
            }
        }, "slow-test-watch").apply { isDaemon = true; start() }
    }

    override fun testStarted(description: Description) { current = description; since = System.currentTimeMillis() }
    override fun testFinished(description: Description) { current = null }

    companion object {
        const val TAG = "LeafSlowTest"
        const val LIMIT_MS = 45_000L
    }
}
