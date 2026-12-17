package leaf.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/**
 * The page you are on, as a box you can type into, followed by "of [count]" ("/ [count]" when [short]). Click it (or focus it with
 * [focusRequester]) and everything in it is chosen, so a new number replaces it; Enter asks [onGo] to go there, Esc puts the page back.
 * [onGo] answers null when it went, or a plain sentence saying why not, shown under the box until the number is changed.
 * [onFocus] says when the box has the keyboard, so the window's own keys (arrows, Space, Home) leave it alone.
 */
@Composable
fun LeafPageBox(
    page: Int, count: Int, onGo: (String) -> String?, modifier: Modifier = Modifier, short: Boolean = false,
    focusRequester: FocusRequester? = null, onFocus: (Boolean) -> Unit = {},
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val hovered by src.collectIsHoveredAsState()
    val focusManager = LocalFocusManager.current
    var value by remember { mutableStateOf(TextFieldValue("$page")) }
    var error by remember { mutableStateOf<String?>(null) }
    // Not being typed in: show where you are. Just focused: choose it all so typing replaces it. The click that focused the box
    // places the cursor right after, so the choice is kept until something is typed (or the cursor is moved a second time).
    var keepChosen by remember { mutableStateOf(false) }
    LaunchedEffect(page, focused) {
        if (!focused) { value = TextFieldValue("$page"); error = null; keepChosen = false }
        else { value = value.copy(selection = TextRange(0, value.text.length)); keepChosen = true }
        onFocus(focused)
    }
    val digits = count.toString().length.coerceAtLeast(2)
    val shape = RoundedCornerShape(LeafRadius.sm.dp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box {
            BasicTextField(
                value,
                { v ->
                    if (keepChosen && v.text == value.text) { keepChosen = false; return@BasicTextField } // the focusing click moving the cursor
                    keepChosen = false
                    val kept = v.text.filter { it.isDigit() }.take(6)
                    if (kept != value.text) error = null
                    value = if (kept == v.text) v else TextFieldValue(kept, TextRange(kept.length))
                },
                singleLine = true, interactionSource = src,
                textStyle = Leaf.type.label.copy(color = c.text, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(c.accent),
                modifier = (if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .width((digits * LeafSpace.s3 + LeafSpace.s5).dp).height(LeafSpace.s8.dp)
                    .clip(shape)
                    .background(if (focused) c.surface else if (hovered) c.hover else c.surface)
                    .border(if (focused || error != null) 2.dp else 1.dp, if (error != null) c.danger else if (focused) c.accent else c.borderInput, shape)
                    .hoverable(src)
                    .padding(horizontal = LeafSpace.s2.dp, vertical = LeafSpace.s2.dp + LeafSpace.s1.dp)
                    .semantics { contentDescription = "Page $page of $count. Type a page number and press Enter to go there." }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.Enter, Key.NumPadEnter -> { error = onGo(value.text); if (error == null) focusManager.clearFocus(); true }
                            Key.Escape -> { value = TextFieldValue("$page"); error = null; focusManager.clearFocus(); true }
                            else -> false
                        }
                    },
            )
            error?.let { msg ->
                Popup(offset = IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { (LeafSpace.s8 + LeafSpace.s2).dp.roundToPx() })) {
                    Box(
                        Modifier.shadow(2.dp, RoundedCornerShape(LeafRadius.sm.dp)).background(c.surface, RoundedCornerShape(LeafRadius.sm.dp))
                            .border(1.dp, c.danger, RoundedCornerShape(LeafRadius.sm.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
                    ) { Txt(msg, Leaf.type.caption, c.danger) }
                }
            }
        }
        Txt(if (short) "/ $count" else "of $count", Leaf.type.caption, c.textMuted, Modifier.padding(start = LeafSpace.s2.dp))
    }
}
