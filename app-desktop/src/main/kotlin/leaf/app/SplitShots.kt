package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.pdf.SplitMode
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Split page offscreen (args = outputDir testdataDir): empty, filled and with a problem, light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val report = File(args[1], "leaf-test-1-report.pdf")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        for (stateName in listOf("empty", "filled", "error")) {
            val state = AppState().also { it.themeChoice = choice; it.openSplit() }
            if (stateName != "empty") {
                state.setSplitSource(report, wait = true)
                state.splitMode = SplitMode.EveryFewPages; state.splitFew = if (stateName == "error") "11" else "4"
                state.nameUsePages = true
            }
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { SplitScreen(state, {}, {}, {}) } }
            repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "split-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
    }
    println("split shots written to $out")
}
