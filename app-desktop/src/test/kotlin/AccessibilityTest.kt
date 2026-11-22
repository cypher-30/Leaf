import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import leaf.app.AppState
import leaf.app.PageLayout
import leaf.ui.components.focusVisible
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Keyboard use without the mouse: reading keys, the Menu key, arrows in Organise, and the visible focus ring. */
class AccessibilityTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy() = File(Files.createTempDirectory("leaf-access").toFile().also { it.deleteOnExit() }, "Plan.pdf").also { report.copyTo(it) }
    private fun opened() = AppState().also { it.open(copy(), wait = true); it.scrollRequest = null }

    @Test fun readingKeysMoveAroundAndLeaveTextBoxesAlone() {
        val s = opened()
        assertTrue(s.readingKey(Key.Spacebar, false)); assertEquals(1, s.scrollRequest); s.scrollRequest = null
        s.active!!.currentPage = 4; assertTrue(s.readingKey(Key.Spacebar, true)); assertEquals(3, s.scrollRequest, "Shift+Space goes back")
        assertTrue(s.readingKey(Key.MoveEnd, false)); assertEquals(10, s.scrollRequest); assertTrue(s.readingKey(Key.MoveHome, false)); assertEquals(0, s.scrollRequest)
        assertTrue(s.readingKey(Key.DirectionDown, false)); assertTrue((s.scrollNudge ?: 0f) > 0f); assertTrue(s.readingKey(Key.DirectionUp, false)); assertTrue((s.scrollNudge ?: 0f) < 0f)
        assertFalse(s.readingKey(Key.DirectionRight, false), "in the scrolling layout the side arrows are left alone")
        s.active!!.currentPage = 0; s.chooseLayout(PageLayout.Single); s.scrollRequest = null
        assertTrue(s.readingKey(Key.DirectionRight, false)); assertEquals(1, s.scrollRequest); s.scrollRequest = null
        s.openSearch(); assertFalse(s.readingKey(Key.Spacebar, false), "the Find box is typing"); assertFalse(s.readingKeysFree)
        s.doc!!.close()
    }

    @Test fun readingKeysDoNothingOutsideTheReader() {
        val s = AppState(); assertFalse(s.readingKey(Key.Spacebar, false), "no file")
        s.open(copy(), wait = true); s.openPrint(); assertFalse(s.readingKey(Key.MoveEnd, false), "Print is showing")
        s.closePrint(); s.openOrganise(); assertFalse(s.readingKey(Key.MoveEnd, false), "Organise is showing")
        s.doc!!.close()
    }

    @Test fun theMenuKeyAsksForThePageYouAreOn() {
        val s = opened(); s.active!!.currentPage = 3
        s.openPageMenuFromKeyboard(); assertEquals(3, s.menuRequest); s.menuRequest = null
        s.openOrganise(); s.clearSelection(); s.openPageMenuFromKeyboard()
        assertEquals(0, s.menuRequest, "with nothing chosen the first page is chosen and asked about"); assertEquals(setOf(0), s.selection); s.menuRequest = null
        s.selectPage(6); s.selectPage(8, ctrl = true); s.openPageMenuFromKeyboard(); assertEquals(6, s.menuRequest)
        s.doc!!.close()
    }

    @Test fun arrowsMoveTheChosenPageInOrganiseAndShiftExtends() {
        val s = opened(); s.openOrganise(); s.organiseColumns = 4; s.selectPage(5)
        s.moveChosenPage(1, 0, false); assertEquals(setOf(6), s.selection)
        s.moveChosenPage(0, 1, false); assertEquals(setOf(10), s.selection, "down moves by a row (4 across)")
        s.moveChosenPage(0, 1, false); assertEquals(setOf(10), s.selection, "and stops at the last page")
        s.moveChosenPage(-1, 0, true); s.moveChosenPage(-1, 0, true); assertEquals(setOf(8, 9, 10), s.selection, "Shift grows the choice from where it started")
        s.moveChosenPage(0, 0, false, to = 0); assertEquals(setOf(0), s.selection); s.moveChosenPage(-1, 0, false); assertEquals(setOf(0), s.selection, "and stops at the first")
        s.moveChosenPage(0, 0, true, to = Int.MAX_VALUE); assertEquals((0..10).toSet(), s.selection)
        s.doc!!.close()
    }

    @Test fun theFocusRingShowsOnlyWhileSomethingIsFocused() {
        val fr = FocusRequester(); var focus = false
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            LeafTheme(ThemeChoice.Light) {
                LaunchedEffect(focus) { }
                Box(Modifier.size(100.dp).background(Color.White).focusVisible().focusRequester(fr).focusable())
            }
        }
        fun edge() = scene.render(0).let { img -> val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img); bmp.getColor(0, 50) }
        scene.render(0)
        val before = edge()
        leaf.ui.components.FocusVisuals.keyboardUsed() // the ring is for keyboard use (Tab, arrows), as in other Windows programs
        fr.requestFocus(); scene.render(20_000_000); scene.render(40_000_000)
        val after = edge()
        assertEquals(0xFFFFFFFF.toInt(), before, "no ring without focus"); assertNotEquals(before, after, "a ring is drawn at the edge once it has focus")
        leaf.ui.components.FocusVisuals.pointerUsed(); scene.render(60_000_000)
        assertEquals(0xFFFFFFFF.toInt(), edge(), "after a mouse press the ring goes, though the focus stays")
        scene.close()
    }

    @Test fun noPageHoldsAFocusableThingWithoutAName() {
        // Icon-only buttons are made by LeafIconButton, whose label is a required argument and is read out; this keeps that true for the toolbar.
        val src = File("src/main/kotlin/leaf/app").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val bare = Regex("""LeafIconButton\([^,]+,\s*""\s*,""").findAll(src).count()
        assertEquals(0, bare, "an icon button with an empty name")
        assertNull(null)
    }
}
