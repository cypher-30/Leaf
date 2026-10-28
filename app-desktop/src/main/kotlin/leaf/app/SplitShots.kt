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
    val scan = File(args[1], "leaf-test-3-scan.pdf")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860), "tall" to (1280 to 1800))) {
        for (stateName in listOf("empty", "filled", "error", "bookmark", "bookmark-filtered", "bookmark-error", "size", "size-big", "size-working", "size-error")) {
            if (name == "tall" && stateName !in listOf("filled", "bookmark", "bookmark-filtered", "size", "size-big")) continue // the tall picture is for the file list at the bottom
            val state = AppState().also { it.themeChoice = choice; it.openSplit() }
            if (stateName in listOf("filled", "error")) {
                state.setSplitSource(report, wait = true)
                state.splitMode = SplitMode.EveryFewPages; state.splitFew = if (stateName == "error") "11" else "4"
                state.nameUsePages = true
            }
            if (stateName.startsWith("bookmark")) {
                state.setSplitSource(report, wait = true)
                state.splitMode = SplitMode.ByBookmark; state.splitLevel = 1
                if (stateName == "bookmark-filtered") state.splitPattern = "^\\d+\\."
                if (stateName == "bookmark-error") state.splitPattern = "zzz"
            }
            if (stateName.startsWith("size")) {
                state.setSplitSource(scan, wait = true)
                state.splitMode = SplitMode.BySize
                state.splitMegabytes = when (stateName) { "size-big" -> "0.06"; "size-error" -> "abc"; else -> "0.3" }
                if (stateName == "size" || stateName == "size-big") kotlinx.coroutines.runBlocking { state.previewSizePlan() }
            }
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { SplitScreen(state, {}, {}, {}) } }
            if (stateName == "size-working") scene.render(0L) else repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "split-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
    }
    println("split shots written to $out")
}
