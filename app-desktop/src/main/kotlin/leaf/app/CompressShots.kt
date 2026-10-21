package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Compress page offscreen (args = outputDir testdataDir): empty, filled, done and nothing-saved, light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val scan = File(args[1], "leaf-test-3-scan.pdf")
    val work = java.nio.file.Files.createTempDirectory("leaf-compress-shot").toFile()
    val src = File(work, "Allotment scan.pdf").also { scan.copyTo(it) }
    val flat = File(work, "Membership form.pdf").also { File(args[1], "leaf-test-2-form.pdf").copyTo(it) }
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        for (stateName in listOf("empty", "filled", "done", "nothing")) {
            val state = AppState().also { it.themeChoice = choice; it.openCompress() }
            if (stateName != "empty") state.setCompressSource(if (stateName == "nothing") flat else src, wait = true)
            if (stateName == "done") { state.compressPreset = leaf.pdf.CompressPreset.Balanced; state.compress(wait = true) }
            if (stateName == "nothing") { state.compressPreset = leaf.pdf.CompressPreset.Light; state.compress(wait = true) }
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { CompressScreen(state, {}, {}, {}, {}) } }
            repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "compress-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
    }
    work.deleteRecursively()
    println("compress shots written to $out")
}
