package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Renders the Contents list panel offscreen (args = outputDir testdataDir): reading, editing with nothing chosen, editing with an entry chosen,
 * and a file with no contents list; light and dark. The panel is drawn on its own at the width it has in the reader.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val report = File(args[1], "leaf-test-1-report.pdf")
    val scan = File(args[1], "leaf-test-3-scan.pdf")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
        for (stateName in listOf("reading", "editing", "chosen", "none", "none-editing")) {
            val state = AppState().also { it.open(if (stateName.startsWith("none")) scan else report, wait = true); it.themeChoice = choice }
            if (stateName == "chosen") state.goToPage(4)
            val scene = ImageComposeScene(320, 640, Density(1f)) {
                LeafTheme(choice, state.reduceMotion) {
                    Box(Modifier.fillMaxSize().background(Leaf.colors.surface)) {
                        ContentsPanel(state, Modifier.fillMaxSize(), startEditing = stateName == "editing" || stateName == "chosen" || stateName == "none-editing", startChosen = if (stateName == "chosen") listOf(2, 0) else null)
                    }
                }
            }
            var t = 0L
            repeat(30) { scene.render(t); t += 50_000_000L; Thread.sleep(30) }
            File(out, "contents-$stateName-${choice.name.lowercase()}.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close(); state.tabs.toList().forEach { it.close() }
        }
    }
    println("contents shots written to $out")
}
