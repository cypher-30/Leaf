import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.Future

// Spike 1: render and scroll speed. PDFium (through the JNI bridge of the nucleus binding, called by reflection
// because the binding keeps it internal) versus PDFBox's own renderer. Memory is read from the JVM and the OS.

object Pdfium {
    private val loader = Class.forName("dev.nucleusframework.pdfium.jvm.PdfiumLibraryLoader")
    private val bridge = Class.forName("dev.nucleusframework.pdfium.jvm.PdfiumBridge")
    private val bridgeObj = bridge.getField("INSTANCE").get(null)
    init {
        val l = loader.getField("INSTANCE").get(null)
        loader.getMethod("ensureLoaded").invoke(l)
    }
    private fun m(name: String, vararg t: Class<*>) = bridge.getMethod(name, *t)
    private val open = m("nOpenDocument", ByteArray::class.java, String::class.java)
    private val count = m("nGetPageCount", Long::class.java)
    private val load = m("nLoadPage", Long::class.java, Int::class.java)
    private val pw = m("nGetPageWidth", Long::class.java)
    private val ph = m("nGetPageHeight", Long::class.java)
    private val closeP = m("nClosePage", Long::class.java)
    private val closeD = m("nCloseDocument", Long::class.java)
    private val render = m("nRenderPage", Long::class.java, ByteBuffer::class.java, Int::class.java, Int::class.java, Boolean::class.java)
    private val text = m("nGetPageText", Long::class.java)
    private val lastErr = m("nGetLastError")
    fun lastError() = lastErr.invoke(bridgeObj) as Int
    private val alloc = m("nAllocBuffer", ByteArray::class.java)
    private val free = m("nFreeBuffer", Long::class.java)
    private val openMem = m("nOpenDocumentFromMemory", Long::class.java, Long::class.java, String::class.java)
    fun open(b: ByteArray): Long = open.invoke(bridgeObj, b, null) as Long
    fun allocBuffer(b: ByteArray): Long = alloc.invoke(bridgeObj, b) as Long
    fun freeBuffer(a: Long) { free.invoke(bridgeObj, a) }
    fun openMemory(addr: Long, size: Long): Long = openMem.invoke(bridgeObj, addr, size, null) as Long
    fun pages(d: Long) = count.invoke(bridgeObj, d) as Int
    fun page(d: Long, i: Int) = load.invoke(bridgeObj, d, i) as Long
    fun width(p: Long) = pw.invoke(bridgeObj, p) as Float
    fun height(p: Long) = ph.invoke(bridgeObj, p) as Float
    fun closePage(p: Long) { closeP.invoke(bridgeObj, p) }
    fun close(d: Long) { closeD.invoke(bridgeObj, d) }
    fun render(p: Long, buf: ByteBuffer, w: Int, h: Int) = render.invoke(bridgeObj, p, buf, w, h, true) as Boolean
    fun text(p: Long) = text.invoke(bridgeObj, p) as String?
}

fun heapMb(): Long { val r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) / (1024 * 1024) }
fun pct(v: List<Double>, p: Double) = v.sorted()[((v.size - 1) * p).toInt()]

fun benchPdfium(file: File, widthPx: Int, label: String) {
    System.gc()
    val m0 = heapMb()
    val t0 = System.nanoTime()
    val bytes = file.readBytes()
    val tRead = (System.nanoTime() - t0) / 1e6
    val t1 = System.nanoTime()
    val doc = Pdfium.open(bytes)
    val tOpen = (System.nanoTime() - t1) / 1e6
    val n = Pdfium.pages(doc)
    val t2 = System.nanoTime()
    val p0 = Pdfium.page(doc, 0)
    val h0 = (widthPx * Pdfium.height(p0) / Pdfium.width(p0)).toInt()
    val buf0 = ByteBuffer.allocateDirect(widthPx * h0 * 4).order(ByteOrder.nativeOrder())
    Pdfium.render(p0, buf0, widthPx, h0); Pdfium.closePage(p0)
    val tFirst = (System.nanoTime() - t2) / 1e6
    println("[$label] pages=$n file=${file.length() / (1024 * 1024)} MB  read=${"%.0f".format(tRead)} ms  open=${"%.0f".format(tOpen)} ms  first page render=${"%.0f".format(tFirst)} ms  => first page visible after ${"%.0f".format(tRead + tOpen + tFirst)} ms")
    // sequential render of up to 60 pages
    val times = ArrayList<Double>()
    val lim = minOf(n, 60)
    for (i in 0 until lim) {
        val t = System.nanoTime()
        val p = Pdfium.page(doc, i)
        val h = (widthPx * Pdfium.height(p) / Pdfium.width(p)).toInt()
        val b = ByteBuffer.allocateDirect(widthPx * h * 4).order(ByteOrder.nativeOrder())
        Pdfium.render(p, b, widthPx, h); Pdfium.closePage(p)
        times += (System.nanoTime() - t) / 1e6
    }
    println("[$label] sequential $lim pages @${widthPx}px: median=${"%.1f".format(pct(times, .5))} ms p95=${"%.1f".format(pct(times, .95))} ms max=${"%.1f".format(times.max())} ms (60 fps frame = 16.7 ms)")
    // text extraction speed (search needs it)
    if (label.startsWith("text")) {
        val t = System.nanoTime(); var chars = 0
        for (i in 0 until n) { val p = Pdfium.page(doc, i); chars += Pdfium.text(p)?.length ?: 0; Pdfium.closePage(p) }
        println("[$label] text of all $n pages: ${"%.0f".format((System.nanoTime() - t) / 1e6)} ms, $chars chars")
    }
    println("[$label] heap after open+render: ${heapMb()} MB (was $m0 MB)")
    Pdfium.close(doc)
}

fun parallelRender(file: File, widthPx: Int, threads: Int) {
    val bytes = file.readBytes()
    val addr = Pdfium.allocBuffer(bytes)           // one native copy shared by every handle, as the binding does
    // the binding's rule: one handle per dedicated single-thread executor; a handle is only ever used from its own thread
    val execs = List(threads) { Executors.newSingleThreadExecutor() }
    val docs = execs.map { it.submit<Long> { Pdfium.openMemory(addr, bytes.size.toLong()) }.get() }
    val n = execs[0].submit<Int> { Pdfium.pages(docs[0]) }.get()
    if (n == 0) { println("[parallel x$threads ${file.name}] open from shared buffer FAILED: lastError=${execs[0].submit<Int> { Pdfium.lastError() }.get()}"); execs.forEach { it.shutdown() }; return }
    val count = minOf(n, 120)
    val t = System.nanoTime()
    val fs = ArrayList<Future<*>>()
    for (i in 0 until count) {
        val k = i % threads
        fs += execs[k].submit {
            val p = Pdfium.page(docs[k], i)
            val h = (widthPx * Pdfium.height(p) / Pdfium.width(p)).toInt()
            val b = ByteBuffer.allocateDirect(widthPx * h * 4).order(ByteOrder.nativeOrder())
            Pdfium.render(p, b, widthPx, h); Pdfium.closePage(p)
        }
    }
    fs.forEach { it.get() }
    val ms = (System.nanoTime() - t) / 1e6
    println("[parallel x$threads ${file.name}] $count pages in ${"%.0f".format(ms)} ms = ${"%.1f".format(ms / count)} ms/page effective")
    docs.forEachIndexed { k, d -> execs[k].submit { Pdfium.close(d) }.get() }
    execs.forEach { it.shutdown() }; Pdfium.freeBuffer(addr)
}

fun benchPdfBox(file: File, widthPx: Int, label: String) {
    val t0 = System.nanoTime()
    Loader.loadPDF(file).use { doc ->
        val r = PDFRenderer(doc)
        val tOpen = (System.nanoTime() - t0) / 1e6
        val times = ArrayList<Double>()
        for (i in 0 until minOf(doc.numberOfPages, 20)) {
            val t = System.nanoTime()
            val scale = widthPx / doc.getPage(i).mediaBox.width
            r.renderImage(i, scale)
            times += (System.nanoTime() - t) / 1e6
        }
        println("[PDFBox $label] open=${"%.0f".format(tOpen)} ms, 20 pages @${widthPx}px: median=${"%.1f".format(pct(times, .5))} ms p95=${"%.1f".format(pct(times, .95))} ms")
    }
}

fun main(args: Array<String>) {
    println("JVM ${System.getProperty("java.version")}  cores=${Runtime.getRuntime().availableProcessors()}  maxHeap=${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB")
    val text = File("testdata/text300.pdf"); val scan = File("testdata/scan120.pdf")
    val w = 1000
    val n = args.firstOrNull { it.startsWith("t=") }?.substring(2)?.toInt()
    if (n != null) { parallelRender(scan, w, n); return }
    if (!args.contains("p")) { benchPdfium(text, w, "text300"); benchPdfium(scan, w, "scan120") }
    parallelRender(text, w, 4)
    benchPdfBox(text, w, "text300")
    benchPdfBox(scan, w, "scan120")
}
