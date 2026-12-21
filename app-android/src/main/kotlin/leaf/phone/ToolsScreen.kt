package leaf.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** A whole-file tool on the Tools list: what it is called, what it does, and its screen. */
class ToolEntry(val screen: Screen, val icon: ImageVector, val title: String, val does: String)

/** The tools that make new files from files, in the order people reach for them. */
val phoneTools = listOf(
    ToolEntry(Screen.Merge, LeafIcons.CallMerge, "Merge files", "Join several PDFs into one, or mix fronts and backs."),
    ToolEntry(Screen.Split, LeafIcons.CallSplit, "Split a file", "Make several smaller PDFs from one."),
    ToolEntry(Screen.Compress, LeafIcons.Compress, "Make a file smaller", "For email and uploads: redraws large pictures."),
    ToolEntry(Screen.Ocr, LeafIcons.Search, "Scan to text", "Make the words in scanned pages searchable."),
    ToolEntry(Screen.Convert, LeafIcons.SwapHoriz, "Convert", "PDF to pictures or text, or pictures to a PDF."),
    ToolEntry(Screen.Protect, LeafIcons.Lock, "Passwords", "Add a password to a copy, or make a copy without one."),
    ToolEntry(Screen.Batch, LeafIcons.GridView, "Batch", "Do one of these to many PDFs at once."),
)

/** Tools: one list of everything that works on whole files. */
@Composable
fun ToolsScreen(app: PhoneApp) {
    ToolPage("Tools", onBack = { app.screen = Screen.Home }) {
        Hint("Each tool makes a new file. The files you choose are never changed.")
        for (t in phoneTools) ToolRow(t.icon, t.title, t.does) { app.openTool(t.screen) }
    }
}

@Composable
fun ToolRow(icon: ImageVector, title: String, does: String, onClick: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafSpace.s10.dp).background(c.surface, shape).border(1.dp, c.border, shape)
            .clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeafIcon(icon, c.accent)
        Column(Modifier.weight(1f).padding(start = LeafSpace.s4.dp)) {
            Txt(title, Leaf.type.label)
            Txt(does, Leaf.type.caption, c.textMuted)
        }
    }
}
