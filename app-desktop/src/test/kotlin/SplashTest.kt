import leaf.ui.theme.foldedFlap
import leaf.ui.theme.splashDurationMs
import leaf.ui.theme.splashFrame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The splash follows the Brand page timing table; reduced motion never scales, folds or moves anything. */
class SplashTest {
    private fun near(a: Float, b: Float, eps: Float = 0.01f) = assertTrue(kotlin.math.abs(a - b) <= eps, "expected $b but was $a")

    @Test fun lengthsMatchTheTokens() {
        assertEquals(1750, splashDurationMs(false)); assertEquals(1300, splashDurationMs(true))
    }
    @Test fun startsEmptyAndEndsFadedOut() {
        val a = splashFrame(0f, false); near(a.pageAlpha, 0f); near(a.wordAlpha, 0f); near(a.outAlpha, 1f)
        val z = splashFrame(1750f, false); near(z.outAlpha, 0f); near(z.outScale, 1.04f)
    }
    @Test fun theSequenceHappensInOrder() {
        near(splashFrame(400f, false).pageAlpha, 1f)           // page fully in by 400
        assertTrue(splashFrame(300f, false).fold == 1f)         // fold has not started before 350
        near(splashFrame(750f, false).fold, -1f)                // fully folded over at 750
        near(splashFrame(950f, false).leafAlpha, 1f); near(splashFrame(950f, false).flapAlpha, 0f)
        near(splashFrame(1150f, false).rib, 1f)
        near(splashFrame(1400f, false).wordAlpha, 1f); near(splashFrame(1400f, false).wordRise, 0f)
        near(splashFrame(1500f, false).outAlpha, 1f)            // hold until 1550
    }
    @Test fun theFoldMovesTheTipAcrossTheDiagonal() {
        val flat = foldedFlap(1f); val over = foldedFlap(-1f)
        near(flat[1].first, 54f); near(flat[1].second, 8f)       // flat: the triangle's top-right corner is where the page corner was
        near(over[1].first, 38f); near(over[1].second, 24f)      // folded: that corner lands on the mirrored spot below the fold
        near(foldedFlap(0f)[1].first, 46f); near(foldedFlap(0f)[1].second, 16f) // half way it lies on the fold line
    }
    @Test fun reducedMotionOnlyFadesTheFinishedLogo() {
        for (t in listOf(0f, 100f, 600f, 1200f, 1300f)) {
            val f = splashFrame(t, true)
            near(f.pageScale, 1f); near(f.leafScale, 1f); near(f.outScale, 1f); near(f.wordRise, 0f); near(f.rib, 1f); near(f.flapAlpha, 0f)
        }
        near(splashFrame(0f, true).leafAlpha, 0f); near(splashFrame(600f, true).leafAlpha, 1f); near(splashFrame(1300f, true).outAlpha, 0f)
    }
}
