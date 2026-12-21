package leaf.phonetest.awt

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import java.io.InputStream
import java.io.OutputStream

/*
 * Test-only stand-ins for the few desktop picture classes the Windows engine tests use to make sample pictures (a filled box, a
 * two-colour PNG) and to read one back. Backed by Android's Bitmap; only what those tests call.
 */

class Color(val argb: Int) {
    constructor(r: Int, g: Int, b: Int) : this((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
    constructor(r: Int, g: Int, b: Int, a: Int) : this((a shl 24) or (r shl 16) or (g shl 8) or b)
    companion object {
        val RED = Color(255, 0, 0); val GREEN = Color(0, 255, 0); val BLUE = Color(0, 0, 255)
        val WHITE = Color(255, 255, 255); val BLACK = Color(0, 0, 0); val ORANGE = Color(255, 200, 0)
    }
}

class BufferedImage(val bitmap: Bitmap, private val opaque: Boolean = false) {
    // an Android bitmap says it may be see-through unless told otherwise; a desktop RGB picture never is
    init { if (opaque) bitmap.setHasAlpha(false) }
    constructor(w: Int, h: Int, type: Int) : this(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { if (type == TYPE_INT_RGB) it.eraseColor(android.graphics.Color.BLACK) }, type == TYPE_INT_RGB)
    val width get() = bitmap.width
    val height get() = bitmap.height
    /** Like the desktop class: an RGB picture has no see-through channel, so the top byte of [argb] is ignored. */
    fun setRGB(x: Int, y: Int, argb: Int) = bitmap.setPixel(x, y, if (opaque) argb or (0xFF shl 24) else argb)
    fun getRGB(x: Int, y: Int): Int = bitmap.getPixel(x, y)
    fun createGraphics() = Graphics(bitmap)
    companion object { const val TYPE_INT_ARGB = 2; const val TYPE_INT_RGB = 1 }
}

class Graphics(bitmap: Bitmap) {
    private val canvas = Canvas(bitmap)
    var color: Color = Color.BLACK
    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Graphics.color.argb; style = Paint.Style.FILL }
    fun fillRect(x: Int, y: Int, w: Int, h: Int) = canvas.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), paint())
    fun fillOval(x: Int, y: Int, w: Int, h: Int) = canvas.drawOval(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), paint())
    fun dispose() {}
}

object ImageIO {
    fun write(img: BufferedImage, format: String, out: OutputStream): Boolean =
        img.bitmap.compress(if (format.lowercase().startsWith("jp")) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, if (format.lowercase().startsWith("jp")) 92 else 100, out)
    fun read(input: InputStream): BufferedImage = BufferedImage(BitmapFactory.decodeStream(input))
    fun write(img: BufferedImage, format: String, file: java.io.File): Boolean = file.outputStream().use { write(img, format, it) }
    fun read(file: java.io.File): BufferedImage = BufferedImage(BitmapFactory.decodeFile(file.path) ?: throw java.io.IOException("not a picture: $file"))
}

/** PDFBox 2 on the phone has no AWT colour: fills with the same red, green and blue. */
fun fillColour(s: com.tom_roush.pdfbox.pdmodel.PDPageContentStream, c: Color) =
    s.setNonStrokingColor(((c.argb shr 16) and 255) / 255f, ((c.argb shr 8) and 255) / 255f, (c.argb and 255) / 255f)

/** PDFBox 2 on the phone makes lossless pictures from a Bitmap. */
fun lossless(d: com.tom_roush.pdfbox.pdmodel.PDDocument, img: BufferedImage) =
    com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, img.bitmap)
