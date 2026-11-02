package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Organise page offscreen (args = outputDir testdataDir): nothing chosen, pages chosen, and just after a delete; light and dark; smallest window and start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val report = File(args[1], "leaf-test-1-report.pdf")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        for (stateName in listOf("plain", "chosen", "edited", "noblank", "blankfound")) {
            val state = AppState().also { it.open(report, wait = true); it.themeChoice = choice }
            state.openOrganise()
            if (stateName == "blankfound") { // two blank pages put in with "Add a blank page", then found again by looking
                state.selectPage(1); state.insertBlank(); while (state.busy != null) Thread.sleep(10)
                state.selectPage(5); state.insertBlank(); while (state.busy != null) Thread.sleep(10)
            }
            if (stateName == "noblank" || stateName == "blankfound") { state.findBlankPages(wait = true); while (state.busy != null) Thread.sleep(10) }
            if (stateName == "chosen" || stateName == "edited") { state.selectPage(1); state.selectPage(3, ctrl = true); state.selectPage(5, ctrl = true) }
            if (stateName == "edited") { state.duplicateSelection(); while (state.busy != null) Thread.sleep(10) }
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { OrganiseScreen(state, {}, {}) } }
            var t = 0L
            repeat(40) { scene.render(t); t += 50_000_000L; Thread.sleep(40) }
            File(out, "organise-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close(); state.tabs.toList().forEach { it.close() }
        }
    }
    println("organise shots written to $out")
}
