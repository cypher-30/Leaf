package leaf.app

import java.io.File

/** What asking Windows to scan one page came to. */
sealed class ScanResult {
    /** The page was saved as a picture at [file]. */
    class Saved(val file: File) : ScanResult()
    /** The person closed the scan window without scanning. */
    object Cancelled : ScanResult()
    /** Windows found no scanner. */
    object NoScanner : ScanResult()
    /** Something else went wrong; [why] is a plain sentence. */
    class Failed(val why: String) : ScanResult()
}

/**
 * Asks Windows to scan one page and save it as a picture at [target]. The real one opens Windows' own scan window, so only [RealScanner] (given to
 * the app by Main.kt alone) ever does; tests, the driver and every render use [PretendScanner]. A test (ScannerTest) keeps it that way.
 */
fun interface ScannerRunner { fun scan(target: File): ScanResult }

/** Windows' own scan window through the Windows Image Acquisition (WIA) automation object, run by PowerShell. Needs no extra program and no internet. */
object RealScanner : ScannerRunner {
    // Output is one word on one line: SAVED, CANCELLED, NODEVICE or ERROR:<message>. 0x80210015 is "no scanner found" (WIA_ERROR_OFFLINE-like), 0x80210005 "device offline".
    private const val SCRIPT = """
${'$'}ErrorActionPreference = 'Stop'
try {
  ${'$'}dialog = New-Object -ComObject WIA.CommonDialog
  ${'$'}image = ${'$'}dialog.ShowAcquireImage(1, 1, 131072, '{B96B3CAF-0728-11D3-9D7B-0000F81EF32E}', ${'$'}false, ${'$'}true, ${'$'}false)
  if (${'$'}image -eq ${'$'}null) { 'CANCELLED' } else { ${'$'}image.SaveFile(${'$'}env:LEAF_SCAN_TARGET); 'SAVED' }
} catch {
  ${'$'}code = ${'$'}_.Exception.HResult
  if (${'$'}code -eq -2145320939 -or ${'$'}code -eq -2145320955) { 'NODEVICE' } else { 'ERROR:' + ${'$'}_.Exception.Message }
}
"""

    override fun scan(target: File): ScanResult {
        target.parentFile?.mkdirs()
        // WIA saves in the format of the file name, so a .png name gives a PNG
        val pb = ProcessBuilder("powershell", "-NoProfile", "-STA", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", SCRIPT)
        pb.environment()["LEAF_SCAN_TARGET"] = target.absolutePath
        pb.redirectErrorStream(true)
        return try {
            val p = pb.start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor()
            parse(out, target)
        } catch (e: Exception) { ScanResult.Failed("Leaf could not start Windows' scanning. ${e.message ?: ""}".trim()) }
    }

    /** Turns what the script printed into a result. Public so a test can feed it every kind of answer without a scanner. */
    fun parse(output: String, target: File): ScanResult {
        val last = output.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: return ScanResult.Failed("Windows did not answer. Check the scanner is switched on and try again.")
        return when {
            last == "SAVED" -> if (target.isFile && target.length() > 0) ScanResult.Saved(target) else ScanResult.Failed("Windows said it scanned the page but no picture was saved. Try again.")
            last == "CANCELLED" -> ScanResult.Cancelled
            last == "NODEVICE" -> ScanResult.NoScanner
            last.startsWith("ERROR:") -> ScanResult.Failed("Windows could not scan: ${last.removePrefix("ERROR:").trim().ifEmpty { "unknown problem" }}")
            else -> ScanResult.Failed("Windows gave an answer Leaf did not understand: ${last.take(120)}")
        }
    }
}

/** A scanner that is not there: writes a small picture of a page, or answers as a test asked. Used by tests, the driver and every render. */
class PretendScanner(var next: () -> ScanResult? = { null }) : ScannerRunner {
    var scans = 0; private set
    override fun scan(target: File): ScanResult {
        scans++
        next()?.let { return it }
        target.parentFile?.mkdirs()
        val img = java.awt.image.BufferedImage(850, 1100, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color.WHITE; g.fillRect(0, 0, 850, 1100)
        g.color = java.awt.Color.DARK_GRAY; g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 48); g.drawString("Pretend scan $scans", 120, 200)
        g.dispose()
        javax.imageio.ImageIO.write(img, "png", target)
        return ScanResult.Saved(target)
    }
}
