package leaf.phone

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import leaf.pdf.PagePoint
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A ready-made stamp: the [words] it says (null for the date alone) and its ink colour (0xRRGGBB, a document colour). Same list as Windows. */
class BuiltInStamp(val words: String?, val rgb: Int)

/**
 * The pictures Leaf puts on pages on the phone: stamps (words in a double frame, with the date), and signatures (drawn, typed or from a
 * photo). Each is a PNG with a see-through background, as on Windows; drawn with Android's own Canvas.
 */
object PhoneImages {
    val stamps: List<BuiltInStamp> = listOf(
        BuiltInStamp("Approved", 0x2F7A4A), BuiltInStamp("Rejected", 0xB4372B), BuiltInStamp("Draft", 0x5F5B52), BuiltInStamp("Confidential", 0xB4372B),
        BuiltInStamp("Final", 0x1F5C99), BuiltInStamp("Reviewed", 0x2F7A4A), BuiltInStamp("Paid", 0x2F7A4A), BuiltInStamp("Received", 0x1F5C99),
        BuiltInStamp("Copy", 0x5F5B52), BuiltInStamp("For comment", 0x7A4FA0), BuiltInStamp("Void", 0xB4372B), BuiltInStamp(null, 0x1F5C99),
    )

    /** Today's date as written on a stamp ("4 NOV 2026"); English month names, whatever the phone's language, as on Windows. */
    fun dateText(on: LocalDate = LocalDate.now()): String = on.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)).uppercase(Locale.ENGLISH)

    /** What a stamp says on its first line. */
    fun stampWords(s: BuiltInStamp): String = (s.words ?: dateText()).uppercase(Locale.ROOT)

    private fun ink(rgb: Int) = (0xFF shl 24) or rgb

    private fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().also { b.recycle() }

    /** The stamp's words (or the date alone) in a double frame, with the date under the words when [withDate]. */
    fun stamp(s: BuiltInStamp, withDate: Boolean): ByteArray {
        val main = stampWords(s)
        val date = if (withDate && s.words != null) dateText() else null
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textSize = 120f; color = ink(s.rgb) }
        val small = Paint(big).apply { textSize = 64f }
        val bigH = big.fontMetrics.let { it.descent - it.ascent }; val smallH = small.fontMetrics.let { it.descent - it.ascent }
        val textW = maxOf(big.measureText(main), date?.let { small.measureText(it) } ?: 0f)
        val textH = bigH + (date?.let { smallH + 6 } ?: 0f)
        val pad = 44; val line = 10
        val w = (textW + 2 * pad + 2 * line + 8).toInt(); val h = (textH + 2 * pad - 20 + 2 * line + 8).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ink(s.rgb); strokeWidth = line.toFloat() }
        c.drawRoundRect(RectF(line / 2f + 4, line / 2f + 4, w - line / 2f - 4, h - line / 2f - 4), 18f, 18f, frame)
        frame.strokeWidth = 3f
        c.drawRoundRect(RectF(line + 16f, line + 16f, w - line - 16f, h - line - 16f), 10f, 10f, frame)
        val top = (h - textH) / 2
        c.drawText(main, (w - big.measureText(main)) / 2, top - big.fontMetrics.ascent - 6, big)
        if (date != null) c.drawText(date, (w - small.measureText(date)) / 2, top + bigH - small.fontMetrics.ascent - 4, small)
        return png(b)
    }

    /** Looks of a typed signature, with the phone's own fonts. */
    enum class TypedStyle(val label: String, val typeface: Typeface) {
        Flowing("Flowing", Typeface.create("cursive", Typeface.NORMAL)),
        Neat("Neat", Typeface.create("casual", Typeface.NORMAL)),
        Classic("Classic", Typeface.create(Typeface.SERIF, Typeface.ITALIC)),
    }

    private const val PAD = 10

    /** Cuts [b] to the pixels that are not see-through, plus a small margin. Null when there is no ink. Recycles [b]. */
    private fun trim(b: Bitmap): Bitmap? {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var bt = -1
        for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bt) bt = y }
        if (r < 0) { b.recycle(); return null }
        val out = Bitmap.createBitmap(r - l + 1 + 2 * PAD, bt - t + 1 + 2 * PAD, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, (PAD - l).toFloat(), (PAD - t).toFloat(), null)
        b.recycle()
        return out
    }

    /** A drawn signature as a picture, and where on the sheet that picture lies ([left], [top], [width], [height] in the sheet's pixels). */
    class Inked(val bitmap: Bitmap, val png: ByteArray, val left: Float, val top: Float, val width: Float, val height: Float)

    /**
     * A drawn signature. [strokes] are in the sheet's pixels; [width] is the pen width in the same pixels. Null if nothing was drawn. The
     * lines are smoothed through midpoints, the same way the sheet draws them (InkLine), so the picture lies exactly over the ink.
     */
    fun inked(strokes: List<List<PagePoint>>, rgb: Int, width: Float): Inked? {
        val pts = strokes.filter { it.isNotEmpty() }
        if (pts.isEmpty()) return null
        val edge = width * 1.5f // half the pen, and a little air
        val left = pts.minOf { s -> s.minOf { it.x } } - edge; val top = pts.minOf { s -> s.minOf { it.y } } - edge
        val w = pts.maxOf { s -> s.maxOf { it.x } } + edge - left; val h = pts.maxOf { s -> s.maxOf { it.y } } + edge - top
        val k = minOf(3f, INK_LONG_SIDE / maxOf(w, h)) // a small signature is drawn larger so it stays sharp; a big one stays a sensible size
        val b = Bitmap.createBitmap(kotlin.math.ceil(w * k).toInt(), kotlin.math.ceil(h * k).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(k, k); c.translate(-left, -top)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink(rgb); style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        for (s in pts) {
            if (s.size == 1) { c.drawPoint(s[0].x, s[0].y, p); continue }
            c.drawPath(Path().apply {
                moveTo(s[0].x, s[0].y)
                for (i in 1 until s.size - 1) quadTo(s[i].x, s[i].y, (s[i].x + s[i + 1].x) / 2, (s[i].y + s[i + 1].y) / 2)
                lineTo(s.last().x, s.last().y)
            }, p)
        }
        val png = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return Inked(b, png, left, top, b.width / k, b.height / k)
    }

    private const val INK_LONG_SIDE = 1600f

    /** The typed [text] in [style]. Null when [text] is blank. */
    fun fromText(text: String, style: TypedStyle, rgb: Int): ByteArray? {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return null
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = style.typeface; textSize = 160f; color = ink(rgb) }
        val fm = p.fontMetrics
        val b = Bitmap.createBitmap((p.measureText(clean) + 80).toInt(), (fm.descent - fm.ascent + 80).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(b).drawText(clean, 40f, 40f - fm.ascent, p)
        return trim(b)?.let(::png)
    }

    /**
     * A photo or picture file as a PNG at most 1600 pixels on its long side. With [removeWhite] (a signature on paper), near-white becomes
     * see-through, softly so edges stay smooth. Null if it cannot be read.
     */
    fun fromPicture(bytes: ByteArray, removeWhite: Boolean): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample; inMutable = true }) ?: return null
        val big = maxOf(src.width, src.height)
        val b = if (big > 1600) Bitmap.createScaledBitmap(src, src.width * 1600 / big, src.height * 1600 / big, true).also { src.recycle() } else src
        val out = b.copy(Bitmap.Config.ARGB_8888, true).also { if (it !== b) b.recycle() }
        if (removeWhite) {
            val w = out.width; val h = out.height
            val px = IntArray(w * h); out.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) {
                val v = px[i]; val a = v ushr 24
                val lightness = minOf((v shr 16) and 255, (v shr 8) and 255, v and 255)
                val keep = ((235 - lightness) / 85f).coerceIn(0f, 1f)
                px[i] = (((a * keep).toInt()) shl 24) or (v and 0xFFFFFF)
            }
            out.setPixels(px, 0, w, 0, 0, w, h)
            return trim(out)?.let(::png)
        }
        return png(out)
    }

    /** Width over height of a PNG, or null when it cannot be read. */
    fun aspect(png: ByteArray): Float? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(png, 0, png.size, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else null
    }
}
