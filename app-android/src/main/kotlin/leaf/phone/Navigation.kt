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
        TabBar(app, tab)
    }
}

@Composable
private fun TabBar(app: PhoneApp, current: Tab) {
    val c = Leaf.colors
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(Modifier.fillMaxWidth().height(LeafTouch.tabBar.dp).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
            for (t in Tab.entries) {
                val on = t == current
                val press = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Column(
                    Modifier.weight(1f).fillMaxSize()
                        // the whole cell is the touch target; the ripple shows in the pill only, as Android's own tab bars do
                        .clickable(press, indication = null, role = Role.Tab, onClickLabel = "Go to ${t.label}") { if (!on) { if (t == Tab.Settings) app.openSettings() else app.screen = t.screen } }
                        .semantics { selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    // the chosen tab's icon sits on a soft green pill, as Material marks the place you are
                    Box(
                        Modifier.size(LeafTouch.handleWidth.dp * 2, LeafTouch.handleWidth.dp).clip(RoundedCornerShape(LeafRadius.full.dp))
                            .background(if (on) c.accentSoft else c.surface).indication(press, androidx.compose.foundation.LocalIndication.current),
                        contentAlignment = Alignment.Center,
                    ) { LeafIcon(t.icon, if (on) c.accent else c.textMuted) }
                    Txt(t.label, Leaf.type.caption, if (on) c.text else c.textMuted, modifier = Modifier.padding(top = LeafSpace.s1.dp), maxLines = 1)
                }
            }
        }
    }
}
