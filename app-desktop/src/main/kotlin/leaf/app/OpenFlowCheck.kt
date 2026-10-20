package leaf.app

import java.awt.Frame
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Regression check for "I chose a PDF and nothing happened": starts the real app with no PDF, then, from another thread,
 * does what the file picker does (state.open on the chosen file) and reads the real window title.
 * `:app-desktop:openFlowCheck -Ppdf=<file>`. Shows the window for a couple of seconds; sends no keys or clicks.
 */
fun main(args: Array<String>) {
    val pdf = File(args[0])
    thread(isDaemon = true) {
        var state: AppState? = null
        leafStateHook = { state = it }
        // Wait for the app to start.
        repeat(100) { if (state != null) return@repeat; Thread.sleep(100) }
        Thread.sleep(1500)
        val s = state ?: run { println("FAIL: the app never started"); exitProcess(2) }
        javax.swing.SwingUtilities.invokeAndWait { s.open(pdf) } // same call the Open a PDF button makes
        Thread.sleep(2500)
        val title = Frame.getFrames().firstOrNull { it.isVisible }?.title
        val ok = title == "${pdf.name} - Leaf"
        println(if (ok) "PASS: window title is '$title' after choosing the PDF" else "FAIL: window title is '$title' after choosing the PDF (the opened file was lost)")
        exitProcess(if (ok) 0 else 1)
    }
    leafApplication(emptyArray(), recent = null, splash = false) { leafStateHook(it) }
}

internal var leafStateHook: (AppState) -> Unit = {}
