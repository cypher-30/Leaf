package leaf.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.width
import leaf.ui.components.LeafTextInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.ui.components.BannerKind
import leaf.ui.components.ButtonKind
import leaf.ui.components.LeafBanner
import leaf.ui.components.LeafButton
import leaf.ui.components.LeafSlider
import leaf.ui.components.Txt
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** The right-hand "Add picture" panel (F020): choose a picture from a file, click the page to put it down, then move, resize, turn, crop or delete it. */
@Composable
fun AddPicturePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadPictures(tab) }
    val picked = tab.pictures?.firstOrNull { it.id == tab.pictureSelected }
    ToolPanelFrame(LeafIcons.Image, "Add picture", "Close add picture", { state.closeAddPicture() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Put a picture from a file on a page: a logo, a photo, a stamp. Then move it, make it bigger or smaller, turn it or crop it. The file stays where it is; Leaf copies the picture into the PDF.", Leaf.type.caption, c.textMuted)

            val pickers = LocalPickers.current
            LeafButton("Choose a picture...", {
                pickers?.pictures("Choose a picture to add")?.firstOrNull()?.let { state.chooseAddPicture(it) }
            }, kind = ButtonKind.Primary, icon = LeafIcons.Image, enabled = state.busy == null)
            tab.pictureNote?.let { LeafBanner("Leaf cannot use that file", it, BannerKind.Warning, Modifier.fillMaxWidth()) }

            when {
                tab.pictureChosen != null -> Txt("Now click the page where it should go, or drag to choose its size. Press Esc to stop.", Leaf.type.label, c.accent)
                picked != null -> PickedPicture(state, tab)
                tab.pictures?.isNotEmpty() == true -> Txt("Click a picture on the page to move, resize, turn or crop it.", Leaf.type.caption, c.textMuted)
                else -> Txt("No pictures on this file yet. Choose one above.", Leaf.type.body, c.textMuted)
            }
            Txt("Large photos are scaled down to ${PictureFiles.MAX_SIDE} pixels on the long side so the PDF does not grow too much. You can undo any change.", Leaf.type.caption, c.textMuted)
        }
    }
}

@Composable
private fun PickedPicture(state: AppState, tab: DocTab) {
    val c = Leaf.colors
    val idle = state.busy == null
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        val keep = tab.cropKeep
        Txt(if (keep == null) "A picture on the page is picked. Drag it to move it, or drag a corner to make it bigger or smaller. Esc lets go." else "Cropping the picked picture. Esc stops without cutting anything.", Leaf.type.label, c.accent)
        if (keep == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafButton("Turn left", { state.turnSelectedPicture(false) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateLeft, enabled = idle)
                LeafButton("Turn right", { state.turnSelectedPicture(true) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateRight, enabled = idle)
            }
            TiltRow(state, idle)
            Txt("The arrow keys move it 1 point at a time, 10 with Shift.", Leaf.type.caption, c.textMuted)
            LeafButton("Crop...", { state.startCrop() }, kind = ButtonKind.Secondary, icon = LeafIcons.Crop, enabled = idle)
            LeafButton("Delete from the page", { state.deleteSelectedPicture() }, kind = ButtonKind.Quiet, icon = LeafIcons.Delete, enabled = idle)
        } else {
            Txt("Crop: cut away the edges you do not want. Drag the handles on the picture, or use the sliders below. The shaded part on the page is what will be removed.", Leaf.type.caption, c.textMuted)
            for ((side, label, now) in listOf(
                Triple(CropSide.Left, "From the left", keep.left), Triple(CropSide.Right, "From the right", 1f - keep.right),
                Triple(CropSide.Top, "From the top", keep.top), Triple(CropSide.Bottom, "From the bottom", 1f - keep.bottom),
            )) {
                val pct = Math.round(now * 100)
                Txt("$label: $pct%", Leaf.type.caption)
                LeafSlider(pct.toFloat(), { state.trimCrop(side, it) }, 0f..80f, "Cut away from the ${label.removePrefix("From the ")} edge, per cent")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafButton("Crop", { state.applyCrop() }, kind = ButtonKind.Primary, icon = LeafIcons.Crop, enabled = idle)
                LeafButton("Cancel", { state.cancelCrop() }, kind = ButtonKind.Quiet)
            }
        }
    }
}

/** F020: turn the picked picture by any angle. */
@Composable
internal fun TiltRow(state: AppState, enabled: Boolean) {
    var angle by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val deg = angle.trim().toFloatOrNull()
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        LeafTextInput(angle, { angle = it.filter { ch -> ch.isDigit() || ch == '-' || ch == '.' }.take(6) }, Modifier.width(110.dp), placeholder = "Degrees", enabled = enabled)
        LeafButton("Turn by this much", { deg?.let { state.tiltSelectedPicture(it) } }, kind = ButtonKind.Secondary, enabled = enabled && deg != null && deg in -180f..180f && kotlin.math.abs(deg) >= 0.1f)
    }
    Txt("Clockwise; type a minus sign to turn the other way, for example -5 to straighten a tilted photo.", Leaf.type.caption, Leaf.colors.textMuted)
}
