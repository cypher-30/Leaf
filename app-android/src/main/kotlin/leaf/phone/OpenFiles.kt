package leaf.phone

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf

/** Rows for open files (F004): the name, the page and whether there are changes not saved; a tap shows the file, the cross closes it. */
@Composable
fun OpenFilesList(app: PhoneApp, files: List<OpenFile>, shown: OpenFile? = null, onShow: (OpenFile) -> Unit) = ListGroup(files) { f ->
    ListRow(
        f.name, "Page ${f.reader.currentPage + 1} of ${f.reader.pageCount}" + if (f.dirty) " · changes not saved" else "",
        icon = if (f === shown) LeafIcons.Check else LeafIcons.PictureAsPdf, selected = f === shown,
        onClickLabel = if (f === shown) "Stay on ${f.name}" else "Go to ${f.name}", onClick = { onShow(f) },
        end = { IconBtn(LeafIcons.Close, "Close ${f.name}", { app.close(f) }, tint = Leaf.colors.textMuted) },
    )
}

/** The open files, from the name at the top of the reader: go to another, close one, or open one more. */
@Composable
fun OpenFilesDialog(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { onClose(); app.open(uri) } }
    LeafDialog("Open files", onClose, content = {
        OpenFilesList(app, listOf(file) + app.parked, shown = file) { f -> onClose(); if (f !== file) app.show(f) }
        Hint("Each file keeps its page and its changes while Leaf is open.")
    }) {
        LeafButton("Close", onClose)
        LeafButton("Open another", { pick.launch(arrayOf("application/pdf")) }, primary = true, icon = LeafIcons.Add)
    }
}
