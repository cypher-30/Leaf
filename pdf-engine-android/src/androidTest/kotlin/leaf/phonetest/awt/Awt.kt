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
    companion object {
        val RED = Color(255, 0, 0); val GREEN = Color(0, 255, 0); val BLUE = Color(0, 0, 255)
        val WHITE = Color(255, 255, 255); val BLACK = Color(0, 0, 0); val ORANGE = Color(255, 200, 0)
    }
}

class BufferedImage(val bitmap: Bitmap) {
    constructor(w: Int, h: Int, type: Int) : this(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { if (type == TYPE_INT_RGB) it.eraseColor(android.graphics.Color.BLACK) })
    val width get() = bitmap.width
    val height get() = bitmap.height
    fun setRGB(x: Int, y: Int, argb: Int) = bitmap.setPixel(x, y, argb)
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
}
