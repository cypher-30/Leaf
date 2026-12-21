package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the right-click menus offscreen (args = outputDir testdataDir): page menu in the reader, thumbnail menu in Organise, one with nothing chosen; light and dark. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-menu-shot").toFile()
    val pdf = File(work, "Allotment plan.pdf").also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) }
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, make) in listOf<Pair<String, (AppState) -> List<MenuItem>>>(
        "reader" to { s -> readerPageMenu(s, 2) },
        "organise" to { s -> s.selectPage(1); s.selectPage(3, ctrl = true); organisePageMenu(s, {}) },
        "organise-none" to { s -> s.clearSelection(); organisePageMenu(s, {}) },
    )) {
        val state = AppState().also { it.themeChoice = choice; it.open(pdf, wait = true) }
        val items = make(state)
        val scene = ImageComposeScene(420, 440, Density(1f)) { LeafTheme(choice, state.reduceMotion) { Box(Modifier.fillMaxSize().background(Leaf.colors.canvas)) { ContextMenu(IntOffset(60, 30), items, "menu") {} } } }
        repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
        File(out, "menu-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close(); state.tabs.toList().forEach { it.close() }
    }
    work.deleteRecursively()
    println("menu shots written to $out")
}
