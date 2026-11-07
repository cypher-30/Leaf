package leaf.app

import java.io.File

/** Something being read aloud. [stop] ends it at once. */
interface SpeechHandle { fun stop() }

/**
 * Reads text aloud with a voice installed on this computer (F007). The real one makes sound, so only [RealSpeech] (given to the app by Main.kt
 * alone) ever does; tests, the driver and every render use [PretendSpeech]. A test (SpeechTest) keeps it that way.
 */
interface SpeechRunner {
    /** The names of the voices installed on this computer, best first. Blocks; call off the UI thread. */
    fun voices(): List<String>
    /** Starts reading [text] with [voice] (null for the default) at [rate] (-10 slowest to 10 fastest, 0 normal). [onFinished] gets null when it ended, or a plain sentence if it could not. */
    fun speak(text: String, voice: String?, rate: Int, onFinished: (String?) -> Unit): SpeechHandle
}

/** Windows' built-in speech (System.Speech, run by PowerShell). Needs no extra program, no internet and no account. */
object RealSpeech : SpeechRunner {
    private const val VOICES = """
${'$'}ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
${'$'}s = New-Object System.Speech.Synthesis.SpeechSynthesizer
${'$'}s.GetInstalledVoices() | Where-Object { ${'$'}_.Enabled } | ForEach-Object { ${'$'}_.VoiceInfo.Name }
"""
    // The text comes from a UTF-8 file so letters outside English are not garbled on the way in.
    private const val SPEAK = """
${'$'}ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
${'$'}s = New-Object System.Speech.Synthesis.SpeechSynthesizer
if (${'$'}env:LEAF_VOICE) { try { ${'$'}s.SelectVoice(${'$'}env:LEAF_VOICE) } catch { } }
${'$'}s.Rate = [int]${'$'}env:LEAF_RATE
${'$'}text = Get-Content -Raw -Encoding UTF8 -LiteralPath ${'$'}env:LEAF_TEXT_FILE
${'$'}s.Speak(${'$'}text)
"""

    /** Turns what the voices script printed into a list of names. Public so a test can check it without making any sound. */
    fun parseVoices(output: String): List<String> = output.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("Exception") && !it.contains("At line:") }.distinct()

    override fun voices(): List<String> = try {
        val p = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", VOICES).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText(); p.waitFor(); parseVoices(out)
    } catch (_: Exception) { emptyList() }

    override fun speak(text: String, voice: String?, rate: Int, onFinished: (String?) -> Unit): SpeechHandle {
        val file = File.createTempFile("leaf-speech", ".txt").also { it.writeText(text, Charsets.UTF_8); it.deleteOnExit() }
        val pb = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", SPEAK).redirectErrorStream(true)
        pb.environment()["LEAF_TEXT_FILE"] = file.absolutePath; pb.environment()["LEAF_RATE"] = rate.coerceIn(-10, 10).toString(); if (voice != null) pb.environment()["LEAF_VOICE"] = voice
        val p = try { pb.start() } catch (e: Exception) { file.delete(); onFinished("Leaf could not start Windows' voice. ${e.message ?: ""}".trim()); return object : SpeechHandle { override fun stop() {} } }
        val hook = Thread { p.destroyForcibly() }; Runtime.getRuntime().addShutdownHook(hook)   // never leave a voice talking after Leaf closes
        var stopped = false
        Thread {
            val out = p.inputStream.bufferedReader().readText(); val code = p.waitFor()
            file.delete(); runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            onFinished(if (stopped || code == 0) null else "Windows could not read this aloud. ${out.lines().firstOrNull { it.isNotBlank() }?.take(120) ?: ""}".trim())
        }.also { it.isDaemon = true }.start()
        return object : SpeechHandle { override fun stop() { stopped = true; p.destroyForcibly() } }
    }
}

/**
 * A voice that is not there: it makes no sound, remembers what it was asked to say, and stays "speaking" until stopped or [finishAll] is called, so
 * tests and the driver can see both states. Used by tests, the driver and every render.
 */
class PretendSpeech(var installed: List<String> = listOf("Pretend Voice One", "Pretend Voice Two")) : SpeechRunner {
    class Said(val text: String, val voice: String?, val rate: Int)
    val said = ArrayList<Said>()
    private val running = ArrayList<(String?) -> Unit>()
    var stops = 0; private set
    override fun voices() = installed
    override fun speak(text: String, voice: String?, rate: Int, onFinished: (String?) -> Unit): SpeechHandle {
        said += Said(text, voice, rate); running += onFinished
        return object : SpeechHandle { override fun stop() { stops++; if (running.remove(onFinished)) onFinished(null) } }
    }
    /** Ends everything being "read" as if it reached the end. */
    fun finishAll() { val r = running.toList(); running.clear(); r.forEach { it(null) } }
    /** Ends everything being "read" with a problem. */
    fun failAll(why: String) { val r = running.toList(); running.clear(); r.forEach { it(why) } }
}
