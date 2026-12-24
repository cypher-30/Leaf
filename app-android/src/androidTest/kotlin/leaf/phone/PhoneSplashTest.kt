package leaf.phone

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The splash runs to its end and then leaves the app usable; its sequence never jumps, wherever it takes over from. */
@RunWith(AndroidJUnit4::class)
class PhoneSplashTest {
    init { MainActivity.skipSplash = false }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun afterTheSplashTheAppAnswersTaps() {
        rule.onNodeWithText("Open a PDF").assertIsDisplayed()
        rule.onNode(hasText("Tools") and hasClickAction()).performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Merge files")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theSplashNeverJumpsAndEndsOnTheFinishedLogo() {
        for (folded in listOf(false, true)) for (reduce in listOf(false, true)) {
            assertEquals(1f, phoneSplashFrame(0f, reduce, folded).pageAlpha, 0.01f, "the page is there from the first moment")
            var last = phoneSplashFrame(0f, reduce, folded)
            var t = 0f
            while (t < phoneSplashMs(folded)) {
                t += 16f
                val f = phoneSplashFrame(t, reduce, folded)
                assertTrue(listOf(f.pageAlpha - last.pageAlpha, f.wordAlpha - last.wordAlpha, f.leafAlpha - last.leafAlpha, f.outAlpha - last.outAlpha).all { abs(it) < 0.3f }, "a jump at $t ms (reduce $reduce, folded $folded)")
                last = f
            }
            assertEquals(0f, last.outAlpha, 0.01f)
        }
    }
}
