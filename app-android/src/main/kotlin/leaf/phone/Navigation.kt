package leaf.phone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTouch

/** Leaf's three main places on the phone, kept in a tab bar at the bottom (as phone apps do), not as buttons on Home. */
enum class Tab(val label: String, val icon: ImageVector, val screen: Screen) {
    Files("Files", LeafIcons.Home, Screen.Home), Tools("Tools", LeafIcons.GridView, Screen.Tools), Settings("Settings", LeafIcons.Settings, Screen.Settings),
}

/**
 * A top-level page: a large title at the top (with Leaf's logo on Files), the page, and the tab bar at the bottom. Back on Tools or
 * Settings goes to Files, as on other phone apps; Back on Files leaves Leaf.
 */
@Composable
fun TabPage(app: PhoneApp, tab: Tab, footer: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) {
    val c = Leaf.colors
    if (tab != Tab.Files) BackHandler { app.screen = Screen.Home }
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tab == Tab.Files) androidx.compose.foundation.Image(painterResource(R.drawable.ic_leaf_foreground), contentDescription = null, modifier = Modifier.size(LeafSpace.s9.dp))
            Txt(if (tab == Tab.Files) "Leaf" else tab.label, Leaf.type.display, modifier = Modifier.weight(1f).padding(start = if (tab == Tab.Files) LeafSpace.s2.dp else LeafSpace.s0.dp).semantics { heading() })
        }
        Column(Modifier.weight(1f).fillMaxWidth(), content = body)
        if (footer != null) Box(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp)) { footer() }
        Spacer(Modifier.navigationBarsPadding().fillMaxWidth().height(if (app.tabBarPx > 0) with(androidx.compose.ui.platform.LocalDensity.current) { app.tabBarPx.toDp() } else LeafTouch.tabBar.dp + 1.dp)) // room for the shared tab bar MainActivity draws over the tabs
    }
}

/** Which tab a screen belongs to, or null when the tab bar is hidden (the reader, a tool, Settings opened from the reader). */
fun tabOf(app: PhoneApp, s: Screen): Tab? = when (s) {
    Screen.Home -> Tab.Files
    Screen.Tools -> Tab.Tools
    Screen.Settings -> if (app.settingsFrom == Screen.Reader && app.file != null) null else Tab.Settings
    else -> null
}

/** How the pill's front and back edges follow a tap: no bounce, the back edge a little later, so the pill draws out and gathers itself. */
private const val PILL_FRONT = 1100f
private const val PILL_BACK = 420f
/** How much thinner the pill gets while it is drawn out by a whole tab. */
private const val PILL_THIN = 0.35f

/**
 * The tab bar, drawn once for all three tabs (MainActivity) so its pill can travel: the front edge leads, the back edge follows, it thins a
 * little while stretched and comes to rest without bouncing, and each icon takes its colour as the pill covers it. Everything is worked
 * out from the tab's place in the row and drawn without laying anything out again. Android's own navigation area lies below the bar.
 * With Android's animations off, everything just switches.
 */
@Composable
fun TabBar(app: PhoneApp, current: Tab, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val reduce = leaf.ui.theme.LocalReduceMotion.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // places in tabs, 0 = the first
    val front = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(current.ordinal.toFloat()) }
    val back = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(current.ordinal.toFloat()) }
    androidx.compose.runtime.LaunchedEffect(current, reduce) {
        val to = current.ordinal.toFloat()
        if (reduce) { front.snapTo(to); back.snapTo(to) } else {
            launch { front.animateTo(to, androidx.compose.animation.core.spring(stiffness = PILL_FRONT, visibilityThreshold = PILL_REST)) }
            launch { back.animateTo(to, androidx.compose.animation.core.spring(stiffness = PILL_BACK, visibilityThreshold = PILL_REST)) }
        }
    }
    Column(modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().onSizeChanged { app.tabBarPx = it.height }) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafTouch.tabBar.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min).drawBehind {
                val cell = size.width / Tab.entries.size
                val w = LeafTouch.tabPillWidth.dp.toPx(); val full = LeafTouch.tabPillHeight.dp.toPx()
                val a = minOf(front.value, back.value); val b = maxOf(front.value, back.value)
                val h = full * (1f - PILL_THIN * (b - a).coerceAtMost(1f))
                val left = (if (rtl) Tab.entries.size - 1 - b else a) * cell + (cell - w) / 2
                val top = LeafSpace.s2.dp.toPx() + (full - h) / 2
                drawRoundRect(c.accentSoft, androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w + (b - a) * cell, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
            },
        ) {
            for (t in Tab.entries) {
                val on = t == current
                val word by androidx.compose.animation.animateColorAsState(if (on) c.text else c.textMuted, androidx.compose.animation.core.tween(if (reduce) 0 else leaf.ui.theme.LeafMotion.base), label = "tab label")
                /** How much of this tab the pill covers now, 0 to 1. */
                fun covered() = (1f - kotlin.math.abs((front.value + back.value) / 2 - t.ordinal) * 2f).coerceIn(0f, 1f)
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        // the whole cell is the touch target; the pill setting off is the answer to a tap (a ripple looked like a second, grey pill)
                        .clickable(null, indication = null, role = Role.Tab, onClickLabel = "Go to ${t.label}") { if (!on) { if (t == Tab.Settings) app.openSettings() else app.screen = t.screen } }
                        .semantics { selected = on }
                        .padding(vertical = LeafSpace.s2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp),
                ) {
                    Box(
                        Modifier.size(LeafTouch.tabPillWidth.dp, LeafTouch.tabPillHeight.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LeafIcon(t.icon, c.textMuted, Modifier.graphicsLayer { alpha = 1f - covered() })
                        LeafIcon(t.icon, c.accent, Modifier.graphicsLayer { alpha = covered() })
                    }
                    Txt(t.label, Leaf.type.caption, word, maxLines = 1)
                }
            }
        }
    }
}

/** Close enough to its place (in tabs) to stop: well under a pixel. */
private const val PILL_REST = 0.0005f
