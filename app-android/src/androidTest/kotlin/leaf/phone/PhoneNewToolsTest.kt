package leaf.phone

import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import leaf.pdf.jvm.Pdf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Text, web pages and comics to PDF (F056, F009), merge options (F045) and patterns for split names (F052). */
@RunWith(AndroidJUnit4::class)
class PhoneNewToolsTest {
    init { startFresh() } // before the rule starts Leaf
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.app
    private val dir get() = testDir(rule.activity)
    private fun asset(name: String) = File(dir, "nt-$name").also { o -> inst.context.assets.open(name).use { i -> o.outputStream().use { i.copyTo(it) } } }
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(30_000) { shows(text) }
    private fun tap(text: String) { val n = rule.onNode(hasText(text) and hasClickAction()); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun newest(name: String) = app.files.work.walk().filter { it.name == name }.maxByOrNull { it.lastModified() }!!

    @Before fun clean() { rule.runOnUiThread { app.prefs.clear(); app.recents = emptyList(); app.closeToHome(discard = true); app.mergeState = null; app.splitState = null } }

    @Test fun aWebPageBecomesAPdf() {
        rule.runOnUiThread { app.openTool(Screen.Convert) }; rule.waitForIdle(); tap("Text or web page to PDF")
        val page = File(dir, "Trip.html").also { it.writeText("<h1>Our trip</h1><p>We went to Lamu &amp; back.</p>") }
        rule.runOnUiThread { app.convertFrom = Uri.fromFile(page) }; waitFor("Trip.html"); tap("Make the PDF"); waitFor("Made a PDF of 1 page")
        Pdf.open(newest("words.pdf")).use { assertTrue("Our trip" in it.view.text(0) && "Lamu & back" in it.view.text(0)) }
    }

    @Test fun aWrongFileIsExplained() {
        rule.runOnUiThread { app.openTool(Screen.Convert) }; rule.waitForIdle(); tap("Comic book to PDF")
        rule.runOnUiThread { app.convertFrom = Uri.fromFile(asset("leaf-test-2-form.pdf")) }; waitFor("is not a comic book Leaf can read")
    }

    @Test fun aComicBecomesAPdfInReadingOrder() {
        fun png(w: Int): ByteArray { val b = android.graphics.Bitmap.createBitmap(w, 100, android.graphics.Bitmap.Config.ARGB_8888); return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
        val cbz = File(dir, "Story.cbz").also { f -> ZipOutputStream(f.outputStream()).use { z -> for ((n, w) in listOf("page10.png" to 300, "page2.png" to 200, "page1.png" to 100)) { z.putNextEntry(ZipEntry(n)); z.write(png(w)); z.closeEntry() } } }
        rule.runOnUiThread { app.openTool(Screen.Convert) }; rule.waitForIdle(); tap("Comic book to PDF"); rule.runOnUiThread { app.convertFrom = Uri.fromFile(cbz) }; waitFor("Story.cbz"); tap("Make the PDF"); waitFor("Made a PDF of 3 pages")
        Pdf.open(newest("comic.pdf")).use { d -> val w = (0..2).map { d.view.pageSize(it).widthPt }; assertEquals(w.sorted(), w); assertTrue(w[2] > w[0] * 2.5f) }
    }

    @Test fun aMergeCanHaveAContentsPageAndAFooter() {
        rule.runOnUiThread { app.openTool(Screen.Merge) }; rule.waitUntil(5_000) { app.mergeState != null }; val s = app.mergeState!!
        rule.runOnUiThread { s.add(listOf(Uri.fromFile(asset("leaf-test-1-report.pdf")), Uri.fromFile(asset("leaf-test-2-form.pdf"))), app.scope) }; rule.waitUntil(20_000) { s.entries.size == 2 && s.adding == 0 }
        tap("Add a contents page at the front"); tap("Put the file's name and page number at the bottom"); assertTrue(s.contents && s.footer)
        val out = File(dir, "nt-merged.pdf"); rule.runOnUiThread { s.merge(Uri.fromFile(out)) }; waitFor("Merged 2 files")
        Pdf.open(out).use { d -> assertEquals(14, d.view.pageCount); assertTrue("Contents" in d.view.text(0)); assertTrue("13 / 14" in d.view.text(12)) }
    }

    @Test fun splitNamesFollowMyPatternAndAMistakeIsExplained() {
        rule.runOnUiThread { app.openTool(Screen.Split) }; rule.waitUntil(5_000) { app.splitState != null }; val s = app.splitState!!
        rule.runOnUiThread { s.input = "4"; s.choose(Uri.fromFile(asset("leaf-test-1-report.pdf"))) }; waitFor("11 pages"); tap("Use my own pattern"); waitFor("nt-leaf-test-1-report part 1.pdf")
        val field = rule.onNode(hasContentDescription("Pattern for the names")); field.performTextReplacement("Bee {pages}"); waitFor("Bee p5-8.pdf"); field.performTextReplacement("Bee {page}"); waitFor("Leaf does not know {page}")
    }
}
