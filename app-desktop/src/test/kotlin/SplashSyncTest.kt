import leaf.ui.theme.DarkColors
import leaf.ui.theme.LeafPhoneMotion
import leaf.ui.theme.LightColors
import leaf.ui.theme.foldedFlap
import leaf.ui.theme.splashFrame
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The phone's launch screen (XML, played by Android itself) shows the same fold, times and colours as the shared splash (SplashArt.kt). */
class SplashSyncTest {
    private val res = File("../app-android/src/main/res")
    private val moving = File(res, "drawable/leaf_launch_moving.xml").readText()
    private fun attr(property: String, name: String) = Regex("propertyName=\"$property\"[^>]*android:$name=\"([^\"]*)\"").find(moving)?.groupValues?.get(1) ?: error("$property has no $name")
    private fun points(path: String) = Regex("-?[\\d.]+").findAll(path).map { it.value.toFloat() }.toList()
    /** Milliseconds on the phone for one of the shared splash's (the phone starts at 350 and takes splashDraw to reach 1400). */
    private val rate = LeafPhoneMotion.splashDraw / 1050f
    private val wait = attr("pathData", "startOffset").toInt()

    @Test fun theLaunchColoursAreTheTokens() {
        for ((dir, c) in listOf("values" to LightColors, "values-night" to DarkColors)) {
            val xml = File(res, "$dir/colors.xml").readText()
            fun colour(n: String) = Regex("name=\"$n\">#(\\w+)<").find(xml)!!.groupValues[1].toLong(16).toInt()
            fun argb(x: androidx.compose.ui.graphics.Color) = (x.value shr 32).toInt()
            assertEquals(argb(c.bg), colour("leaf_window"), "$dir window")
            assertEquals(argb(c.accent), colour("leaf_launch_page"), "$dir page")
            assertEquals(argb(c.leaf), colour("leaf_launch_leaf"), "$dir leaf")
        }
    }

    @Test fun theFoldHasTheSameShapesAndTimes() {
        assertEquals(foldedFlap(1f).flatMap { listOf(it.first, it.second) }, points(attr("pathData", "valueFrom")))
        points(attr("pathData", "valueTo")).zip(foldedFlap(-1f).flatMap { listOf(it.first, it.second) }).forEach { (a, b) -> assertEquals(b, a, 0.01f) }
        assertEquals(400 * rate, attr("pathData", "duration").toFloat(), 1f)
        // the flap changes colour when it stands on edge
        val edge = (attr("fillColor", "startOffset").toInt() - wait) / rate + 350f
        assertTrue(abs(splashFrame(edge, false).fold) < 0.02f, "the flap changes colour at ${splashFrame(edge, false).fold}")
        assertEquals(350 * rate, attr("fillAlpha", "startOffset").toFloat() - wait, 1f)
        assertEquals(250 * rate, attr("fillAlpha", "duration").toFloat(), 1f)
    }
}
