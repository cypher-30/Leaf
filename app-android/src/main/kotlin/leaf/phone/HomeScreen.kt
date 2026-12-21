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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    TabPage(app, Tab.Files, footer = {
        LeafButton("Open a PDF", onOpenPicker, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.FolderOpen, enabled = app.opening == null)
    }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            app.opening?.let { name -> Txt("Opening $name…", Leaf.type.body, c.textMuted, Modifier.padding(vertical = LeafSpace.s2.dp)) }
            app.problem?.let { p ->
                ProblemCard(p.title, p.body, onClose = { app.problem = null }, action = p.forget?.let { uri ->
                    { LeafButton("Remove it from Recent files", { app.forget(uri) }) }
                })
            }
            SectionTitle("Recent files")
            if (app.recents.isEmpty()) Txt("Files you open appear here, so you can come back to them in one tap.", Leaf.type.body, c.textMuted, Modifier.padding(horizontal = LeafSpace.s2.dp))
            else ListGroup(app.recents) { r -> RecentRow(r, { app.open(android.net.Uri.parse(r.uri), fromRecents = true) }, { app.forget(r.uri) }) }
            Txt("Leaf works offline. Your files never leave this phone.", Leaf.type.caption, c.textMuted, Modifier.padding(horizontal = LeafSpace.s2.dp, vertical = LeafSpace.s3.dp))
        }
    }
}

@Composable
private fun RecentRow(r: RecentFile, onOpen: () -> Unit, onForget: () -> Unit) {
    val c = Leaf.colors
    val whenText = DateUtils.getRelativeTimeSpanString(r.openedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    val where = if (r.pages > 0) "page ${r.page + 1} of ${r.pages}" else ""
    ListRow(
        r.name, listOf("Opened $whenText".replace("Opened 0 minutes ago", "Opened just now"), where).filter { it.isNotEmpty() }.joinToString(" · "),
        icon = LeafIcons.PictureAsPdf, onClickLabel = "Open ${r.name}", onClick = onOpen,
        end = { IconBtn(LeafIcons.Close, "Remove ${r.name} from Recent files (the file itself stays)", onForget, tint = c.textMuted) },
    )
}
