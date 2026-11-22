package leaf.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import androidx.compose.ui.graphics.asSkiaBitmap
import java.io.File
import kotlin.math.abs

/** Measuring only (SharpCheck sets leaf.pageProbe): where each reader page was placed on screen, in real pixels, and the size of its picture. */
object PageProbe {
    val enabled: Boolean = System.getProperty("leaf.pageProbe") != null
    class Placed(val x: Float, val y: Float, val w: Int, val h: Int, val picW: Int)
    val pages = java.util.concurrent.ConcurrentHashMap<Int, Placed>()
}

/**
 * Sharpness check (args = outputDir pdf): draws the reader offscreen at a display scale (LEAF_SHOT_SCALE, default 1.5, the user's
 * screen) and compares the first page as it appears on screen with PDFium's own picture of that page at the same pixel size.
 * If Leaf draws the page picture 1:1 on whole pixels the two are the same; any blur from stretching shows up as a difference.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val pdf = File(args[1])
    val scale = (System.getenv("LEAF_SHOT_SCALE") ?: "1.5").toFloat()
    val (w, h) = (System.getenv("LEAF_SHOT_SIZE") ?: "1920x1080").split("x").map { it.toInt() }
    val theme = if (System.getenv("LEAF_SHOT_THEME") == "dark") ThemeChoice.Dark else ThemeChoice.Light
    val state = AppState().also { it.themeChoice = theme; it.open(pdf, wait = true) }
    val scene = ImageComposeScene(w, h, Density(scale)) {
        LeafTheme(theme, state.reduceMotion) { Box(Modifier.fillMaxSize()) { Reader(state, onHome = {}, onOpen = {}, onSaveCopy = {}) } }
    }
    // Frames until page 1 is placed and its picture is in the cache (the render runs on its own thread), then a few more to draw it.
    var t = 0L
    for (k in 0 until 300) {
        scene.render(t); t += 50_000_000L; Thread.sleep(50)
        val placed = PageProbe.pages[0]
        if (placed != null && state.cache.get("${state.revision}:0:${placed.picW}") != null && k > 20) break
    }
    repeat(5) { scene.render(t); t += 50_000_000L; Thread.sleep(50) }
    val shot = scene.render(t)
    // Draw cost: the same view drawn 40 times (an offscreen frame draws everything, so this is what every page costs per frame)
    val frames = DoubleArray(40) { val s0 = System.nanoTime(); scene.render(t); t += 16_000_000L; (System.nanoTime() - s0) / 1e6 }.sorted()
    println("draw one frame: median %.1f ms, p90 %.1f ms".format(frames[20], frames[36]))
    File(out, (System.getenv("LEAF_SHOT_NAME") ?: "sharp-${(scale * 100).toInt()}") + ".png").writeBytes(shot.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    val p = PageProbe.pages[0] ?: error("page 1 was not placed; is leaf.pageProbe set?")
    println("page 1 box: x=${p.x} y=${p.y} size=${p.w}x${p.h} px, picture width ${p.picW} px")
    // PDFium's picture at the size Leaf asked for, and at exactly the box size
    val direct = state.doc!!.view.render(0, p.w)
    val screen = org.jetbrains.skia.Bitmap.makeFromImage(shot)
    // Compare an inner patch (away from the border and shadow): the top-left text area of the page
    val x0 = Math.round(p.x); val y0 = Math.round(p.y)
    val pw = minOf(p.w, direct.width) - 8; val ph = minOf(p.h, direct.height, h - y0) - 8
    var sum = 0L; var n = 0L; var maxD = 0; var inkSum = 0L; var inkN = 0L
    for (yy in 4 until ph step 1) for (xx in 4 until pw step 1) {
        val sx = x0 + xx; val sy = y0 + yy
        if (sx >= w || sy >= h) continue
        val c = screen.getColor(sx, sy)
        val i = (yy * direct.width + xx) * 4
        val dr = abs(((c shr 16) and 0xFF) - (direct.bgra[i].toInt() and 0xFF))
        val dg = abs(((c shr 8) and 0xFF) - (direct.bgra[i + 1].toInt() and 0xFF))
        val db = abs((c and 0xFF) - (direct.bgra[i + 2].toInt() and 0xFF))
        val d = maxOf(dr, dg, db); sum += d; n++; if (d > maxD) maxD = d
        if ((direct.bgra[i].toInt() and 0xFF) < 200) { inkSum += d; inkN++ }
    }
    val mean = sum.toDouble() / n
    val ink = inkSum.toDouble() / maxOf(1L, inkN)
    println("scale $scale: compared $n pixels, mean difference %.3f, largest %d; on the $inkN ink pixels mean %.2f (0 = drawn 1:1, sharp)".format(mean, maxD, ink))
    // The same text patch from the screen and from PDFium, side by side and 3x enlarged, for the eye
    val px = 60; val py = 420; val cw = 400; val ch = 140
    val cmp = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(cw * 2 + 10, ch) }
    val cv = org.jetbrains.skia.Canvas(cmp)
    cv.clear(0xFFFF00FF.toInt())
    val directImg = direct.toImageBitmap()
    cv.drawImageRect(shot, org.jetbrains.skia.Rect.makeXYWH((x0 + px).toFloat(), (y0 + py).toFloat(), cw.toFloat(), ch.toFloat()), org.jetbrains.skia.Rect.makeXYWH(0f, 0f, cw.toFloat(), ch.toFloat()))
    cv.drawImageRect(org.jetbrains.skia.Image.makeFromBitmap((directImg as androidx.compose.ui.graphics.ImageBitmap).asSkiaBitmap()), org.jetbrains.skia.Rect.makeXYWH(px.toFloat(), py.toFloat(), cw.toFloat(), ch.toFloat()), org.jetbrains.skia.Rect.makeXYWH(cw + 10f, 0f, cw.toFloat(), ch.toFloat()))
    File(out, "sharp-${(scale * 100).toInt()}-patch.png").writeBytes(org.jetbrains.skia.Image.makeFromBitmap(cmp).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    File(out, "sharp-${(scale * 100).toInt()}.txt").writeText("box x=${p.x} y=${p.y} ${p.w}x${p.h} pic ${p.picW}\nmean %.3f max %d\n".format(mean, maxD))
    scene.close(); state.tabs.toList().forEach { it.close() }
    @Suppress("UNUSED_VARIABLE") val unused = Image::class
}
