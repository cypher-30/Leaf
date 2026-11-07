import leaf.app.AppState
import leaf.app.PretendSpeech
import leaf.app.RealSpeech
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Read aloud (F007). Nothing here may ever make a sound: only the pretend voice is used. */
class SpeechTest {
    private val dir = Files.createTempDirectory("leaf-speech").toFile().also { it.deleteOnExit() }
    private fun copy(n: String) = File("../testdata/$n").copyTo(File(dir, n), overwrite = true)
    private fun waitFor(cond: () -> Boolean) { val end = System.nanoTime() + 30_000_000_000L; while (!cond() && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } } }
    private fun opened(name: String = "leaf-test-1-report.pdf", voice: PretendSpeech = PretendSpeech()): Pair<AppState, PretendSpeech> {
        val s = AppState(speech = voice); s.open(copy(name), wait = true); s.openSpeech(); waitFor { s.active!!.speechVoices != null }; return s to voice
    }

    @Test fun onlyMainKtGivesTheAppTheRealVoice() {
        val bad = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" && it.name != "Main.kt" && it.name != "Speech.kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (l.contains("RealSpeech")) "${f.name}:${i + 1}" else null } }.toList()
        assertTrue(bad.isEmpty(), "RealSpeech used outside Main.kt at $bad: tests and renders must use PretendSpeech")
        assertTrue(AppState().speech is PretendSpeech)
    }

    @Test fun voiceListIsReadFromWhatTheScriptPrints() {
        assertEquals(listOf("Microsoft David Desktop", "Microsoft Zira Desktop"), RealSpeech.parseVoices("Microsoft David Desktop\r\n\r\nMicrosoft Zira Desktop\r\nMicrosoft David Desktop\r\n"))
        assertTrue(RealSpeech.parseVoices("").isEmpty())
        assertTrue(RealSpeech.parseVoices("Exception calling something\nAt line:1 char:1").isEmpty())
    }

    @Test fun openingListsVoicesAndPicksTheFirst() {
        val (s, _) = opened(); val t = s.active!!
        assertEquals(listOf("Pretend Voice One", "Pretend Voice Two"), t.speechVoices); assertEquals("Pretend Voice One", t.speechVoice)
        s.chooseVoice("Pretend Voice Two"); assertEquals("Pretend Voice Two", t.speechVoice); assertFalse(t.doc.dirty)
    }

    @Test fun readingAPageSendsItsWordsWithTheChosenVoiceAndSpeed() {
        val (s, v) = opened(); val t = s.active!!
        s.chooseVoice("Pretend Voice Two"); s.chooseSpeed(2); s.readAloud(0, false, wait = true); waitFor { v.said.isNotEmpty() }
        val said = v.said.single(); assertTrue(said.text.contains("Honey Bee"), said.text); assertEquals("Pretend Voice Two", said.voice); assertEquals(3, said.rate)
        assertTrue(t.speechSpeaking); assertTrue(t.speechWhat!!.contains("page 1")); assertFalse(t.doc.dirty)
        v.finishAll(); waitFor { !t.speechSpeaking }; assertFalse(t.speechSpeaking); assertNull(t.speechError)
    }

    @Test fun stopEndsItAndSlowIsNegative() {
        val (s, v) = opened(); val t = s.active!!
        s.chooseSpeed(0); s.readAloud(0, false, wait = true); waitFor { v.said.isNotEmpty() }; assertEquals(-3, v.said.single().rate)
        s.stopSpeaking(); assertFalse(t.speechSpeaking); assertEquals(1, v.stops)
    }

    @Test fun toTheEndReadsLaterPagesToo() {
        val (s, v) = opened(); s.readAloud(0, true, wait = true); waitFor { v.said.isNotEmpty() }
        val txt = v.said.single().text; assertTrue(txt.contains("Honey Bee") && txt.length > 3000, "length ${txt.length}")
    }

    @Test fun aScanSaysItHasNoWordsToRead() {
        val (s, v) = opened("leaf-test-3-scan.pdf"); val t = s.active!!
        s.readAloud(0, false, wait = true); waitFor { t.speechError != null }
        assertTrue(t.speechError!!.contains("no real words"), t.speechError); assertTrue(v.said.isEmpty()); assertFalse(t.speechSpeaking)
    }

    @Test fun aVoiceThatFailsShowsItsReason() {
        val (s, v) = opened(); val t = s.active!!
        s.readAloud(0, false, wait = true); waitFor { v.said.isNotEmpty() }; v.failAll("Windows could not read this aloud."); waitFor { t.speechError != null }
        assertEquals("Windows could not read this aloud.", t.speechError); assertFalse(t.speechSpeaking)
    }

    @Test fun noVoicesInstalledIsReportedNotHidden() {
        val (s, _) = opened(voice = PretendSpeech(installed = emptyList())); assertEquals(emptyList(), s.active!!.speechVoices); assertNull(s.active!!.speechVoice)
    }

    @Test fun closingThePanelOrTheTabStopsTheVoice() {
        val (s, v) = opened(); val t = s.active!!
        s.readAloud(0, false, wait = true); waitFor { v.said.isNotEmpty() }; assertTrue(s.escapePanel()); assertFalse(t.speechSpeaking); assertEquals(1, v.stops); assertTrue(s.speechOpen, "first Esc only stops")
        s.readAloud(0, false, wait = true); waitFor { v.said.size == 2 }; s.closeTab(t); assertEquals(2, v.stops)
    }

    @Test fun withNoFileItAsksForOneAndOpensAfterwards() {
        val s = AppState(); assertFalse(s.openSpeech()); assertTrue(s.speechAfterOpen)
        s.open(copy("leaf-test-1-report.pdf"), wait = true); assertTrue(s.speechOpen); assertFalse(s.speechAfterOpen)
    }
}
