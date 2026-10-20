package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.Catalogue
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the catalogue offscreen in light and dark so the result can be inspected without a window. */
fun main(args: Array<String>) {
    val dir = File(args[0]).also { it.mkdirs() }
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
        val scene = ImageComposeScene(1100, 1000, Density(1f)) { LeafTheme(choice) { Catalogue() } }
        scene.render(0L)
        val img = scene.render(1_000_000_000L)
        File(dir, "catalogue-${choice.name.lowercase()}.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
    println("shots written to $dir")
}
