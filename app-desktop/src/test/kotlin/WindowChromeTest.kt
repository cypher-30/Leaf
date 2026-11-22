import androidx.compose.ui.graphics.Color
import leaf.app.WindowChrome
import leaf.ui.theme.DarkColors
import leaf.ui.theme.LightColors
import kotlin.test.Test
import kotlin.test.assertEquals

class WindowChromeTest {
    @Test fun coloursGoToWindowsAsBlueGreenRed() {
        assertEquals(0x00332211, WindowChrome.colorRef(Color(0xFF112233)))
        assertEquals(0x00FFFFFF, WindowChrome.colorRef(Color.White))
    }

    /** A real window that is made but never shown: Windows accepts every title bar setting (0 = done) in light and dark. */
    @Test fun windowsAcceptsTheTitleBarColours() {
        if (!System.getProperty("os.name").startsWith("Windows") || java.awt.GraphicsEnvironment.isHeadless()) return
        val build = System.getProperty("os.version")
        val frame = java.awt.Frame("Leaf title bar test")
        try {
            frame.addNotify() // gives it a Windows handle without showing it
            for (dark in listOf(false, true)) {
                val c = if (dark) DarkColors else LightColors
                WindowChrome.match(frame, c.surface, c.text, dark)
                assertEquals(listOf(0, 0, 0, 0), WindowChrome.lastResults, "Windows $build refused a title bar setting (dark=$dark)")
            }
        } finally { frame.dispose() }
    }
}
