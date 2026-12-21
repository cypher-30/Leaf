package leaf.phone

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** Home: open a PDF, or pick up a recent one. */
@Composable
fun HomeScreen(app: PhoneApp, onOpenPicker: () -> Unit) {
    val c = Leaf.colors
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp, end = LeafSpace.s2.dp, top = LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_leaf_foreground), contentDescription = null, modifier = Modifier.size(LeafSpace.s9.dp))
            Txt("Leaf", Leaf.type.display, modifier = Modifier.weight(1f).padding(start = LeafSpace.s2.dp).semantics { heading() })
            IconBtn(LeafIcons.Settings, "Settings", app::openSettings)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(LeafSpace.s5.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Open a PDF", onOpenPicker, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.FolderOpen, enabled = app.opening == null)
                    LeafButton("Tools: merge, split and more", { app.openTool(Screen.Tools) }, Modifier.fillMaxWidth(), icon = LeafIcons.GridView)
                    Txt("Leaf works offline. Your files never leave this phone.", Leaf.type.caption, c.textMuted)
                }
            }
            app.opening?.let { name -> item { Txt("Opening $name…", Leaf.type.body, c.textMuted, Modifier.padding(vertical = LeafSpace.s2.dp)) } }
            app.problem?.let { p ->
                item {
                    ProblemCard(p.title, p.body, onClose = { app.problem = null }, action = p.forget?.let { uri ->
                        { LeafButton("Remove it from Recent files", { app.forget(uri) }) }
                    })
                }
            }
            item { Spacer(Modifier.height(LeafSpace.s3.dp)); Txt("Recent files", Leaf.type.heading, modifier = Modifier.semantics { heading() }) }
            if (app.recents.isEmpty()) item {
                Txt("Files you open appear here, so you can come back to them in one tap.", Leaf.type.body, c.textMuted)
            }
            items(app.recents, key = { it.uri }) { r -> RecentRow(r, { app.open(android.net.Uri.parse(r.uri), fromRecents = true) }, { app.forget(r.uri) }) }
        }
    }
}

@Composable
private fun RecentRow(r: RecentFile, onOpen: () -> Unit, onForget: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    val whenText = DateUtils.getRelativeTimeSpanString(r.openedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    val where = if (r.pages > 0) "page ${r.page + 1} of ${r.pages}" else ""
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp).background(c.surface, shape).border(1.dp, c.border, shape)
            .clickable(role = Role.Button, onClickLabel = "Open ${r.name}", onClick = onOpen).padding(start = LeafSpace.s4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeafIcon(LeafIcons.PictureAsPdf, c.accent)
        Column(Modifier.weight(1f).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp)) {
            Txt(r.name, Leaf.type.label, maxLines = 2)
            Txt(listOf("Opened $whenText".replace("Opened 0 minutes ago", "Opened just now"), where).filter { it.isNotEmpty() }.joinToString(" · "), Leaf.type.caption, c.textMuted, maxLines = 1)
        }
        Box { IconBtn(LeafIcons.Close, "Remove ${r.name} from Recent files (the file itself stays)", onForget, tint = c.textMuted) }
    }
}
