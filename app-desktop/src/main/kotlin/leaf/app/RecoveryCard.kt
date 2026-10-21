package leaf.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** Shown at the top of Home when Leaf found unsaved work from a run that did not end normally (a crash, a power cut, a forced close). */
@Composable
fun RecoveryCard(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val items = state.recoverables
    if (items.isEmpty()) return
    val busy = state.busy != null
    LeafSurfaceCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt(if (items.size == 1) "Leaf did not close properly last time" else "Leaf did not close properly last time: ${items.size} files", Leaf.type.heading)
            Txt("These files had changes that were not saved. Leaf kept a copy of each, so you can get your work back.", Leaf.type.body, c.textMuted)
            items.forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                        Txt(r.name, Leaf.type.body, c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Txt("Changes kept ${agoText(r.savedAt)}", Leaf.type.caption, c.textMuted)
                    }
                    LeafButton("Get my changes back", { state.restoreRecoverable(r) }, kind = ButtonKind.Primary, enabled = !busy)
                    LeafButton("Throw away", { state.discardRecoverable(r) }, kind = ButtonKind.Quiet, enabled = !busy)
                }
            }
            if (items.size > 1) Row { LeafButton("Throw all away", { state.discardAllRecoverables() }, kind = ButtonKind.Secondary, enabled = !busy) }
            Txt("A recovered file opens with your changes but is not saved yet. Press Save to keep them, or Undo to go back to the file as it was.", Leaf.type.caption, c.textMuted)
        }
    }
}
