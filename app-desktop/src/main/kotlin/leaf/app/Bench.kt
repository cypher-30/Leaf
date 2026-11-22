package leaf.app

import leaf.pdf.jvm.Pdf
import java.io.File

/**
 * Engine timings for the performance thresholds: `:app-desktop:bench -Ppdf=<file>`. Prints plain lines, one run per call.
 * Open = read file, start PDFium, read every page size. Renders are LEAF_BENCH_W (default 1000) px wide, one at a time on the PDFium thread.
 */
fun main(args: Array<String>) {
    val file = File(args[0])
    val rt = Runtime.getRuntime()
    val w = System.getenv("LEAF_BENCH_W")?.toInt() ?: 1000
    fun usedMb() = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
    println("file ${file.name} ${file.length() / (1024 * 1024)} MB, max heap ${rt.maxMemory() / (1024 * 1024)} MB")

    println("process at start: ${processMemory()}")
    val t0 = System.nanoTime()
    val doc = try { Pdf.open(file) } catch (e: Throwable) { println("OPEN FAILED: ${e::class.simpleName}: ${e.message}"); return }
    val openMs = (System.nanoTime() - t0) / 1e6
    val v = doc.view
    println("open: %.0f ms, %d pages".format(openMs, v.pageCount))

    val t1 = System.nanoTime()
    v.render(0, w)
    println("first page render (cold): %.0f ms; open + first page: %.0f ms".format((System.nanoTime() - t1) / 1e6, (System.nanoTime() - t0) / 1e6))

    val n = minOf(v.pageCount, 60)
    val times = DoubleArray(n)
    for (i in 0 until n) { val s = System.nanoTime(); v.render(i, w); times[i] = (System.nanoTime() - s) / 1e6 }
    val sorted = times.sorted()
    println("render %d pages: median %.1f ms, p95 %.1f ms, max %.1f ms, within 16.7 ms: %d%%".format(
        n, sorted[n / 2], sorted[(n * 95 / 100).coerceAtMost(n - 1)], sorted.last(), times.count { it <= 16.7 } * 100 / n))

    // What a page costs before it can be drawn in the reader: PDFium's picture plus the conversion to a screen picture
    val shown = DoubleArray(n)
    for (i in 0 until n) { val s = System.nanoTime(); v.render(i, w).toImageBitmap(); shown[i] = (System.nanoTime() - s) / 1e6 }
    val ss = shown.sorted()
    println("render + screen picture %d pages: median %.1f ms, p95 %.1f ms, max %.1f ms".format(n, ss[n / 2], ss[(n * 95 / 100).coerceAtMost(n - 1)], ss.last()))

    System.gc()
    println("heap in use after: ${usedMb()} MB; process: ${processMemory()}")

    // Edits write a whole new snapshot file; Save a copy goes to a temp folder so the test file is never changed.
    fun timed(label: String, f: () -> Unit) { val s = System.nanoTime(); f(); println("%s: %.0f ms".format(label, (System.nanoTime() - s) / 1e6)) }
    timed("rotate one page") { doc.rotatePage(0, 90) }
    timed("render page 1 after the edit") { doc.view.render(0, w) }
    timed("undo") { doc.undo() }
    timed("redo") { doc.redo() }
    val out = java.nio.file.Files.createTempDirectory("leaf-bench").toFile()
    timed("save a copy") { doc.saveCopy(File(out, "copy.pdf")) }
    println("heap in use after edits: ${usedMb()} MB")
    doc.close()
    out.deleteRecursively()
}

/** Working set and private memory of this process, read with PowerShell (Windows only; this is a measuring tool). */
private fun processMemory(): String {
    val pid = ProcessHandle.current().pid()
    val p = ProcessBuilder("powershell", "-NoProfile", "-Command", "\$p = Get-Process -Id $pid; '{0} {1}' -f [int](\$p.WorkingSet64/1MB), [int](\$p.PrivateMemorySize64/1MB)").start()
    val (ws, priv) = p.inputStream.bufferedReader().readText().trim().split(" ")
    return "working set $ws MB, private $priv MB"
}
