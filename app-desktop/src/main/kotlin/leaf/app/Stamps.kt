package leaf.app

import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.imageio.ImageIO

/** A ready-made stamp: the [words] it says (null for the date alone) and its ink colour (0xRRGGBB, a document colour, see NoteColours). */
class BuiltInStamp(val words: String?, val rgb: Int)

/** Pictures of stamps: words in a double frame, optionally with a date line under them. Each is a PNG with a see-through background. */
object StampImages {
    val builtIn: List<BuiltInStamp> = listOf(
        BuiltInStamp("Approved", 0x2F7A4A), BuiltInStamp("Rejected", 0xB4372B), BuiltInStamp("Draft", 0x5F5B52), BuiltInStamp("Confidential", 0xB4372B),
        BuiltInStamp("Final", 0x1F5C99), BuiltInStamp("Reviewed", 0x2F7A4A), BuiltInStamp("Paid", 0x2F7A4A), BuiltInStamp("Received", 0x1F5C99),
        BuiltInStamp("Copy", 0x5F5B52), BuiltInStamp("For comment", 0x7A4FA0), BuiltInStamp("Void", 0xB4372B), BuiltInStamp(null, 0x1F5C99),
    )

    /** Today's date as it is written on a stamp ("4 NOV 2026"); English month names, whatever the PC's language. */
    fun dateText(on: LocalDate = LocalDate.now()): String = on.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)).uppercase(Locale.ENGLISH)

    private fun fontName(): String {
        val have = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
        return listOf("Segoe UI", "Arial").firstOrNull { it in have } ?: Font.SANS_SERIF
    }

    /** The words (or just the date when [words] is null) in a frame, with the date under the words when [withDate]. Null when there is nothing to say. */
    fun make(words: String?, rgb: Int, withDate: Boolean, on: LocalDate = LocalDate.now()): ByteArray? {
        val main = (words?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() } ?: if (words == null) dateText(on) else return null).uppercase(Locale.ROOT)
        val date = if (withDate && words != null) dateText(on) else null
        val big = Font(fontName(), Font.BOLD, 120); val small = Font(fontName(), Font.BOLD, 64)
        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
        val fm = probe.getFontMetrics(big); val fs = probe.getFontMetrics(small)
        val textW = maxOf(fm.stringWidth(main), date?.let { fs.stringWidth(it) } ?: 0)
        val textH = fm.height + (date?.let { fs.height + 6 } ?: 0)
        probe.dispose()
        val pad = 44; val line = 10
        val w = textW + 2 * pad + 2 * line + 8; val h = textH + 2 * pad - 20 + 2 * line + 8
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.color = Color(rgb)
        g.stroke = java.awt.BasicStroke(line.toFloat())
        g.draw(RoundRectangle2D.Float(line / 2f + 4, line / 2f + 4, (w - line - 8).toFloat(), (h - line - 8).toFloat(), 36f, 36f))
        g.stroke = java.awt.BasicStroke(3f)
        g.draw(RoundRectangle2D.Float(line + 16f, line + 16f, (w - 2 * line - 32).toFloat(), (h - 2 * line - 32).toFloat(), 20f, 20f))
        g.font = big
        val top = (h - textH) / 2
        g.drawString(main, (w - fm.stringWidth(main)) / 2, top + fm.ascent - 6)
        if (date != null) { g.font = small; g.drawString(date, (w - fs.stringWidth(date)) / 2, top + fm.height + fs.ascent - 4) }
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
}

/** One stamp of the person's own, kept on this PC: the [words] and the ink colour. */
class SavedStamp(val id: String, val words: String, val rgb: Int)

/** The person's own stamps, one small text file each in the Leaf data folder (`stamps`): first line the colour, then the words. This PC only. */
class StampStore(private val dir: File) {
    private val folder get() = File(dir, "stamps")

    fun list(): List<SavedStamp> = folder.listFiles { f -> f.extension == "txt" }?.sortedBy { it.lastModified() }?.mapNotNull { f ->
        try { val lines = f.readLines(Charsets.UTF_8); SavedStamp(f.nameWithoutExtension, lines.drop(1).joinToString(" ").trim().ifEmpty { return@mapNotNull null }, lines[0].trim().toInt(16)) } catch (_: Exception) { null }
    } ?: emptyList()

    fun add(words: String, rgb: Int): SavedStamp {
        folder.mkdirs()
        val id = java.util.UUID.randomUUID().toString().take(12)
        File(folder, "$id.txt").writeText("%06X\n%s".format(rgb and 0xFFFFFF, words), Charsets.UTF_8)
        return SavedStamp(id, words, rgb)
    }

    fun delete(id: String) { File(folder, "$id.txt").delete() }

    companion object { fun default() = StampStore(RecentFiles.defaultDir()) }
}
