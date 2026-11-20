package leaf.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.pdf.NoteColours
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

private val inkNames = listOf("Black", "Grey", "Green", "Blue", "Red", "Purple")

/** The right-hand "Stamps" panel: ready-made stamps, the person's own, today's date, and what to do with a stamp already on the page. */
@Composable
fun StampsPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadPictures(tab) }
    val busy = state.busy != null
    ToolPanelFrame(LeafIcons.Stamp, "Stamps", "Close the stamps panel", { state.closeStamps() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Put a stamp on a page, like a rubber stamp on paper. Each stamp is one step you can undo.", Leaf.type.caption, c.textMuted)
            LeafToggle(tab.stampDate, { tab.stampDate = it }, "Put today's date under the words")
            Txt("The date is written when you place the stamp, and it stays as it was. It does not change when you open the file later.", Leaf.type.caption, c.textMuted)

            if (tab.stampChosen != null) Txt("Now click the page where it should go, or drag to choose its size. Press Esc to stop.", Leaf.type.label, c.accent)
            else if (tab.pictureSelected != null) Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                Txt("A stamp on the page is picked. Drag it to move it, or drag a corner to make it bigger or smaller. Esc lets go.", Leaf.type.label, c.accent)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Turn left", { state.turnSelectedPicture(false) }, kind = ButtonKind.Secondary, enabled = !busy)
                    LeafButton("Turn right", { state.turnSelectedPicture(true) }, kind = ButtonKind.Secondary, enabled = !busy)
                }
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    TiltRow(state, !busy)
                }
                LeafButton("Delete from the page", { state.deleteSelectedPicture() }, kind = ButtonKind.Quiet, icon = LeafIcons.Delete, enabled = !busy)
            } else if (tab.pictures?.isNotEmpty() == true) Txt("Choose a stamp, then click the page. Or click a picture already on a page to move or resize it.", Leaf.type.caption, c.textMuted)

            Txt("Ready-made stamps", Leaf.type.label)
            StampImages.builtIn.withIndex().chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    row.forEach { (i, s) -> StampTile(state, "b:$i", s.words ?: "Today's date", s.words, s.rgb, tab.stampDate, tab.stampChosen == "b:$i", Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("Your own stamps", Leaf.type.label)
            if (state.stamps.isEmpty()) Txt("None yet. Make one below. They stay on this PC.", Leaf.type.body, c.textMuted)
            state.stamps.forEach { s ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                    StampTile(state, "s:${s.id}", s.words, s.words, s.rgb, tab.stampDate, tab.stampChosen == "s:${s.id}", Modifier.weight(1f))
                    LeafIconButton(LeafIcons.Delete, "Delete the stamp ${s.words} from this PC", { state.deleteStamp(s.id) })
                }
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("Make your own", Leaf.type.label)
            LeafTextInput(tab.stampWords, { tab.stampWords = it.take(40) }, Modifier.fillMaxWidth(), placeholder = "The words, for example Checked by Sam")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                Txt("Colour", Leaf.type.label, modifier = Modifier.padding(end = LeafSpace.s2.dp))
                NoteColours.pens.forEachIndexed { i, rgb ->
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).border(2.dp, if (tab.stampInk == rgb) c.text else Color.Transparent, CircleShape)
                            .focusVisible().clickable(role = Role.RadioButton) { tab.stampInk = rgb }.semantics { selected = tab.stampInk == rgb; contentDescription = inkNames[i] },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(22.dp).clip(CircleShape).background(noteColor(rgb)).border(1.dp, c.borderInput, CircleShape)) }
                }
            }
            val typed = tab.stampWords.isNotBlank()
            if (typed) StampPreview(tab.stampWords, tab.stampInk, tab.stampDate)
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
                LeafButton("Save stamp", { state.saveStamp() }, enabled = typed)
                if (!typed) Txt("Type the words first.", Leaf.type.caption, c.textMuted)
            }
        }
    }
}

@Composable
private fun StampPreview(words: String?, rgb: Int, withDate: Boolean) {
    val c = Leaf.colors
    val bmp = remember(words, rgb, withDate) { StampImages.make(words, rgb, withDate)?.let { pictureOf(it) } }
    Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(LeafRadius.sm.dp)).background(c.page), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, "How the stamp will look", Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun StampTile(state: AppState, id: String, name: String, words: String?, rgb: Int, withDate: Boolean, chosen: Boolean, modifier: Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val bmp = remember(words, rgb, withDate) { StampImages.make(words, rgb, withDate)?.let { pictureOf(it) } }
    Box(
        modifier.height(64.dp).clip(shape).background(if (chosen) c.accentSoft else c.page).border(if (chosen) 2.dp else 1.dp, if (chosen) c.accent else c.border, shape)
            .focusVisible().clickable(role = Role.RadioButton) { state.chooseStamp(id) }.semantics { selected = chosen; contentDescription = "Stamp: $name" },
        contentAlignment = Alignment.Center,
    ) { if (bmp != null) Image(bmp, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit) }
}
