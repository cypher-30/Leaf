package leaf.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafFocus
import leaf.ui.theme.LeafMotion
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LocalReduceMotion

@Composable
fun Txt(
    text: String, style: TextStyle = Leaf.type.body, color: Color = Leaf.colors.text, modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE, overflow: androidx.compose.ui.text.style.TextOverflow = androidx.compose.ui.text.style.TextOverflow.Clip,
) = BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = overflow)

/**
 * Whether the focus ring may show: like Windows, only after the keyboard was used to move around (Tab, arrows), and not after a
 * mouse click. The window sets it ([keyboardUsed] on navigation keys, [pointerUsed] on any press).
 */
object FocusVisuals {
    var fromKeyboard by mutableStateOf(false)
        private set
    fun keyboardUsed() { if (!fromKeyboard) fromKeyboard = true }
    fun pointerUsed() { if (fromKeyboard) fromKeyboard = false }
}

/**
 * A 2 px accent ring just inside the control's edge, drawn only for keyboard focus. Inside, so it never runs into the next button
 * in a tight toolbar (it used to sit 2 px outside and overlapped its neighbours).
 */
fun Modifier.focusRing(focused: Boolean, color: Color, radius: Int): Modifier = if (!focused) this else
    drawWithContent {
        drawContent()
        if (FocusVisuals.fromKeyboard) {
            val w = LeafFocus.width.dp.toPx()
            drawRoundRect(color, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), CornerRadius(radius.dp.toPx() - w / 2), Stroke(w))
        }
    }

/**
 * Draws the keyboard focus ring (2 px, accent) just inside the element when something under it has focus. For custom clickable rows and
 * cards: put it BEFORE `.clickable(...)` so it sees that element's focus. It is drawn inside, so a clip around the element cannot hide it.
 */
fun Modifier.focusVisible(radius: Int = LeafRadius.sm): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val ring = Leaf.colors.accent
    Modifier.onFocusChanged { focused = it.hasFocus }.drawWithContent {
        drawContent()
        if (focused && FocusVisuals.fromKeyboard) {
            val w = LeafFocus.width.dp.toPx()
            drawRoundRect(ring, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), CornerRadius(radius.dp.toPx()), Stroke(w))
        }
    }
}

@Composable
private fun <T> motion(): androidx.compose.animation.core.TweenSpec<T> =
    tween(if (LocalReduceMotion.current) 0 else LeafMotion.fast, easing = LeafMotion.standardEasing)

enum class ButtonKind { Primary, Secondary, Quiet, Danger }

@Composable
fun LeafButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.Primary,
    icon: ImageVector? = null, enabled: Boolean = true, forceState: String? = null,
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val hov = hovered || forceState == "hover"
    val prs = pressed || forceState == "pressed"
    val foc = focused || forceState == "focus"
    val (bg, fg, border) = when {
        !enabled -> Triple(c.surfaceDisabled, c.textDisabled, Color.Transparent)
        else -> when (kind) {
            ButtonKind.Primary -> Triple(if (prs) c.accentPressed else if (hov) c.accentHover else c.accent, c.onAccent, Color.Transparent)
            ButtonKind.Secondary -> Triple(if (prs) c.pressed else if (hov) c.hover else c.surface, c.text, c.borderInput)
            ButtonKind.Quiet -> Triple(if (prs) c.pressed else if (hov) c.hover else Color.Transparent, c.text, Color.Transparent)
            ButtonKind.Danger -> Triple(if (prs) c.dangerSoft else if (hov) c.dangerSoft else c.surface, c.danger, c.danger)
        }
    }
    val animBg by animateColorAsState(bg, motion())
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        modifier
            .height(36.dp)
            .focusRing(foc && enabled, c.accent, LeafRadius.md)
            .clip(shape).background(animBg).border(1.dp, border, shape)
            .hoverable(src).focusable(enabled, src)
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = LeafSpace.s5.dp),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = fg)
        Txt(label, Leaf.type.label, fg)
    }
}

@Composable
fun LeafTextInput(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    error: String? = null, enabled: Boolean = true, forceFocus: Boolean = false,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null, masked: Boolean = false,
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val foc = focused || forceFocus
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val borderColor = when { error != null -> c.danger; foc -> c.accent; else -> c.borderInput }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Box(
            Modifier.fillMaxWidth().height(36.dp).clip(shape)
                .background(if (enabled) c.surface else c.surfaceDisabled)
                .border(if (foc || error != null) 2.dp else 1.dp, borderColor, shape)
                .padding(horizontal = LeafSpace.s4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value, onChange, enabled = enabled, singleLine = true, interactionSource = src,
                textStyle = Leaf.type.body.copy(color = if (enabled) c.text else c.textDisabled),
                cursorBrush = SolidColor(c.accent),
                visualTransformation = if (masked) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = if (focusRequester != null) Modifier.fillMaxWidth().focusRequester(focusRequester) else Modifier.fillMaxWidth(),
            )
            if (value.isEmpty()) Txt(placeholder, Leaf.type.body, c.textMuted)
        }
        if (error != null) Txt(error, Leaf.type.caption, c.danger)
    }
}

/** A text box for several lines (comments, notes). Like [LeafTextInput] but it grows from [minHeight] and Enter starts a new line. */
@Composable
fun LeafTextArea(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    enabled: Boolean = true, minHeight: androidx.compose.ui.unit.Dp = 88.dp, focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Box(
        modifier.fillMaxWidth().heightIn(min = minHeight).clip(shape)
            .background(if (enabled) c.surface else c.surfaceDisabled)
            .border(if (focused) 2.dp else 1.dp, if (focused) c.accent else c.borderInput, shape)
            .padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
    ) {
        BasicTextField(
            value, onChange, enabled = enabled, interactionSource = src,
            textStyle = Leaf.type.body.copy(color = if (enabled) c.text else c.textDisabled),
            cursorBrush = SolidColor(c.accent),
            modifier = if (focusRequester != null) Modifier.fillMaxWidth().focusRequester(focusRequester) else Modifier.fillMaxWidth(),
        )
        if (value.isEmpty()) Txt(placeholder, Leaf.type.body, c.textMuted)
    }
}

/**
 * A slider for one number between [range].start and [range].endInclusive. Click or drag anywhere on the bar; with the keyboard, Left and
 * Right move it by [step]. [label] is what a screen reader says. The value is rounded to [step].
 */
@Composable
fun LeafSlider(
    value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, label: String,
    modifier: Modifier = Modifier, step: Float = 1f, enabled: Boolean = true,
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val span = range.endInclusive - range.start
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    fun snap(f: Float) = (Math.round((range.start + f.coerceIn(0f, 1f) * span) / step) * step).coerceIn(range.start, range.endInclusive)
    var widthPx by remember { mutableStateOf(1) }
    Box(
        modifier.fillMaxWidth().height(28.dp).focusRing(focused && enabled, c.accent, LeafRadius.md)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .focusable(enabled, src)
            .onKeyEvent { e ->
                if (!enabled || e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false else when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionLeft -> { onChange((value - step).coerceAtLeast(range.start)); true }
                    androidx.compose.ui.input.key.Key.DirectionRight -> { onChange((value + step).coerceAtMost(range.endInclusive)); true }
                    else -> false
                }
            }
            .pointerInput(enabled, range, step) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onChange(snap(down.position.x / size.width))
                    while (true) {
                        val ev = awaitPointerEvent()
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!p.pressed) break
                        onChange(snap(p.position.x / size.width)); p.consume()
                    }
                }
            }
            .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range) },
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumb = 18.dp
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.border))
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (enabled) c.accent else c.textDisabled))
        val density = androidx.compose.ui.platform.LocalDensity.current
        val travel = with(density) { (widthPx - thumb.toPx()).coerceAtLeast(0f) }
        Box(
            Modifier.offset { androidx.compose.ui.unit.IntOffset((travel * fraction).toInt(), 0) }.size(thumb).clip(CircleShape)
                .background(c.surface).border(2.dp, if (enabled) c.accent else c.textDisabled, CircleShape),
        )
    }
}

@Composable
fun LeafCheckbox(checked: Boolean, onChange: (Boolean) -> Unit, label: String, enabled: Boolean = true, forceFocus: Boolean = false) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(LeafRadius.xs.dp)
    Row(
        Modifier.clickable(src, null, enabled = enabled, role = Role.Checkbox) { onChange(!checked) }.focusable(enabled, src),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(18.dp).focusRing((focused || forceFocus) && enabled, c.accent, LeafRadius.xs)
                .clip(shape)
                .background(if (!enabled) c.surfaceDisabled else if (checked) c.accent else c.surface)
                .border(1.dp, if (!enabled) c.textDisabled else if (checked) c.accent else c.borderInput, shape),
            contentAlignment = Alignment.Center,
        ) { if (checked) Icon(LeafIcons.Check, null, Modifier.size(14.dp), tint = if (enabled) c.onAccent else c.textDisabled) }
        Txt(label, Leaf.type.body, if (enabled) c.text else c.textDisabled)
    }
}

@Composable
fun LeafToggle(on: Boolean, onChange: (Boolean) -> Unit, label: String, enabled: Boolean = true, forceFocus: Boolean = false) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val x by animateFloatAsState(if (on) 1f else 0f, motion())
    Row(
        Modifier.clickable(src, null, enabled = enabled, role = Role.Switch) { onChange(!on) }.focusable(enabled, src),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(36.dp).height(20.dp).focusRing((focused || forceFocus) && enabled, c.accent, 10)
                .clip(RoundedCornerShape(10.dp))
                .background(if (!enabled) c.surfaceDisabled else if (on) c.accent else c.surface)
                .border(1.dp, if (!enabled) c.textDisabled else if (on) c.accent else c.borderInput, RoundedCornerShape(10.dp)),
        ) {
            Box(
                Modifier.padding(start = (3 + 16 * x).dp, top = 3.dp).size(14.dp).clip(RoundedCornerShape(7.dp))
                    .background(if (!enabled) c.textDisabled else if (on) c.onAccent else c.textMuted)
            )
        }
        Txt(label, Leaf.type.body, if (enabled) c.text else c.textDisabled)
    }
}

@Composable
fun LeafSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(modifier.clip(shape).background(c.hover).border(1.dp, c.border, shape).padding(2.dp)) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            Box(
                Modifier.height(30.dp).clip(RoundedCornerShape(LeafRadius.sm.dp))
                    .background(if (sel) c.surface else Color.Transparent)
                    .focusVisible().clickable(role = Role.RadioButton) { onSelect(i) }.padding(horizontal = LeafSpace.s5.dp),
                contentAlignment = Alignment.Center,
            ) { Txt(o, Leaf.type.label, if (sel) c.text else c.textMuted) }
        }
    }
}

enum class BadgeKind { Neutral, Accent, Danger, Warning }

@Composable
fun LeafBadge(text: String, kind: BadgeKind = BadgeKind.Neutral) {
    val c = Leaf.colors
    val (bg, fg) = when (kind) {
        BadgeKind.Neutral -> c.hover to c.text
        BadgeKind.Accent -> c.accentSoft to c.text
        BadgeKind.Danger -> c.dangerSoft to c.danger
        BadgeKind.Warning -> c.warningSoft to c.warning
    }
    Box(Modifier.clip(RoundedCornerShape(LeafRadius.full.dp)).background(bg).padding(horizontal = LeafSpace.s3.dp, vertical = 2.dp)) {
        Txt(text, Leaf.type.caption, fg)
    }
}

enum class BannerKind { Info, Warning, Danger }

@Composable
fun LeafBanner(title: String, body: String, kind: BannerKind = BannerKind.Info, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val (bg, fg, icon) = when (kind) {
        BannerKind.Info -> Triple(c.accentSoft, c.text, LeafIcons.InfoOutline)
        BannerKind.Warning -> Triple(c.warningSoft, c.warning, LeafIcons.WarningAmber)
        BannerKind.Danger -> Triple(c.dangerSoft, c.danger, LeafIcons.ErrorOutline)
    }
    Row(
        modifier.clip(RoundedCornerShape(LeafRadius.lg.dp)).background(bg).padding(LeafSpace.s5.dp),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            Txt(title, Leaf.type.heading, if (kind == BannerKind.Info) c.text else fg)
            Txt(body, Leaf.type.body, c.text)
        }
    }
}

@Composable
fun LeafProgress(fraction: Float, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), motion())
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.border)) {
        Box(Modifier.fillMaxWidth(f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.accent))
    }
}

@Composable
fun LeafTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Leaf.colors
    Column(
        Modifier.focusVisible().clickable(role = Role.Tab, onClick = onClick).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(label, Leaf.type.label, if (selected) c.text else c.textMuted)
        Box(Modifier.padding(top = LeafSpace.s2.dp).height(2.dp).width(24.dp).background(if (selected) c.accent else Color.Transparent))
    }
}

/**
 * A Home task card: icon, name, one-line description. When [enabled] is false the card is dimmed, has no hover or click, and shows
 * [note] (a plain "Not in Leaf yet.") so nobody clicks it and wonders why nothing happens.
 */
@Composable
fun LeafTaskCard(
    title: String, description: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier,
    forceHover: Boolean = false, enabled: Boolean = true, note: String? = null,
) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val focused by src.collectIsFocusedAsState()
    val hov = enabled && (hovered || forceHover)
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Row(
        modifier.focusRing(focused && enabled, c.accent, LeafRadius.lg).clip(shape)
            .background(if (hov) c.hover else c.surface)
            .border(1.dp, if (hov) c.borderInput else c.border, shape)
            .hoverable(src).focusable(enabled, src)
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (!enabled) disabled() }
            .padding(LeafSpace.s5.dp),
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(LeafRadius.lg.dp)).background(if (enabled) c.accentSoft else c.surfaceDisabled),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) c.accent else c.textDisabled) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Txt(title, Leaf.type.heading, if (enabled) c.text else c.textMuted)
            Txt(description, Leaf.type.label, if (enabled) c.textMuted else c.textDisabled)
            if (!enabled && note != null) Txt(note, Leaf.type.caption, c.textMuted)
        }
    }
}

@Composable
fun LeafSurfaceCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Box(modifier.shadow(if (c.isDark) 0.dp else 2.dp, shape).clip(shape).background(c.surface).border(1.dp, c.border, shape).padding(LeafSpace.s6.dp)) { content() }
}

/** 36 dp icon button with a tooltip that doubles as the accessibility label. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LeafIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, selected: Boolean = false) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    androidx.compose.foundation.TooltipArea(
        tooltip = {
            Box(Modifier.shadow(2.dp, RoundedCornerShape(LeafRadius.sm.dp)).background(c.surface, RoundedCornerShape(LeafRadius.sm.dp))
                .border(1.dp, c.border, RoundedCornerShape(LeafRadius.sm.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp)) {
                Txt(label, Leaf.type.caption)
            }
        },
        delayMillis = 500,
    ) {
        Box(
            modifier.size(36.dp).focusRing(focused && enabled, c.accent, LeafRadius.md).clip(shape)
                .background(if (!enabled) Color.Transparent else if (pressed) c.pressed else if (hovered) c.hover else if (selected) c.accentSoft else Color.Transparent)
                .hoverable(src).focusable(enabled, src)
                .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label; this.selected = selected },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(20.dp), tint = if (!enabled) c.textDisabled else if (selected) c.accent else c.text) }
    }
}
