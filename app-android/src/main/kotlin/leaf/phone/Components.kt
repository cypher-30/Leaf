package leaf.phone

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.window.DialogProperties
import leaf.ui.theme.LeafTouch
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafFocus
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/*
 * Leaf's own controls for the phone, drawn from the shared tokens only (no Material look, as on Windows). Every touch target is
 * at least 48 dp (LeafSpace.s10), the size Android's accessibility guidance asks for.
 */

@Composable
fun Txt(text: String, style: TextStyle = Leaf.type.body, color: Color = Leaf.colors.text, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun LeafIcon(icon: ImageVector, tint: Color = Leaf.colors.text, modifier: Modifier = Modifier) =
    Image(rememberVectorPainter(icon), contentDescription = null, modifier = modifier.size(LeafSpace.s7.dp), colorFilter = ColorFilter.tint(tint))

/** A round 48 dp touch target with a 24 dp icon; [label] is what a screen reader says. */
@Composable
fun IconBtn(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Leaf.colors.text) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        modifier.size(LeafSpace.s10.dp).background(if (pressed) Leaf.colors.pressed else Color.Transparent, RoundedCornerShape(LeafRadius.full.dp))
            .clickable(src, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { LeafIcon(icon, if (enabled) tint else Leaf.colors.textDisabled) }
}

/** Leaf's button: [primary] = the one main action of a screen. */
@Composable
fun LeafButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, icon: ImageVector? = null, enabled: Boolean = true, danger: Boolean = false) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val bg = when {
        !enabled -> c.surfaceDisabled
        primary && danger -> c.danger
        primary -> if (pressed) c.accentPressed else c.accent
        else -> if (pressed) c.pressed else c.surface
    }
    val fg = when { !enabled -> c.textDisabled; primary -> c.onAccent; danger -> c.danger; else -> c.text }
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        modifier.defaultMinSize(minHeight = LeafTouch.target.dp)
            .then(if (focused) Modifier.border(LeafFocus.width.dp, c.accent, shape) else Modifier)
            .background(bg, shape)
            .then(if (!primary) Modifier.border(1.dp, if (enabled) c.borderInput else c.border, shape) else Modifier)
            .clickable(src, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) LeafIcon(icon, fg)
        Txt(label, Leaf.type.label, fg, maxLines = 1)
    }
}

/** A row of choices where exactly one is picked (Settings' System / Light / Dark). */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(modifier.fillMaxWidth().border(1.dp, c.borderInput, shape).background(c.surface, shape).padding(LeafSpace.s1.dp)) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier.weight(1f).defaultMinSize(minHeight = LeafSpace.s10.dp)
                    .background(if (on) c.accentSoft else Color.Transparent, RoundedCornerShape(LeafRadius.sm.dp))
                    .clickable(role = Role.RadioButton) { onSelect(value) }
                    .semantics { contentDescription = label + if (on) ", chosen" else "" },
                contentAlignment = Alignment.Center,
            ) { Txt(label, Leaf.type.label, if (on) c.text else c.textMuted, maxLines = 1) }
        }
    }
}

/** A text box with Leaf's border, one line unless [lines] asks for more; [onDone] runs for the keyboard's Go/Done key (one line only). */
@Composable
fun Field(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
    number: Boolean = false, password: Boolean = false, error: Boolean = false, onDone: () -> Unit = {},
    focus: FocusRequester? = null, label: String = placeholder, leading: ImageVector? = null, lines: Int = 1,
) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    BasicTextField(
        value, onChange,
        modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).semantics { contentDescription = label },
        textStyle = Leaf.type.body.copy(color = c.text),
        singleLine = lines == 1,
        minLines = lines,
        cursorBrush = SolidColor(c.accent),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = when { number -> KeyboardType.Number; password -> KeyboardType.Password; else -> KeyboardType.Text }, imeAction = if (lines == 1) androidx.compose.ui.text.input.ImeAction.Go else androidx.compose.ui.text.input.ImeAction.Default, capitalization = if (lines == 1) androidx.compose.ui.text.input.KeyboardCapitalization.None else androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
        keyboardActions = KeyboardActions(onGo = { onDone() }, onDone = { onDone() }),
        decorationBox = { inner ->
            Row(
                Modifier.defaultMinSize(minHeight = LeafSpace.s10.dp).then(if (lines > 1) Modifier.padding(vertical = 0.dp) else Modifier).border(if (error) 2.dp else 1.dp, if (error) c.danger else c.borderInput, shape)
                    .background(c.surface, shape).padding(horizontal = LeafSpace.s4.dp, vertical = if (lines > 1) LeafSpace.s3.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
            ) {
                if (leading != null) LeafIcon(leading, c.textMuted)
                Box(Modifier.weight(1f)) { if (value.isEmpty()) Txt(placeholder, Leaf.type.body, c.textMuted, maxLines = 1); inner() }
            }
        },
    )
}

/**
 * Leaf's dialog on the phone: a sheet that rises from the bottom (within thumb reach), with a handle, the title, plain words, then the
 * buttons sharing the width, main action last (right). It is still a dialog window, so Back and tapping outside close it.
 */
@Composable
fun LeafDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit = {}, buttons: @Composable () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(topStart = LeafRadius.xl.dp, topEnd = LeafRadius.xl.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss).statusBarsPadding(), contentAlignment = Alignment.BottomCenter) { // a tall sheet stops below the clock
            Column(
                Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.border, shape)
                    .clickable(remember { MutableInteractionSource() }, null) {} // taps inside stay inside
                    .navigationBarsPadding().imePadding()
                    .padding(start = LeafSpace.s5.dp, end = LeafSpace.s5.dp, bottom = LeafSpace.s5.dp),
                verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
            ) {
                SheetHandle()
                Txt(title, Leaf.type.title, modifier = Modifier.semantics { heading() })
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) { content() }
                EqualRow { buttons() }
            }
        }
    }
}

/** The small bar at the top of a sheet that says it can be put away. */
@Composable
fun SheetHandle() {
    val c = Leaf.colors
    Box(Modifier.fillMaxWidth().padding(top = LeafSpace.s3.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(LeafTouch.handleWidth.dp, LeafTouch.handleHeight.dp).background(c.borderInput, RoundedCornerShape(LeafRadius.full.dp)))
    }
}

/** Lays its children side by side with the same width each (a sheet's buttons), filling the row. */
@Composable
fun EqualRow(content: @Composable () -> Unit) {
    val gap = LeafSpace.s3.dp
    Layout(content, Modifier.fillMaxWidth()) { ms, cs ->
        if (ms.isEmpty()) return@Layout layout(cs.maxWidth, 0) {}
        val g = gap.roundToPx()
        val w = ((cs.maxWidth - g * (ms.size - 1)) / ms.size).coerceAtLeast(0)
        val ps = ms.map { it.measure(androidx.compose.ui.unit.Constraints(minWidth = w, maxWidth = w)) }
        val h = ps.maxOf { it.height }
        layout(cs.maxWidth, h) { var x = 0; ps.forEach { p -> p.placeRelative(x, (h - p.height) / 2); x += w + g } }
    }
}

/** A message strip for a problem, with its plain explanation and what can be done. */
@Composable
fun ProblemCard(title: String, body: String, onClose: () -> Unit, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Column(
        modifier.fillMaxWidth().background(c.dangerSoft, shape).border(1.dp, c.danger, shape).padding(LeafSpace.s5.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            LeafIcon(leaf.ui.icons.LeafIcons.ErrorOutline, c.danger)
            Column(Modifier.weight(1f).padding(horizontal = LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                Txt(title, Leaf.type.heading)
                Txt(body, Leaf.type.body, c.text)
            }
            IconBtn(leaf.ui.icons.LeafIcons.Close, "Close this message", onClose)
        }
        if (action != null) action()
    }
}
