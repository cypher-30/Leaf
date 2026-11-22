package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntRect
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.Window
import java.util.concurrent.ConcurrentHashMap

/**
 * Leaf's own title row in place of the Windows title bar, the way Chrome and Word do it (see `replica/design/windows-ui-guide.md`).
 *
 * Windows is asked, through the window's message handler, to (1) leave out the title bar but keep the side and bottom borders,
 * the shadow and the rounded corners, and (2) treat empty parts of Leaf's title row as the title bar, so dragging, double-click to
 * maximise, Win+arrow, Alt+Space and the right-click window menu all stay Windows' own. Leaf's maximise button answers as
 * Windows' maximise button, which is what brings up Snap Layouts on Windows 11. Anything that fails leaves the normal title bar.
 * `LEAF_CHROME=native` turns it off.
 */
object WindowFrame {
    /** What Leaf's title row reports, in window pixels: its height and the parts that are buttons or tabs (not for dragging). */
    object Hits {
        @Volatile var rowHeightPx = 0
        @Volatile var rowWidthPx = 0
        val buttons = ConcurrentHashMap<String, IntRect>()
        @Volatile var maxButton: IntRect? = null
    }

    /** The maximise button is Windows' while the pointer is on it, so its hover and pressed looks come from here. */
    var maxHover by mutableStateOf(false)
        private set
    var maxPressed by mutableStateOf(false)
        private set

    /** True once Windows' title bar was taken away. */
    @Volatile var active = false
        private set
    /** Why it is not active (for the measuring log), or null. */
    @Volatile var problem: String? = null
        private set

    // ---- Windows ----
    private const val GWLP_WNDPROC = -4
    private const val WM_NCCALCSIZE = 0x0083
    private const val WM_NCHITTEST = 0x0084
    private const val WM_NCMOUSEMOVE = 0x00A0
    private const val WM_NCLBUTTONDOWN = 0x00A1
    private const val WM_NCLBUTTONUP = 0x00A2
    private const val WM_NCLBUTTONDBLCLK = 0x00A3
    private const val WM_NCMOUSELEAVE = 0x02A2
    private const val WM_SYSCOMMAND = 0x0112
    const val HTTRANSPARENT = -1
    const val HTCLIENT = 1
    const val HTCAPTION = 2
    const val HTMAXBUTTON = 9
    const val HTTOP = 12
    const val HTTOPLEFT = 13
    const val HTTOPRIGHT = 14
    private const val SC_MINIMIZE = 0xF020L
    private const val SC_MAXIMIZE = 0xF030L
    private const val SC_RESTORE = 0xF120L
    private const val SC_CLOSE = 0xF060L
    private const val SM_CYSIZEFRAME = 33
    private const val SM_CXPADDEDBORDER = 92
    private const val SWP_FLAGS = 0x0020 or 0x0002 or 0x0001 or 0x0004 or 0x0010 // FRAMECHANGED NOMOVE NOSIZE NOZORDER NOACTIVATE
    private const val TME_LEAVE = 0x2
    private const val TME_NONCLIENT = 0x10

    interface WndProc : Callback { fun callback(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long }
    interface EnumProc : Callback { fun callback(hwnd: Pointer, data: Long): Boolean }

    @Suppress("FunctionName")
    private interface User32 : Library {
        fun SetWindowLongPtrW(hwnd: Pointer, index: Int, proc: WndProc): Pointer?
        fun CallWindowProcW(prev: Pointer, hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long
        fun EnumChildWindows(parent: Pointer, proc: EnumProc, data: Long): Boolean
        fun ScreenToClient(hwnd: Pointer, point: Memory): Boolean
        fun GetClientRect(hwnd: Pointer, rect: Memory): Boolean
        fun IsZoomed(hwnd: Pointer): Boolean
        fun GetDpiForWindow(hwnd: Pointer): Int
        fun GetSystemMetricsForDpi(index: Int, dpi: Int): Int
        fun SetWindowPos(hwnd: Pointer, after: Pointer?, x: Int, y: Int, cx: Int, cy: Int, flags: Int): Boolean
        fun PostMessageW(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Boolean
        fun SendMessageW(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long
        fun TrackMouseEvent(tme: Memory): Boolean
    }

    private val user32: User32? by lazy {
        if (!System.getProperty("os.name").startsWith("Windows")) null else runCatching { Native.load("user32", User32::class.java) }.getOrNull()
    }

    private var frame: Pointer? = null
    private val previous = ConcurrentHashMap<Long, Pointer>()
    // Kept for as long as Leaf runs: Windows calls these, so they must never be collected.
    private val frameProc = object : WndProc { override fun callback(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long) = onFrame(hwnd, msg, wParam, lParam) }
    private val childProc = object : WndProc { override fun callback(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long) = onChild(hwnd, msg, wParam, lParam) }

    /** Takes over the title bar of [window] (shown, on Windows). True when it worked; otherwise the normal title bar stays. */
    fun install(window: Window): Boolean {
        if (active) return true
        if (System.getenv("LEAF_CHROME") == "native") { problem = "LEAF_CHROME=native"; return false }
        val u = user32 ?: run { problem = "not Windows"; return false }
        if (!window.isDisplayable) { problem = "window not made yet"; return false }
        return try {
            val hwnd = Native.getComponentPointer(window) ?: run { problem = "no window handle"; return false }
            val prev = u.SetWindowLongPtrW(hwnd, GWLP_WNDPROC, frameProc) ?: run { problem = "Windows refused the handler"; return false }
            previous[Pointer.nativeValue(hwnd)] = prev
            frame = hwnd
            // Leaf's pages are drawn in a child window that covers the whole inside: it must let the title row's clicks through to the frame.
            u.EnumChildWindows(hwnd, object : EnumProc {
                override fun callback(hwnd: Pointer, data: Long): Boolean {
                    u.SetWindowLongPtrW(hwnd, GWLP_WNDPROC, childProc)?.let { previous[Pointer.nativeValue(hwnd)] = it }
                    return true
                }
            }, 0)
            active = true; problem = null
            u.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FLAGS) // Windows works out the frame again, now without the title bar
            true
        } catch (t: Throwable) { problem = "${t::class.simpleName}: ${t.message}"; false }
    }

    fun minimise() { post(SC_MINIMIZE) }
    fun toggleMaximise() { val f = frame ?: return; post(if (user32?.IsZoomed(f) == true) SC_RESTORE else SC_MAXIMIZE) }
    fun close() { post(SC_CLOSE) }
    private fun post(command: Long) { val f = frame ?: return; user32?.PostMessageW(f, WM_SYSCOMMAND, command, 0) }

    /** Asks the window what is under a screen point, the way Windows does (for the checks). */
    fun hitTestAt(screenX: Int, screenY: Int): Int {
        val f = frame ?: return 0
        return user32!!.SendMessageW(f, WM_NCHITTEST, 0, pack(screenX, screenY)).toInt()
    }
    internal fun pack(x: Int, y: Int): Long = ((y.toLong() and 0xFFFF) shl 16) or (x.toLong() and 0xFFFF)

    private fun callPrevious(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long {
        val prev = previous[Pointer.nativeValue(hwnd)] ?: return 0
        return user32!!.CallWindowProcW(prev, hwnd, msg, wParam, lParam)
    }

    /** Thickness of the resize edge (and of the part of a maximised window that Windows puts off screen). */
    private fun resizeEdge(hwnd: Pointer): Int {
        val u = user32!!
        val dpi = runCatching { u.GetDpiForWindow(hwnd) }.getOrDefault(96).takeIf { it > 0 } ?: 96
        return u.GetSystemMetricsForDpi(SM_CYSIZEFRAME, dpi) + u.GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi)
    }

    /** What is under a screen point inside the window: the top resize edge, Leaf's maximise button, a button or tab, or empty title row. */
    private fun regionAt(screen: Long): Int {
        val f = frame ?: return HTCLIENT
        val u = user32!!
        val pt = Memory(8).apply { setInt(0, (screen and 0xFFFF).toShort().toInt()); setInt(4, ((screen shr 16) and 0xFFFF).toShort().toInt()) }
        u.ScreenToClient(f, pt)
        val x = pt.getInt(0); val y = pt.getInt(4)
        val zoomed = u.IsZoomed(f)
        if (!zoomed) {
            val edge = resizeEdge(f)
            if (y in 0 until edge) {
                val r = Memory(16); u.GetClientRect(f, r); val w = r.getInt(8)
                return when { x < edge * 2 -> HTTOPLEFT; x >= w - edge * 2 -> HTTOPRIGHT; else -> HTTOP }
            }
        }
        if (y < 0 || y >= Hits.rowHeightPx) return HTCLIENT
        Hits.maxButton?.let { if (x >= it.left && x < it.right && y >= it.top && y < it.bottom) return HTMAXBUTTON }
        if (Hits.buttons.values.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }) return HTCLIENT
        return HTCAPTION
    }

    private fun onChild(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long = try {
        if (msg == WM_NCHITTEST && active && regionAt(lParam) != HTCLIENT) HTTRANSPARENT.toLong() else callPrevious(hwnd, msg, wParam, lParam)
    } catch (_: Throwable) { callPrevious(hwnd, msg, wParam, lParam) }

    private fun onFrame(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long = try {
        when (msg) {
            WM_NCCALCSIZE -> if (wParam == 0L || !active) callPrevious(hwnd, msg, wParam, lParam) else {
                // The first rectangle is the window; Windows takes the borders off it. Put the top back, so there is no title bar.
                val p = Pointer(lParam)
                val top = p.getInt(4)
                val r = callPrevious(hwnd, msg, wParam, lParam)
                // A maximised window hangs over the screen edge by its frame: keep the row on screen.
                p.setInt(4, if (user32!!.IsZoomed(hwnd)) top + resizeEdge(hwnd) else top)
                r
            }
            WM_NCHITTEST -> {
                val r = callPrevious(hwnd, msg, wParam, lParam)
                if (r == HTCLIENT.toLong() && active) regionAt(lParam).toLong() else r
            }
            WM_NCMOUSEMOVE -> {
                val on = wParam == HTMAXBUTTON.toLong()
                if (on != maxHover) javax.swing.SwingUtilities.invokeLater { maxHover = on; if (!on) maxPressed = false }
                if (on) Memory(24).apply { clear(); setInt(0, 24); setInt(4, TME_LEAVE or TME_NONCLIENT); setPointer(8, hwnd) }.let { user32!!.TrackMouseEvent(it) }
                callPrevious(hwnd, msg, wParam, lParam)
            }
            WM_NCMOUSELEAVE -> { javax.swing.SwingUtilities.invokeLater { maxHover = false; maxPressed = false }; callPrevious(hwnd, msg, wParam, lParam) }
            // Leaf's maximise button: Windows must not draw or track its own one there
            WM_NCLBUTTONDOWN, WM_NCLBUTTONDBLCLK -> if (wParam == HTMAXBUTTON.toLong()) { javax.swing.SwingUtilities.invokeLater { maxPressed = true }; 0L } else callPrevious(hwnd, msg, wParam, lParam)
            WM_NCLBUTTONUP -> if (wParam == HTMAXBUTTON.toLong()) { javax.swing.SwingUtilities.invokeLater { maxPressed = false }; toggleMaximise(); 0L } else callPrevious(hwnd, msg, wParam, lParam)
            else -> callPrevious(hwnd, msg, wParam, lParam)
        }
    } catch (_: Throwable) { callPrevious(hwnd, msg, wParam, lParam) }
}
