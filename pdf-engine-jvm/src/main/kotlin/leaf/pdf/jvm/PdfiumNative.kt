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

    fun open(bytes: ByteArray): Long = open.invoke(obj, bytes, null) as Long
    fun pageCount(d: Long) = count.invoke(obj, d) as Int
    fun loadPage(d: Long, i: Int) = load.invoke(obj, d, i) as Long
    fun width(p: Long) = pw.invoke(obj, p) as Float
    fun height(p: Long) = ph.invoke(obj, p) as Float
    fun closePage(p: Long) { closeP.invoke(obj, p) }
    fun closeDoc(d: Long) { closeD.invoke(obj, d) }
    fun render(p: Long, buf: ByteBuffer, w: Int, h: Int) = render.invoke(obj, p, buf, w, h, true) as Boolean
    fun text(p: Long) = text.invoke(obj, p) as String?
}
