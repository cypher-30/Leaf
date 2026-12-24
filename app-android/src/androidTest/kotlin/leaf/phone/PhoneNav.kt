package leaf.phone

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

/** Goes to one of the tabs at the bottom (Files, Tools, Settings), as a thumb would. */
fun ComposeTestRule.goToTab(name: String) {
    onNode(hasText(name) and hasClickAction()).performClick()
    waitForIdle()
}

/** Where tests put the files they open. Not the cache: Android empties that while a test runs when the emulator is nearly full. */
fun testDir(c: android.content.Context): java.io.File = c.getDir("leaftest", android.content.Context.MODE_PRIVATE)

/** Called before Leaf starts: no splash, and no unsaved work left by the test before. */
fun startFresh() {
    android.util.Log.i("LeafTest", "test thread ${Thread.currentThread().id} ${Thread.currentThread().name}") // to read Compose's "multithreaded access" messages
    MainActivity.skipSplash = true
    PhoneRecovery.settle()
    androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.let { testDir(it).deleteRecursively() }
    java.io.File(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.filesDir, PhoneApp.RECOVERY_DIR).deleteRecursively()
}

/** Chooses an editing tool by its label: first its group in the tool bar (Mark, Add, Change), then the tool. */
fun ComposeTestRule.useTool(label: String) {
    val tool = PhoneTool.entries.first { it.label == label }
    onNode(hasContentDescription("${tool.group.label} tools", substring = true) and hasClickAction()).performClick()
    waitForIdle()
    onNode(hasText(label) and hasClickAction()).performClick()
    waitForIdle()
}

/** Taps the button labelled [text] inside the open dialog or sheet (the tool bar behind it may use the same word, such as Add). */
fun ComposeTestRule.tapInDialog(text: String) {
    onNode(hasText(text) and hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
    waitForIdle()
}

/** Opens the reader's More sheet and picks [item], scrolling the sheet to it first. */
fun ComposeTestRule.moreItem(item: String) {
    onNode(hasContentDescription("More") and hasClickAction()).performClick()
    waitForIdle()
    val n = onNode(hasText(item) and hasClickAction())
    runCatching { n.performScrollTo() }
    n.performClick()
    waitForIdle()
}

