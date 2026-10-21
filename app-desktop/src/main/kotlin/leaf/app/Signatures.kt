package leaf.app

import leaf.pdf.PagePoint
import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** The three ways to make a signature picture. Every one ends as a PNG with a see-through background, cut to its ink. */
object SignatureImages {
    /** Looks of a typed signature: the first installed font of each list is used, with a serif italic as the last resort. */
    enum class TypedStyle(val label: String, val fonts: List<String>, val italic: Boolean) {
        Flowing("Flowing", listOf("Segoe Script", "Lucida Handwriting", "Brush Script MT"), false),
        Neat("Neat", listOf("Ink Free", "Segoe Print", "Comic Sans MS"), false),
        Classic("Classic", listOf("Georgia", "Times New Roman"), true),
    }

    private const val PAD = 10

    private fun toPng(img: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()

    /** Cuts [img] to the pixels that are not see-through, plus a small margin. Null when there is no ink at all. */
    private fun trim(img: BufferedImage): BufferedImage? {
        var l = img.width; var t = img.height; var r = -1; var b = -1
        for (y in 0 until img.height) for (x in 0 until img.width) if ((img.getRGB(x, y) ushr 24) > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
        if (r < 0) return null
        val out = BufferedImage(r - l + 1 + 2 * PAD, b - t + 1 + 2 * PAD, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics(); g.drawImage(img, PAD - l, PAD - t, null); g.dispose()
        return out
    }

    private fun canvas(w: Int, h: Int): Pair<BufferedImage, java.awt.Graphics2D> {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        return img to g
    }

    /** A drawn signature. [strokes] are in pad units (any scale); [widthUnits] is the pen width in the same units. Null if nothing was drawn. */
    fun fromStrokes(strokes: List<List<PagePoint>>, rgb: Int, widthUnits: Float): ByteArray? {
        val pts = strokes.filter { it.isNotEmpty() }
        if (pts.isEmpty()) return null
        val k = 4f // draw at four times the pad size so the picture stays sharp when placed large
        val maxX = pts.maxOf { s -> s.maxOf { it.x } }; val maxY = pts.maxOf { s -> s.maxOf { it.y } }
        val (img, g) = canvas(((maxX + widthUnits * 2) * k).toInt() + 2, ((maxY + widthUnits * 2) * k).toInt() + 2)
        g.color = Color(rgb)
        g.stroke = java.awt.BasicStroke(widthUnits * k, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
        for (s in pts) {
            if (s.size == 1) { g.fillOval((s[0].x * k - widthUnits * k / 2).toInt(), (s[0].y * k - widthUnits * k / 2).toInt(), (widthUnits * k).toInt(), (widthUnits * k).toInt()); continue }
            val path = Path2D.Float()
            path.moveTo(s[0].x * k, s[0].y * k)
            // smooth through midpoints so a shaky mouse line looks like handwriting
            for (i in 1 until s.size - 1) path.quadTo(s[i].x * k, s[i].y * k, (s[i].x + s[i + 1].x) * k / 2, (s[i].y + s[i + 1].y) * k / 2)
            path.lineTo(s.last().x * k, s.last().y * k)
            g.draw(path)
        }
        g.dispose()
        return trim(img)?.let(::toPng)
    }

    private fun installed(names: List<String>): String? {
        val have = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
        return names.firstOrNull { it in have }
    }

    /** The typed [text] in [style]. Null when [text] is blank. */
    fun fromText(text: String, style: TypedStyle, rgb: Int): ByteArray? {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return null
        val name = installed(style.fonts) ?: Font.SERIF
        val font = Font(name, if (style.italic) Font.ITALIC else Font.PLAIN, 160)
        val (probe, pg) = canvas(1, 1); pg.font = font
        val fm = pg.fontMetrics
        val w = fm.stringWidth(clean) + 80; val h = fm.height + 80
        pg.dispose(); probe.flush()
        val (img, g) = canvas(w, h)
        g.font = font; g.color = Color(rgb)
        g.drawString(clean, 40, 40 + fm.ascent)
        g.dispose()
        return trim(img)?.let(::toPng)
    }

    /** A picture file (PNG or JPEG). With [removeWhite], near-white becomes see-through (softly, so edges stay smooth). Null if it cannot be read. */
    fun fromPicture(file: File, removeWhite: Boolean): ByteArray? {
        val src = try { ImageIO.read(file) } catch (_: Exception) { null } ?: return null
        val big = maxOf(src.width, src.height)
        val scale = if (big > 1600) 1600f / big else 1f
        val w = (src.width * scale).toInt().coerceAtLeast(1); val h = (src.height * scale).toInt().coerceAtLeast(1)
        val (img, g) = canvas(w, h)
        g.drawImage(src, 0, 0, w, h, null); g.dispose()
        if (removeWhite) for (y in 0 until h) for (x in 0 until w) {
            val p = img.getRGB(x, y)
            val a = p ushr 24
            val lightness = minOf((p shr 16) and 255, (p shr 8) and 255, p and 255) // 255 is white
            // fully see-through from 235 up, fully kept below 150, soft in between
            val keep = ((235 - lightness) / 85f).coerceIn(0f, 1f)
            img.setRGB(x, y, (((a * keep).toInt()) shl 24) or (p and 0xFFFFFF))
        }
        return (if (removeWhite) trim(img) else img)?.let(::toPng)
    }

    /** Width over height of a PNG, or null when it cannot be read. */
    fun aspect(png: ByteArray): Float? = try { ImageIO.read(png.inputStream())?.let { it.width.toFloat() / it.height } } catch (_: Exception) { null }
}

/** One signature kept on this PC. */
class SavedSignature(val id: String, val file: File) { fun png(): ByteArray = file.readBytes() }

/** Signatures kept as PNG files in the Leaf data folder (`signatures`), on this PC only. */
class SignatureStore(private val dir: File) {
    private val folder get() = File(dir, "signatures")

    fun list(): List<SavedSignature> =
        folder.listFiles { f -> f.extension == "png" }?.sortedBy { it.lastModified() }?.map { SavedSignature(it.nameWithoutExtension, it) } ?: emptyList()

    fun add(png: ByteArray): SavedSignature {
        folder.mkdirs()
        val id = java.util.UUID.randomUUID().toString().take(12)
        val f = File(folder, "$id.png")
        f.writeBytes(png)
        return SavedSignature(id, f)
    }

    fun delete(id: String) { File(folder, "$id.png").delete() }

    companion object { fun default() = SignatureStore(RecentFiles.defaultDir()) }
}
