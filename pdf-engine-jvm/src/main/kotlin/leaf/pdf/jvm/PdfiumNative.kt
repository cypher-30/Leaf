package leaf.pdf.jvm

import java.nio.ByteBuffer

/**
 * Thin wrapper over the JNI bridge shipped inside the nucleus PDFium binding. The binding keeps the bridge
 * internal, so it is called by reflection (found in spike 1). One place only: if the binding changes, only this
 * file changes. Every call must come from the same thread (see [PdfiumView]).
 */
internal object PdfiumNative {
    private val bridge = Class.forName("dev.nucleusframework.pdfium.jvm.PdfiumBridge")
    private val obj = bridge.getField("INSTANCE").get(null)

    init {
        val loader = Class.forName("dev.nucleusframework.pdfium.jvm.PdfiumLibraryLoader")
        loader.getMethod("ensureLoaded").invoke(loader.getField("INSTANCE").get(null))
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
    private val initForm = m("nInitFormEnv", Long::class.java)
    private val closeForm = m("nCloseFormEnv", Long::class.java)
    private val renderAddr = m("nRenderPageToAddress", Long::class.java, Long::class.java, Long::class.java, Int::class.java, Int::class.java, Int::class.java)
    private val countChars = m("nCountPageChars", Long::class.java)
    private val extractChars = m("nExtractCharBoxes", Long::class.java, IntArray::class.java, FloatArray::class.java)
    private val countLinks = m("nCountPageLinks", Long::class.java, Long::class.java)
    private val extractLinks = m(
        "nExtractPageLinks", Long::class.java, Long::class.java,
        FloatArray::class.java, Array<String>::class.java, IntArray::class.java, BooleanArray::class.java,
    )

    /** Native scratch memory for address rendering. Unsafe avoids the --add-opens a DirectBuffer address would need. */
    private val unsafe: sun.misc.Unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        .also { it.isAccessible = true }.get(null) as sun.misc.Unsafe

    private val openMem = m("nOpenDocumentFromMemory", Long::class.java, Long::class.java, String::class.java)
    private val bufferAddressOffset = unsafe.objectFieldOffset(java.nio.Buffer::class.java.getDeclaredField("address"))

    /** Open from native memory at [addr], [len] bytes, without copying (PDFium reads in place; the memory must outlive the document). */
    fun openMemory(addr: Long, len: Long): Long = openMem.invoke(obj, addr, len, null) as Long
    /** Native address of a direct or mapped buffer. */
    fun addressOf(b: java.nio.ByteBuffer): Long = unsafe.getLong(b, bufferAddressOffset)
    /** Unmap a mapped buffer now. Only after the document that reads it is closed: PDFium reading unmapped memory crashes the JVM. */
    fun unmap(b: java.nio.ByteBuffer) { unsafe.invokeCleaner(b) }

    /** FPDF_ANNOT: draw annotations, which includes form widgets when a form environment is passed. */
    private const val FPDF_ANNOT = 1
    private const val FPDF_REVERSE_BYTE_ORDER = 0x10

    /** A link as PDFium reports it: box in PDF user space (left, bottom, right, top). */
    class RawLink(val left: Float, val bottom: Float, val right: Float, val top: Float, val uri: String?, val destPage: Int, val isWeb: Boolean)

    fun open(bytes: ByteArray): Long = open.invoke(obj, bytes, null) as Long
    fun pageCount(d: Long) = count.invoke(obj, d) as Int
    fun loadPage(d: Long, i: Int) = load.invoke(obj, d, i) as Long
    fun width(p: Long) = pw.invoke(obj, p) as Float
    fun height(p: Long) = ph.invoke(obj, p) as Float
    fun closePage(p: Long) { closeP.invoke(obj, p) }
    fun closeDoc(d: Long) { closeD.invoke(obj, d) }
    fun render(p: Long, buf: ByteBuffer, w: Int, h: Int) = render.invoke(obj, p, buf, w, h, true) as Boolean
    fun text(p: Long) = text.invoke(obj, p) as String?

    fun initForm(d: Long) = initForm.invoke(obj, d) as Long
    /** Must be called before [closeDoc] for the same document. */
    fun closeForm(f: Long) { closeForm.invoke(obj, f) }

    /**
     * Render with the form environment so form fields are drawn. Returns bytes in R,G,B,A order (the contract of
     * PageBitmap), written in that order by PDFium itself.
     */
    fun renderWithForm(p: Long, form: Long, w: Int, h: Int): ByteArray? {
        val size = w.toLong() * h * 4
        val addr = unsafe.allocateMemory(size)
        try {
            unsafe.setMemory(addr, size, 0xFF.toByte()) // white page background
            // FPDF_REVERSE_BYTE_ORDER: PDFium writes R,G,B,A itself, and one bulk copy moves the picture into Java (a byte-by-byte
            // copy and a swap loop took a large part of each page's time and made scrolling less smooth).
            if (!(renderAddr.invoke(obj, p, form, addr, w, h, FPDF_ANNOT or FPDF_REVERSE_BYTE_ORDER) as Boolean)) return null
            val out = ByteArray(size.toInt())
            unsafe.copyMemory(null, addr, out, sun.misc.Unsafe.ARRAY_BYTE_BASE_OFFSET.toLong(), size)
            return out
        } finally { unsafe.freeMemory(addr) }
    }

    fun links(d: Long, p: Long): List<RawLink> {
        val n = countLinks.invoke(obj, d, p) as Int
        if (n <= 0) return emptyList()
        val boxes = FloatArray(n * 4); val uris = arrayOfNulls<String>(n); val dest = IntArray(n); val web = BooleanArray(n)
        val got = extractLinks.invoke(obj, d, p, boxes, uris, dest, web) as Int
        return List(minOf(got, n)) { i ->
            RawLink(boxes[i * 4], boxes[i * 4 + 1], boxes[i * 4 + 2], boxes[i * 4 + 3], uris[i], dest[i], web[i])
        }
    }

    /** One character of a page's text: its code point and its box in PDF user space (left, bottom, right, top). */
    class RawChars(val codes: IntArray, val boxes: FloatArray, val count: Int)

    fun chars(p: Long): RawChars {
        val n = countChars.invoke(obj, p) as Int
        if (n <= 0) return RawChars(IntArray(0), FloatArray(0), 0)
        val codes = IntArray(n); val boxes = FloatArray(n * 4)
        val got = extractChars.invoke(obj, p, codes, boxes) as Int
        return RawChars(codes, boxes, minOf(got, n))
    }
}
