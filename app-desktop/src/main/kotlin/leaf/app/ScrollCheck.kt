package leaf.app

import java.io.File
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Fast-scroll check in the real app window: opens a PDF, jumps through it the way a fast scroll does, stops on a page, and times
 * how long until that page has been rendered. `:app-desktop:scrollCheck -Ppdf=<file>`. The window is visible for a few seconds;
 * no keys or clicks are sent: the jumps are state changes made on the UI thread, which is how real input arrives.
 * The Pages panel is open too, so thumbnails compete exactly as they do in the app.
 */
fun main(args: Array<String>) {
    val pdf = File(args[0])
    val target = args.getOrNull(1)?.toInt() ?: 100
    thread(isDaemon = true) {
        var state: AppState? = null
        leafStateHook = { state = it }
        repeat(100) { if (state == null) Thread.sleep(100) }
        val s = state ?: run { println("FAIL: the app never started"); exitProcess(2) }
        fun ui(f: () -> Unit) = SwingUtilities.invokeAndWait(f)
        ui { s.open(pdf) }
        Thread.sleep(2500) // let page 1 and the first thumbnails render
        val settled = s.renderQueue.renderedKeys.size

        val scrollStart = System.nanoTime()
        var jumps = 0
        for (i in 0 until target step 2) { ui { s.goToPage(i) }; jumps++; Thread.sleep(10) }
        ui { s.goToPage(target) }
        val stop = System.nanoTime()

        fun pageSized(k: String) = k.split(":")[2].toInt() > 400
        fun mainRendered() = s.renderQueue.renderedKeys.any { k -> k.split(":").let { it[1].toInt() == target && pageSized(k) } }
        while (!mainRendered() && System.nanoTime() - stop < 60_000_000_000L) Thread.sleep(10)
        val ready = maxOf(0.0, (System.nanoTime() - stop) / 1e6)
        Thread.sleep(1500) // let look-ahead and thumbnails finish so the counts are complete
        val keys = s.renderQueue.renderedKeys.drop(settled)
        val big = keys.count { pageSized(it) }
        println("pages jumped through: $jumps in ${(stop - scrollStart) / 1_000_000} ms, then stopped on page ${target + 1} (the app reports page ${s.currentPage + 1})")
        println("page ${target + 1} rendered ${"%.0f".format(ready)} ms after stopping")
        println("renders executed since the scroll began: ${keys.size} (page-size $big, thumbnail-size ${keys.size - big}); still waiting: ${s.renderQueue.pendingCount}")
        println("${if (ready < 1500) "PASS" else "SLOW"}: stopped page ready in under 1.5 s")
        exitProcess(if (ready < 1500) 0 else 1)
    }
    leafApplication(emptyArray(), recent = null, splash = false) { leafStateHook(it) }
}
