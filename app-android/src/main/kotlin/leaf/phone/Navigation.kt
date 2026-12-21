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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.indication
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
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
        Spacer(Modifier.fillMaxWidth().height(LeafTouch.tabBar.dp + 1.dp)) // room for the shared tab bar MainActivity draws over the tabs
    }
}

/** Which tab a screen belongs to, or null when the tab bar is hidden (the reader, a tool, Settings opened from the reader). */
fun tabOf(app: PhoneApp, s: Screen): Tab? = when (s) {
    Screen.Home -> Tab.Files
    Screen.Tools -> Tab.Tools
    Screen.Settings -> if (app.settingsFrom == Screen.Reader && app.file != null) null else Tab.Settings
    else -> null
}

/**
 * The tab bar, drawn once for all three tabs (MainActivity) so it can move: the green pill travels to the chosen tab with a little
 * spring, its leading edge first and the trailing edge catching up, the chosen icon pops and the colours fade across. With Android's
 * animations off, everything just switches.
 */
@Composable
fun TabBar(app: PhoneApp, current: Tab, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val reduce = leaf.ui.theme.LocalReduceMotion.current
    val pills = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<Tab, androidx.compose.ui.geometry.Rect>() }
    var origin by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val left = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(Float.NaN) }
    val right = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(Float.NaN) }
    val target = pills[current]
    androidx.compose.runtime.LaunchedEffect(current, target) {
        val r = target ?: return@LaunchedEffect
        val tl = r.left - origin.x; val tr = r.right - origin.x
        if (left.value.isNaN() || reduce) { left.snapTo(tl); right.snapTo(tr); return@LaunchedEffect }
        // the edge in front leads (stiff spring), the one behind follows (softer): the pill stretches as it goes, then settles
        val goingRight = tr > right.value
        val lead = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.75f, stiffness = 700f)
        val follow = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.65f, stiffness = 260f)
        kotlinx.coroutines.coroutineScope {
            launch { left.animateTo(tl, if (goingRight) follow else lead) }
            launch { right.animateTo(tr, if (goingRight) lead else follow) }
        }
    }
    Column(modifier.fillMaxWidth().background(c.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(
            Modifier.fillMaxWidth().height(LeafTouch.tabBar.dp).navigationBarsPadding()
                .onGloballyPositioned { origin = it.positionInRoot() }
                .drawBehind {
                    val r = pills[current] ?: return@drawBehind
                    val l = if (left.value.isNaN()) r.left - origin.x else left.value
                    val rr = if (right.value.isNaN()) r.right - origin.x else right.value
                    val top = r.top - origin.y
                    drawRoundRect(c.accentSoft, androidx.compose.ui.geometry.Offset(l, top), androidx.compose.ui.geometry.Size(rr - l, r.height), androidx.compose.ui.geometry.CornerRadius(r.height / 2))
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (t in Tab.entries) {
                val on = t == current
                val press = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val tint by androidx.compose.animation.animateColorAsState(if (on) c.accent else c.textMuted, androidx.compose.animation.core.tween(if (reduce) 0 else leaf.ui.theme.LeafMotion.base), label = "tab icon")
                val word by androidx.compose.animation.animateColorAsState(if (on) c.text else c.textMuted, androidx.compose.animation.core.tween(if (reduce) 0 else leaf.ui.theme.LeafMotion.base), label = "tab label")
                // the chosen icon pops: a quick squeeze, then a springy return (not on first show)
                val pop = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
                var seen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(on) }
                androidx.compose.runtime.LaunchedEffect(on) {
                    if (on && !seen && !reduce) { pop.snapTo(0.72f); pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.35f, stiffness = 500f)) }
                    seen = on
                }
                Column(
                    Modifier.weight(1f).fillMaxSize()
                        // the whole cell is the touch target; the ripple shows in the pill only, as Android's own tab bars do
                        .clickable(press, indication = null, role = Role.Tab, onClickLabel = "Go to ${t.label}") { if (!on) { if (t == Tab.Settings) app.openSettings() else app.screen = t.screen } }
                        .semantics { selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    // where the pill sits for this tab; the pill itself is drawn once, behind the row, and travels between these
                    Box(
                        Modifier.size(LeafTouch.handleWidth.dp * 2, LeafTouch.handleWidth.dp).onGloballyPositioned { pills[t] = it.boundsInRoot() }
                            .clip(RoundedCornerShape(LeafRadius.full.dp)).indication(press, androidx.compose.foundation.LocalIndication.current),
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) { LeafIcon(t.icon, tint) } }
                    Txt(t.label, Leaf.type.caption, word, modifier = Modifier.padding(top = LeafSpace.s1.dp), maxLines = 1)
                }
            }
        }
    }
}
