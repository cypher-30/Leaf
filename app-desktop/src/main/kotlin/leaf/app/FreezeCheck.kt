package leaf.app

import java.io.File
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * How long is the window frozen during an edit? Runs the real app window, rotates a page of a big PDF, and watches the UI thread
 * with a 5 ms heartbeat: the largest gap between beats is the freeze. `:app-desktop:freezeCheck -Ppdf=<file>`.
 * No keys or clicks are sent; the window is visible for a few seconds.
 */
fun main(args: Array<String>) {
    val pdf = File(args[0])
    thread(isDaemon = true) {
        var state: AppState? = null
        leafStateHook = { state = it }
        repeat(100) { if (state == null) Thread.sleep(100) }
        val s = state ?: run { println("FAIL: the app never started"); exitProcess(2) }
        fun ui(f: () -> Unit) = SwingUtilities.invokeAndWait(f)
        ui { s.open(pdf) }
        while (s.doc == null || s.busy != null) Thread.sleep(20)
        Thread.sleep(2500) // let page 1 render and the window settle

        var last = System.nanoTime()
        var worst = 0L
        var beats = 0
        lateinit var timer: Timer
        ui {
            timer = Timer(5) { val now = System.nanoTime(); worst = maxOf(worst, now - last); last = now; beats++ }
            last = System.nanoTime(); timer.start()
        }
        Thread.sleep(300) // baseline beats with nothing happening
        val baseline = worst; worst = 0
        val before = s.revision
        val t0 = System.nanoTime()
        ui { s.rotate() }
        val returned = (System.nanoTime() - t0) / 1_000_000
        while (s.revision == before || s.busy != null) Thread.sleep(5)
        val total = (System.nanoTime() - t0) / 1_000_000
        Thread.sleep(300)
        ui { timer.stop() }
        println("idle: largest UI-thread gap ${baseline / 1_000_000} ms")
        println("rotate: the call took $returned ms on the UI thread; the edit finished after $total ms")
        println("rotate: largest UI-thread gap (the freeze) ${worst / 1_000_000} ms")
        exitProcess(0)
    }
    leafApplication(emptyArray(), recent = null, splash = false) { leafStateHook(it) }
}
