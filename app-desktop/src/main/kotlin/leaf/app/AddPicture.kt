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

            LeafButton("Choose a picture...", {
                val d = java.awt.FileDialog(null as java.awt.Frame?, "Choose a picture to add", java.awt.FileDialog.LOAD)
                d.setFilenameFilter { _, n -> n.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".gif") || it.endsWith(".bmp") } }
                d.isVisible = true
                d.file?.let { state.chooseAddPicture(java.io.File(d.directory, it)) }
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
        Txt("A picture on the page is picked. Drag it to move it, or drag a corner to make it bigger or smaller. Esc lets go.", Leaf.type.label, c.accent)
        val keep = tab.cropKeep
        if (keep == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafButton("Turn left", { state.turnSelectedPicture(false) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateLeft, enabled = idle)
                LeafButton("Turn right", { state.turnSelectedPicture(true) }, kind = ButtonKind.Secondary, icon = LeafIcons.RotateRight, enabled = idle)
            }
            LeafButton("Crop...", { state.startCrop() }, kind = ButtonKind.Secondary, icon = LeafIcons.Crop, enabled = idle)
            LeafButton("Delete from the page", { state.deleteSelectedPicture() }, kind = ButtonKind.Quiet, icon = LeafIcons.Delete, enabled = idle)
        } else {
            Txt("Crop: cut away the edges you do not want. The shaded part on the page is what will be removed.", Leaf.type.caption, c.textMuted)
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
