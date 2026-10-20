package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders splash frames offscreen (args = outputDir): the storyboard times from the Brand page, light and dark, plus the reduced-motion frames. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val full = listOf(0, 200, 450, 600, 800, 1100, 1450, 1680)
    val reduced = listOf(0, 100, 600, 1200)
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
        for ((reduce, times) in listOf(false to full, true to reduced)) for (t in times) {
            val scene = ImageComposeScene(480, 300, Density(1f)) { LeafTheme(choice, reduce) { SplashScene(t.toFloat(), reduce) } }
            scene.render(0L)
            val png = scene.render(50_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "splash-${if (reduce) "reduced" else "full"}-${t.toString().padStart(4, '0')}-${choice.name.lowercase()}.png").writeBytes(png)
            scene.close()
        }
    }
    println("splash shots written to $out")
}
