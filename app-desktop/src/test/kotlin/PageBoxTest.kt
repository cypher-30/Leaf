import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import leaf.app.AppState
import leaf.app.leafKeyHandler
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The toolbar's page box: typed numbers go to that page, wrong ones are explained, Ctrl+G asks for it, and the reading keys leave it alone while it is used. */
class PageBoxTest {
    private fun opened() = AppState().also { s ->
        val f = File(Files.createTempDirectory("leaf-pagebox").toFile().also { it.deleteOnExit() }, "report.pdf")
        File("../testdata/leaf-test-1-report.pdf").copyTo(f); s.open(f, wait = true)
    }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun key(k: Key, ctrl: Boolean = false): KeyEvent {
        val code = (k.keyCode and 0xFFFFFFFFL).toInt()
        val native = java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, if (ctrl) java.awt.event.KeyEvent.CTRL_DOWN_MASK else 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED)
        return KeyEvent(key = k, type = KeyEventType.KeyDown, isCtrlPressed = ctrl, nativeEvent = native)
    }

    @Test fun aTypedNumberGoesToThatPageAndWrongOnesAreExplained() {
        val s = opened(); val t = s.active!!
        assertNull(s.goToTypedPage(" 5 ")); assertEquals(4, t.scrollRequest)
        assertEquals("There is no page 40. This file has pages 1 to 11.", s.goToTypedPage("40"))
        assertEquals("There is no page 0. This file has pages 1 to 11.", s.goToTypedPage("0"))
        assertEquals("Type a page number from 1 to 11.", s.goToTypedPage(""))
        close(s)
    }

    @Test fun ctrlGAsksForTheBoxAndTheReadingKeysLeaveItAloneWhileItIsUsed() {
        val s = opened()
        val handle = leafKeyHandler(s, object : leaf.app.LeafPickers {
            override fun file(title: String, save: Boolean, suggested: String?, folder: File?): File? = null
            override fun files(title: String): List<File> = emptyList()
            override fun folder(title: String): File? = null
            override fun pictures(title: String): List<File> = emptyList()
            override fun show(f: File) {}
        })
        val before = s.pageBoxAsk
        assertTrue(handle(key(Key.G, ctrl = true))); assertEquals(before + 1, s.pageBoxAsk)
        assertTrue(s.readingKeysFree)
        s.pageBoxFocused = true
        assertFalse(s.readingKeysFree, "arrows, Space and Home belong to the box")
        assertFalse(handle(key(Key.PageDown)), "Page Down is not taken by the reader while typing")
        assertFalse(handle(key(Key.Escape)), "Esc reaches the box (it puts the page back) instead of closing a panel")
        assertTrue(handle(key(Key.F, ctrl = true)), "other shortcuts still work")
        s.pageBoxFocused = false
        close(s)
    }
}
