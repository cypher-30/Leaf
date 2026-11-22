package leaf.app.agent

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.asCoroutineDispatcher
import leaf.app.AppState
import leaf.app.LeafPickers
import leaf.app.LeafRoot
import leaf.app.leafKeyHandler
import leaf.ui.theme.LeafTheme
import org.jetbrains.skia.EncodedImageFormat
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** One thing on screen that has words, a description or a click: what an agent reads to find buttons without guessing from a picture. */
class UiNode(val index: Int, val text: String, val description: String, val role: String, val bounds: Rect, val clickable: Boolean, val enabled: Boolean, val selected: Boolean?, val editable: Boolean, val focused: Boolean) {
    val cx: Float get() = (bounds.left + bounds.right) / 2f
    val cy: Float get() = (bounds.top + bounds.bottom) / 2f
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "i" to index, "text" to text, "description" to description, "role" to role, "x" to cx.toInt(), "y" to cy.toInt(),
        "w" to bounds.width.toInt(), "h" to bounds.height.toInt(), "clickable" to clickable, "enabled" to enabled, "selected" to selected, "editable" to editable, "focused" to focused,
    )
}

/**
 * Leaf's real window content ([LeafRoot] and the real keyboard rules) in an offscreen Compose scene, with real pointer and key events sent into it.
 * Nothing here touches the Windows desktop: no window, no mouse, no keyboard of the user's. Every scene call runs on one thread (the renderer's
 * "multithreaded access" exception came from touching a scene from several threads), and the scene's own coroutines run there too.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SceneHost(val state: AppState, private val pickers: LeafPickers, var width: Int = 1280, var height: Int = 860, var density: Float = 1f) {
    private val exec = Executors.newSingleThreadExecutor { Thread(it, "agent-ui").apply { isDaemon = true } }
    private val dispatcher = exec.asCoroutineDispatcher()
    private var scene: ImageComposeScene? = null
    private var clockNs = 1_000_000_000L
    private var buttonsDown = PointerButtons()
    private val handler = leafKeyHandler(state, pickers)
    /** The last key events the window rules saw (for diagnosing a key that seems to do nothing). */
    /** Exceptions thrown inside the scene's own coroutines (a failed recomposition shows up here). */
    val sceneErrors = java.util.concurrent.ConcurrentLinkedDeque<String>()
    val keysSeen = java.util.concurrent.ConcurrentLinkedDeque<String>()

    /** What the real window does with a key: Leaf's shortcut rules see it first, and only if they leave it alone does the focused control get it. */
    private fun sendKey(e: androidx.compose.ui.input.key.KeyEvent) = ui {
        keysSeen.add("${e.type}:${e.key}:ctrl=${e.isCtrlPressed}")
        if (!handler(e)) {
            // draw first so the layout is current, and once more if Compose still trips over a node that just went away
            for (attempt in 1..2) {
                try { clockNs += 16_000_000L; renderFrame(); scene!!.sendKeyEvent(e); break }
                catch (ex: RuntimeException) { if (attempt == 2) throw ex; Thread.sleep(30); clockNs += 16_000_000L; runCatching { renderFrame() } }
            }
        }
    }

    /** Draws one frame. State written by Leaf's background threads is applied to the scene first (a real window does this on every frame). */
    private fun renderFrame(): org.jetbrains.skia.Image {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        val img = scene!!.render(clockNs)
        watch(img)
        return img
    }

    // ---- Watch window: with LEAF_WATCH=1 a plain window shows each frame the offscreen scene draws. It only displays; it takes no input and sends none to the desktop. ----
    private val watching = System.getenv("LEAF_WATCH") == "1"
    private var watchLabel: javax.swing.JLabel? = null
    private var lastWatchNs = 0L
    private fun watch(img: org.jetbrains.skia.Image) {
        if (!watching || System.nanoTime() - lastWatchNs < 70_000_000L) return
        lastWatchNs = System.nanoTime()
        val bytes = runCatching { img.encodeToData(EncodedImageFormat.PNG)!!.bytes }.getOrNull() ?: return
        javax.swing.SwingUtilities.invokeLater {
            runCatching {
                val bi = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) ?: return@runCatching
                if (watchLabel == null) {
                    val f = javax.swing.JFrame("Leaf test driver (watching, not interactive)"); val l = javax.swing.JLabel(); watchLabel = l
                    f.contentPane.add(javax.swing.JScrollPane(l)); f.setSize(minOf(bi.width + 30, 1400), minOf(bi.height + 60, 950)); f.setLocation(20, 20)
                    f.setFocusableWindowState(false); f.defaultCloseOperation = javax.swing.JFrame.DO_NOTHING_ON_CLOSE; f.isVisible = true
                }
                watchLabel!!.icon = javax.swing.ImageIcon(bi)
            }
        }
    }

    fun <T> ui(block: () -> T): T = try { exec.submit(Callable(block)).get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }

    fun start() = ui { build() }

    private fun build() {
        scene?.close()
        scene = ImageComposeScene(width, height, Density(density), coroutineContext = dispatcher + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> sceneErrors.add(e.toString().take(300)); System.err.println("scene coroutine failed: " + e); e.printStackTrace() }) {
            LeafTheme(state.themeChoice, state.reduceMotion) {
                Box(Modifier.fillMaxSize()) { LeafRoot(state, pickers, splashDone = true, onSplashDone = {}, dragDrop = false) }
            }
        }
        // An offscreen scene starts as an unfocused window, and an unfocused window gets no keys: say it is the active window.
        runCatching {
            val f = ImageComposeScene::class.java.getDeclaredField("_windowInfo"); f.isAccessible = true
            val wi = f.get(scene)
            wi.javaClass.methods.first { it.name == "setWindowFocused" }.invoke(wi, true)
        }.onFailure { System.err.println("could not focus the scene window: $it") }
        clockNs += 16_000_000L; renderFrame()
    }

    /** Starts the scene again at a new size or scale (the state, open files and tabs stay). */
    fun resize(w: Int, h: Int, d: Float) { width = w; height = h; density = d; ui { build() } }

    /** One frame. Compose sometimes throws "LayoutNode not found" for a frame while a screen is being swapped; that frame is skipped and the next one is drawn. */
    private fun renderOne() {
        for (attempt in 1..3) try { ui { clockNs += 16_000_000L; renderFrame() }; return } catch (e: RuntimeException) { sceneErrors.add("frame skipped: ${e.message?.take(120)}"); Thread.sleep(20) }
    }

    /** Draws frames for [ms] of real time, so animations, queued page renders and recomposition can land. */
    fun pump(ms: Int) { val end = System.nanoTime() + ms * 1_000_000L; do { renderOne(); Thread.sleep(16) } while (System.nanoTime() < end) }

    /** Waits until Leaf says it is not busy, then a little longer for page pictures to arrive. False when it stayed busy past [timeoutMs]. */
    fun settle(timeoutMs: Int = 30_000, extraMs: Int = 500): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        var calm = 0
        while (System.nanoTime() < end) { renderOne(); Thread.sleep(16); if (state.busy == null) { if (++calm >= 6) break } else calm = 0 }
        val ok = state.busy == null
        pump(extraMs)
        return ok
    }

    fun screenshot(): ByteArray = ui { clockNs += 16_000_000L; renderFrame().encodeToData(EncodedImageFormat.PNG)!!.bytes }

    // ---- pointer ----
    /** Keys held down during pointer events (set by the click, drag and scroll helpers). */
    private var heldCtrl = false
    private var heldShift = false

    private fun pointer(type: PointerEventType, x: Float, y: Float, button: PointerButton? = null, scroll: Offset = Offset.Zero) = ui {
        val b = when (type) {
            PointerEventType.Press -> { buttonsDown = buttonsFor(button, true); buttonsDown }
            PointerEventType.Release -> { buttonsDown = PointerButtons(); buttonsDown }
            else -> buttonsDown
        }
        clockNs += 4_000_000L
        for (attempt in 1..2) try { clockNs += 4_000_000L; renderFrame(); break } catch (ex: RuntimeException) { if (attempt == 2) throw ex; Thread.sleep(30) }
        if (type == PointerEventType.Press) clearFocusOutside(Offset(x, y))
        scene!!.sendPointerEvent(type, Offset(x, y), scrollDelta = scroll, timeMillis = clockNs / 1_000_000L, buttons = b, keyboardModifiers = androidx.compose.ui.input.pointer.PointerKeyboardModifiers(isCtrlPressed = heldCtrl, isShiftPressed = heldShift), button = button)
    }

    /** The real window takes focus away from a text box when the mouse is pressed outside it; a bare scene does not, so do the same here. */
    private fun clearFocusOutside(at: Offset) {
        runCatching {
            val inner = ImageComposeScene::class.java.getDeclaredField("scene").also { it.isAccessible = true }.get(scene)
            val fm = inner.javaClass.getMethod("getFocusManager").also { it.isAccessible = true }.invoke(inner)
            val m = fm.javaClass.methods.first { it.name.startsWith("clearFocusIfOutsideOfActiveFocusTargetNode") }
            m.isAccessible = true; m.invoke(fm, at.packedValue)
        }.onFailure { if (!warnedFocus) { warnedFocus = true; System.err.println("could not clear focus on press: $it") } }
    }
    private var warnedFocus = false

    private fun buttonsFor(button: PointerButton?, down: Boolean) = when (button) {
        PointerButton.Secondary -> PointerButtons(isSecondaryPressed = down)
        PointerButton.Tertiary -> PointerButtons(isTertiaryPressed = down)
        else -> PointerButtons(isPrimaryPressed = down)
    }

    fun move(x: Float, y: Float) { pointer(PointerEventType.Move, x, y); renderOne() }

    fun click(x: Float, y: Float, right: Boolean = false, count: Int = 1, ctrl: Boolean = false, shift: Boolean = false, middle: Boolean = false) {
        heldCtrl = ctrl; heldShift = shift
        try { click0(x, y, right, count, middle) } finally { heldCtrl = false; heldShift = false }
    }

    private fun click0(x: Float, y: Float, right: Boolean, count: Int, middle: Boolean = false) {
        val btn = if (middle) PointerButton.Tertiary else if (right) PointerButton.Secondary else PointerButton.Primary
        pointer(PointerEventType.Enter, x, y); pointer(PointerEventType.Move, x, y); renderOne()
        repeat(count) { pointer(PointerEventType.Press, x, y, btn); renderOne(); pointer(PointerEventType.Release, x, y, btn); renderOne() }
        pump(80)
    }

    fun drag(x1: Float, y1: Float, x2: Float, y2: Float, steps: Int = 12) {
        pointer(PointerEventType.Enter, x1, y1); pointer(PointerEventType.Move, x1, y1); renderOne()
        pointer(PointerEventType.Press, x1, y1, PointerButton.Primary); renderOne()
        for (i in 1..steps) { val t = i / steps.toFloat(); pointer(PointerEventType.Move, x1 + (x2 - x1) * t, y1 + (y2 - y1) * t); renderOne(); Thread.sleep(8) }
        pointer(PointerEventType.Release, x2, y2, PointerButton.Primary); renderOne(); pump(100)
    }

    fun scroll(x: Float, y: Float, dy: Float, ctrl: Boolean = false) { heldCtrl = ctrl; try { pointer(PointerEventType.Move, x, y); pointer(PointerEventType.Scroll, x, y, scroll = Offset(0f, dy)); pump(120) } finally { heldCtrl = false } }

    // ---- keys ----
    private val keySource = java.awt.Canvas()

    /** A Compose key event carrying the matching AWT event too (a text box recognises typed characters by their AWT type). */
    private fun ke(type: KeyEventType, code: Int, ch: Char, mods: Int): androidx.compose.ui.input.key.KeyEvent {
        val awtId = when (type) { KeyEventType.KeyDown -> KeyEvent.KEY_PRESSED; KeyEventType.KeyUp -> KeyEvent.KEY_RELEASED; else -> KeyEvent.KEY_TYPED }
        val native = KeyEvent(keySource, awtId, System.currentTimeMillis(), mods, if (awtId == KeyEvent.KEY_TYPED) KeyEvent.VK_UNDEFINED else code, ch)
        return androidx.compose.ui.input.key.KeyEvent(
            key = if (code == KeyEvent.VK_UNDEFINED) Key.Unknown else Key(code), type = type, codePoint = if (ch == KeyEvent.CHAR_UNDEFINED) 0 else ch.code,
            isCtrlPressed = mods and InputEvent.CTRL_DOWN_MASK != 0, isAltPressed = mods and InputEvent.ALT_DOWN_MASK != 0, isShiftPressed = mods and InputEvent.SHIFT_DOWN_MASK != 0,
            nativeEvent = native,
        )
    }

    /** A chord such as "ctrl+k", "ctrl+shift+s", "escape", "enter", "f11". Returns false when a key name is not known. */
    fun press(chord: String): Boolean {
        val parts = chord.lowercase().split('+').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return false
        var mods = 0
        for (m in parts.dropLast(1)) mods = mods or when (m) { "ctrl", "control" -> InputEvent.CTRL_DOWN_MASK; "shift" -> InputEvent.SHIFT_DOWN_MASK; "alt" -> InputEvent.ALT_DOWN_MASK; else -> return false }
        val key = parts.last()
        val code = keyCode(key) ?: return false
        val ch = if (key.length == 1) (if (mods and InputEvent.SHIFT_DOWN_MASK != 0) key[0].uppercaseChar() else key[0]) else KeyEvent.CHAR_UNDEFINED
        sendKey(ke(KeyEventType.KeyDown, code, ch, mods))
        // a plain printable key with no control or alt also types its character
        if (key.length == 1 && mods and (InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK) == 0) sendKey(ke(KeyEventType.Unknown, KeyEvent.VK_UNDEFINED, ch, mods))
        renderOne()
        sendKey(ke(KeyEventType.KeyUp, code, ch, mods))
        pump(80)
        return true
    }

    /** Types [text] character by character into whatever has the keyboard (a text box, the search box, the palette). */
    fun type(text: String) {
        for (c in text) {
            val code = if (c.isLetterOrDigit() && c.code < 128) KeyEvent.getExtendedKeyCodeForChar(c.code) else KeyEvent.VK_UNDEFINED
            sendKey(ke(KeyEventType.Unknown, KeyEvent.VK_UNDEFINED, c, 0))
            if (code == -1) continue
        }
        pump(120)
    }

    private fun keyCode(k: String): Int? = when (k) {
        "escape", "esc" -> KeyEvent.VK_ESCAPE; "enter", "return" -> KeyEvent.VK_ENTER; "tab" -> KeyEvent.VK_TAB; "space" -> KeyEvent.VK_SPACE
        "delete", "del" -> KeyEvent.VK_DELETE; "backspace" -> KeyEvent.VK_BACK_SPACE
        "left" -> KeyEvent.VK_LEFT; "right" -> KeyEvent.VK_RIGHT; "up" -> KeyEvent.VK_UP; "down" -> KeyEvent.VK_DOWN
        "home" -> KeyEvent.VK_HOME; "end" -> KeyEvent.VK_END; "pageup" -> KeyEvent.VK_PAGE_UP; "pagedown" -> KeyEvent.VK_PAGE_DOWN
        "comma", "," -> KeyEvent.VK_COMMA; "period", "." -> KeyEvent.VK_PERIOD; "minus", "-" -> KeyEvent.VK_MINUS; "plus", "=" -> KeyEvent.VK_EQUALS
        else -> when {
            k.length == 1 && k[0].isLetter() -> KeyEvent.getExtendedKeyCodeForChar(k[0].uppercaseChar().code)
            k.length == 1 && k[0].isDigit() -> KeyEvent.VK_0 + (k[0] - '0')
            k.startsWith("f") && k.drop(1).toIntOrNull() in 1..12 -> KeyEvent.VK_F1 + k.drop(1).toInt() - 1
            else -> null
        }
    }

    // ---- what is on screen ----
    /** Everything with words, a description or a click, in reading order, from the scene's accessibility tree (what a screen reader would see). */
    fun nodes(): List<UiNode> = ui {
        val out = ArrayList<UiNode>()
        fun walk(n: SemanticsNode) {
            val cfg = n.config
            val text = cfg.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
            val desc = cfg.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
            val clickable = cfg.contains(SemanticsActions.OnClick)
            val editable = cfg.contains(SemanticsProperties.EditableText)
            val b = n.boundsInRoot
            val shown = b.width > 0f && b.height > 0f && b.right > 0f && b.bottom > 0f && b.left < width && b.top < height
            if (shown && (text.isNotBlank() || desc.isNotBlank() || clickable || editable)) {
                out += UiNode(
                    out.size, if (editable) cfg.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty().ifEmpty { text } else text, desc,
                    cfg.getOrNull(SemanticsProperties.Role)?.toString().orEmpty(), b, clickable, !cfg.contains(SemanticsProperties.Disabled),
                    cfg.getOrNull(SemanticsProperties.Selected), editable, cfg.getOrNull(SemanticsProperties.Focused) == true,
                )
            }
            n.children.sortedWith(compareBy({ it.boundsInRoot.top.toInt() / 4 }, { it.boundsInRoot.left })).forEach(::walk)
        }
        scene!!.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        out
    }

    fun close() { runCatching { ui { scene?.close(); scene = null } }; exec.shutdownNow() }
}
