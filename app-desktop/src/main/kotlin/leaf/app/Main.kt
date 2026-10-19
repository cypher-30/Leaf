package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTheme
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

private fun pickFile(parent: Frame, title: String, save: Boolean, suggested: String? = null): File? {
    val d = FileDialog(parent, title, if (save) FileDialog.SAVE else FileDialog.LOAD)
    if (!save) d.setFilenameFilter { _, n -> n.endsWith(".pdf", ignoreCase = true) }
    if (suggested != null) d.file = suggested
    d.isVisible = true
    val name = d.file ?: return null
    return File(d.directory, if (save && !name.endsWith(".pdf", true)) "$name.pdf" else name)
}

@Composable
private fun Home(onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Leaf.colors.bg), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(LeafIcons.PictureAsPdf, null, Modifier.size(56.dp), tint = Leaf.colors.accent)
        Spacer(Modifier.height(LeafSpace.s6.dp))
        Txt("Leaf", Leaf.type.display)
        Spacer(Modifier.height(LeafSpace.s3.dp))
        Txt("Open a PDF to read it, turn or delete pages, and save it safely.", Leaf.type.body, Leaf.colors.textMuted)
        Spacer(Modifier.height(LeafSpace.s7.dp))
        LeafButton("Open a PDF", onOpen, icon = LeafIcons.FolderOpen)
    }
}

@Composable
private fun DiscardDialog(onKeep: () -> Unit, onDiscard: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Leaf.colors.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(420.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                Txt("You have changes that are not saved", Leaf.type.title)
                Txt("If you continue, these changes are lost. Use Save or Save a copy first to keep them.", Leaf.type.body, Leaf.colors.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Keep editing", onKeep)
                    LeafButton("Discard changes", onDiscard, kind = ButtonKind.Danger)
                }
            }
        }
    }
}

@Composable
private fun OpenLinkDialog(address: String, onCancel: () -> Unit, onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Leaf.colors.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(480.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                Txt("Open this link?", Leaf.type.title)
                Txt("This PDF wants to open the address below in your browser or email program. Only continue if you trust the PDF.", Leaf.type.body, Leaf.colors.textMuted)
                Txt(address, Leaf.type.body)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                    LeafButton("Open link", onOpen)
                    LeafButton("Cancel", onCancel, kind = ButtonKind.Secondary)
                }
            }
        }
    }
}

fun main(args: Array<String>) = application {
    val state = AppState()
    val frameRef = arrayOfNulls<Frame>(1)
    args.firstOrNull()?.let { state.open(File(it)) }
    Window(
        onCloseRequest = {
            if (state.doc?.dirty == true) state.askDiscard = { exitApplication() } else exitApplication()
        },
        title = state.doc?.let { "${if (it.dirty) "* " else ""}${it.sourceName} - Leaf" } ?: "Leaf",
        icon = BitmapPainter(useResource("leaf-icon.png", ::loadImageBitmap)),
        state = WindowState(width = 1280.dp, height = 860.dp),
        onPreviewKeyEvent = { e ->
            if (e.type != KeyEventType.KeyDown || !e.isCtrlPressed) false else when (e.key) {
                Key.O -> { pickFile(frameRef[0]!!, "Open a PDF", false)?.let { state.open(it) }; true }
                Key.S -> {
                    if (e.isShiftPressed) { saveCopyDialog(frameRef[0]!!, state) } else state.save(); true
                }
                Key.Z -> { if (e.isShiftPressed) state.redo() else state.undo(); true }
                Key.Y -> { state.redo(); true }
                else -> false
            }
        },
    ) {
        frameRef[0] = window
        LeafTheme(state.themeChoice, state.reduceMotion) {
            Box(Modifier.fillMaxSize()) {
                if (state.doc == null) {
                    Home { pickFile(window, "Open a PDF", false)?.let { state.open(it) } }
                    state.message?.let {
                        LeafBanner(it.title, it.body, BannerKind.Danger, Modifier.align(Alignment.TopCenter).padding(LeafSpace.s7.dp).widthIn(max = 640.dp))
                    }
                } else {
                    Reader(state, onOpen = { pickFile(window, "Open a PDF", false)?.let { state.open(it) } }, onSaveCopy = { saveCopyDialog(window, state) })
                }
                state.askOpenLink?.let { a ->
                    OpenLinkDialog(a, onCancel = { state.askOpenLink = null }, onOpen = { state.askOpenLink = null; state.openLinkInBrowser(a) })
                }
                state.askDiscard?.let { go ->
                    DiscardDialog(onKeep = { state.askDiscard = null }, onDiscard = { state.askDiscard = null; go() })
                }
            }
        }
    }
}

private fun saveCopyDialog(parent: Frame, state: AppState) {
    val d = state.doc ?: return
    val suggested = d.sourceName.removeSuffix(".pdf") + " (copy).pdf"
    pickFile(parent, "Save a copy", true, suggested)?.let { state.saveCopy(it) }
}
