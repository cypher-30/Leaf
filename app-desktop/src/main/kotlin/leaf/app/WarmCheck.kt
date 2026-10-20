package leaf.app

import leaf.pdf.jvm.Pdf
import java.io.File

/** One fresh JVM: how long the first open and first page take, with or without the splash-time warm-up first. args = pdf warm(yes|no). */
fun main(args: Array<String>) {
    if (args[1] == "yes") { Pdf.warmUp() }
    val t0 = System.nanoTime()
    Pdf.open(File(args[0])).use { d -> d.view.render(0, 1000) }
    println("first open + first page, warm-up=${args[1]}: ${(System.nanoTime() - t0) / 1_000_000} ms")
}
