package leaf.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import java.awt.Window

/**
 * The Windows title bar in Leaf's own colours. Without this it stays white even when Leaf is dark, a light band across the top
 * of a dark app. Windows 11 lets a program choose the bar's colour and its text colour; Windows 10 (from version 2004) only the
 * dark or light look. Anything Windows does not support is skipped silently: the bar then simply keeps its usual look.
 */
object WindowChrome {
    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWA_CAPTION_COLOR = 35
    private const val DWMWA_TEXT_COLOR = 36

    private val setAttribute: Function? by lazy {
        if (!System.getProperty("os.name").startsWith("Windows")) null
        else runCatching { Function.getFunction("dwmapi", "DwmSetWindowAttribute") }.getOrNull()
    }

    /** What Windows answered for each setting (0 = done), for the test log. Empty when nothing was tried. */
    @Volatile var lastResults: List<Int> = emptyList()
        private set

    /**
     * Paints the title bar of [window]: [bar] behind, [text] for the title, dark controls when [dark]. False when it could not be
     * tried yet (the window has no Windows handle until it is shown), so the caller tries again; true once Windows was asked.
     */
    fun match(window: Window, bar: Color, text: Color, dark: Boolean): Boolean {
        val f = setAttribute ?: return true // not Windows, or too old: nothing to do
        if (!window.isDisplayable) return false
        val hwnd = runCatching { Native.getComponentPointer(window) }.getOrNull() ?: return false
        fun set(attr: Int, value: Int): Int {
            val m = Memory(4).apply { setInt(0, value) }
            return runCatching { f.invokeInt(arrayOf(hwnd, attr, m, 4)) }.getOrDefault(-1)
        }
        lastResults = listOf(
            set(DWMWA_USE_IMMERSIVE_DARK_MODE, if (dark) 1 else 0),
            set(DWMWA_CAPTION_COLOR, colorRef(bar)),
            set(DWMWA_BORDER_COLOR, colorRef(bar)),
            set(DWMWA_TEXT_COLOR, colorRef(text)),
        )
        return true
    }

    /** Windows wants 0x00BBGGRR. */
    internal fun colorRef(c: Color): Int {
        val argb = c.toArgb()
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        return (b shl 16) or (g shl 8) or r
    }
}
