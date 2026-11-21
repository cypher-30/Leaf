package leaf.app

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.Component
import java.awt.Toolkit
import java.io.File

/**
 * The modern Windows file chooser (the one Explorer, Office and every current app show: address bar, search box, Quick
 * access, previews), opened through its COM interface with JNA. AWT's own chooser uses the old common dialog, and Swing's
 * folder chooser looks older still, which is why Leaf's dialogs looked out of date.
 *
 * The chooser runs on its own single-threaded COM thread and is modal to Leaf's window (Windows disables the owner), while
 * the UI thread keeps painting through a secondary event loop, as a built-in modal dialog would. Every call returns null
 * when COM is not available, so the caller can fall back to the older chooser.
 */
object WindowsPicker {
    class Filter(val name: String, val patterns: List<String>) // patterns like "*.pdf"

    /** Null: the modern chooser could not be shown (fall back). Empty list: the person cancelled. */
    fun open(owner: Component?, title: String, filters: List<Filter>, multiple: Boolean = false, folders: Boolean = false, startIn: File? = null): List<File>? =
        run(owner) { hwnd -> show(hwnd, save = false, title, filters, multiple, folders, startIn, null, null) }

    /** Null: could not be shown (fall back). Empty list: cancelled. One file: the chosen place to save. */
    fun save(owner: Component?, title: String, filters: List<Filter>, suggestedName: String?, startIn: File?, defaultExtension: String?): List<File>? =
        run(owner) { hwnd -> show(hwnd, save = true, title, filters, false, false, startIn, suggestedName, defaultExtension) }

    /** For PickerCheck only: an open chooser in [folder] with [name] already typed into the file-name box. */
    internal fun openNamed(owner: Component?, title: String, folder: File, name: String): List<File>? =
        run(owner) { hwnd -> show(hwnd, save = false, title, listOf(Filter("PDF documents", listOf("*.pdf"))), false, false, folder, name, null) }

    private val available: Boolean = System.getProperty("os.name").startsWith("Windows") && System.getProperty("leaf.oldChooser") == null

    /** Runs [body] on a fresh COM thread; the calling thread waits (pumping AWT events when it is the UI thread). */
    private fun run(owner: Component?, body: (Pointer?) -> List<File>?): List<File>? {
        if (!available) return null
        val hwnd = owner?.let { o -> runCatching { Native.getComponentPointer(o) }.getOrNull() }
        var result: List<File>? = null
        val onUi = java.awt.EventQueue.isDispatchThread()
        val loop = if (onUi) Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop() else null
        val t = Thread {
            try {
                val hr = coInit.invokeInt(arrayOf(null, COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE))
                try { if (hr >= 0) result = body(hwnd) } finally { if (hr >= 0) coUninit.invokeVoid(arrayOf()) }
            } catch (_: Throwable) { result = null } finally { loop?.exit() }
        }.apply { name = "leaf-file-chooser"; isDaemon = true }
        t.start()
        loop?.enter() // returns at once if the chooser already closed
        t.join()
        return result
    }

    private fun show(hwnd: Pointer?, save: Boolean, title: String, filters: List<Filter>, multiple: Boolean, folders: Boolean,
                     startIn: File?, suggestedName: String?, defaultExtension: String?): List<File>? {
        val ppv = PointerByReference()
        val clsid = if (save) CLSID_FILE_SAVE else CLSID_FILE_OPEN
        val iid = if (save) IID_FILE_SAVE else IID_FILE_OPEN
        if (coCreate.invokeInt(arrayOf(guid(clsid), null, CLSCTX_INPROC_SERVER, guid(iid), ppv)) < 0) return null
        val dlg = ppv.value
        val keep = ArrayList<Any>() // native memory that must live until Show returns
        try {
            val opts = IntByReference()
            call(dlg, GET_OPTIONS, opts)
            var o = opts.value or FOS_FORCEFILESYSTEM or FOS_NOCHANGEDIR or FOS_PATHMUSTEXIST
            if (save) o = o or FOS_OVERWRITEPROMPT else o = o or FOS_FILEMUSTEXIST
            if (multiple) o = o or FOS_ALLOWMULTISELECT
            if (folders) o = (o or FOS_PICKFOLDERS) and FOS_FILEMUSTEXIST.inv()
            call(dlg, SET_OPTIONS, o)
            call(dlg, SET_TITLE, WString(title))
            if (!folders && filters.isNotEmpty()) {
                val spec = Memory(Native.POINTER_SIZE.toLong() * 2 * filters.size); keep += spec
                filters.forEachIndexed { i, f ->
                    val n = wide(f.name); val p = wide(f.patterns.joinToString(";")); keep += n; keep += p
                    spec.setPointer(Native.POINTER_SIZE.toLong() * (2 * i), n); spec.setPointer(Native.POINTER_SIZE.toLong() * (2 * i + 1), p)
                }
                call(dlg, SET_FILE_TYPES, filters.size, spec)
            }
            if (defaultExtension != null) call(dlg, SET_DEFAULT_EXTENSION, WString(defaultExtension))
            if (suggestedName != null) call(dlg, SET_FILE_NAME, WString(suggestedName))
            if (startIn != null && startIn.isDirectory) {
                val item = PointerByReference()
                if (shCreateItem.invokeInt(arrayOf(WString(startIn.absolutePath), null, guid(IID_SHELL_ITEM), item)) >= 0) {
                    call(dlg, SET_FOLDER, item.value); release(item.value)
                }
            }
            val hr = call(dlg, SHOW, hwnd)
            if (hr == ERROR_CANCELLED_HR) return emptyList()
            if (hr < 0) return null
            if (multiple && !save) {
                val arr = PointerByReference()
                if (call(dlg, GET_RESULTS, arr) < 0) return null
                try {
                    val count = IntByReference(); call(arr.value, ARRAY_GET_COUNT, count)
                    return (0 until count.value).mapNotNull { i ->
                        val one = PointerByReference()
                        if (call(arr.value, ARRAY_GET_ITEM_AT, i, one) < 0) null else try { pathOf(one.value) } finally { release(one.value) }
                    }
                } finally { release(arr.value) }
            }
            val item = PointerByReference()
            if (call(dlg, GET_RESULT, item) < 0) return null
            return try { listOfNotNull(pathOf(item.value)) } finally { release(item.value) }
        } finally {
            release(dlg)
            keep.clear()
        }
    }

    private fun pathOf(shellItem: Pointer): File? {
        val out = PointerByReference()
        if (call(shellItem, ITEM_GET_DISPLAY_NAME, SIGDN_FILESYSPATH, out) < 0) return null
        return try { File(out.value.getWideString(0)) } finally { coFree.invokeVoid(arrayOf(out.value)) }
    }

    /** Calls method [index] of a COM object's vtable with the object as the first argument; returns the HRESULT. */
    private fun call(obj: Pointer, index: Int, vararg args: Any?): Int {
        val vtbl = obj.getPointer(0)
        val fn = Function.getFunction(vtbl.getPointer(index.toLong() * Native.POINTER_SIZE))
        return fn.invokeInt(arrayOf<Any?>(obj, *args))
    }

    private fun release(obj: Pointer?) { if (obj != null) call(obj, 2) }

    private fun wide(s: String): Memory = Memory((s.length + 1L) * 2).also { it.setWideString(0, s) }

    /** A GUID in memory from its text form. */
    private fun guid(text: String): Memory {
        val h = text.trim('{', '}').replace("-", "")
        val m = Memory(16)
        m.setInt(0, h.substring(0, 8).toLong(16).toInt())
        m.setShort(4, h.substring(8, 12).toInt(16).toShort())
        m.setShort(6, h.substring(12, 16).toInt(16).toShort())
        for (i in 0 until 8) m.setByte(8L + i, h.substring(16 + 2 * i, 18 + 2 * i).toInt(16).toByte())
        return m
    }

    private val coInit by lazy { Function.getFunction("ole32", "CoInitializeEx") }
    private val coUninit by lazy { Function.getFunction("ole32", "CoUninitialize") }
    private val coCreate by lazy { Function.getFunction("ole32", "CoCreateInstance") }
    private val coFree by lazy { Function.getFunction("ole32", "CoTaskMemFree") }
    private val shCreateItem by lazy { Function.getFunction("shell32", "SHCreateItemFromParsingName") }

    private const val COINIT_APARTMENTTHREADED = 0x2
    private const val COINIT_DISABLE_OLE1DDE = 0x4
    private const val CLSCTX_INPROC_SERVER = 0x1
    private const val CLSID_FILE_OPEN = "DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7"
    private const val CLSID_FILE_SAVE = "C0B4E2F3-BA21-4773-8DBA-335EC946EB8B"
    private const val IID_FILE_OPEN = "D57C7288-D4AD-4768-BE02-9D969532D960"
    private const val IID_FILE_SAVE = "84BCCD23-5FDE-4CDB-AEA4-AF64B83D78AB"
    private const val IID_SHELL_ITEM = "43826D1E-E718-42EE-BC55-A1E261C37BFE"
    private const val ERROR_CANCELLED_HR = 0x800704C7.toInt()
    private const val SIGDN_FILESYSPATH = 0x80058000.toInt()
    private const val FOS_OVERWRITEPROMPT = 0x2
    private const val FOS_NOCHANGEDIR = 0x8
    private const val FOS_PICKFOLDERS = 0x20
    private const val FOS_FORCEFILESYSTEM = 0x40
    private const val FOS_ALLOWMULTISELECT = 0x200
    private const val FOS_PATHMUSTEXIST = 0x800
    private const val FOS_FILEMUSTEXIST = 0x1000

    // vtable slots: IUnknown 0-2, IModalWindow 3, IFileDialog 4-26, IFileOpenDialog 27-28; IShellItem 3-7; IShellItemArray 3-9
    private const val SHOW = 3
    private const val SET_FILE_TYPES = 4
    private const val SET_OPTIONS = 9
    private const val GET_OPTIONS = 10
    private const val SET_FOLDER = 12
    private const val SET_FILE_NAME = 15
    private const val SET_TITLE = 17
    private const val GET_RESULT = 20
    private const val SET_DEFAULT_EXTENSION = 22
    private const val GET_RESULTS = 27
    private const val ITEM_GET_DISPLAY_NAME = 5
    private const val ARRAY_GET_COUNT = 7
    private const val ARRAY_GET_ITEM_AT = 8
}
