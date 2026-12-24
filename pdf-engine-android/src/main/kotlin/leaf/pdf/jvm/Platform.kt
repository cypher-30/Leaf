package leaf.pdf.jvm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDContentStream
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.fdf.FDFDocument
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.PDVectorFont
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationFreeText
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.util.Matrix
import leaf.pdf.PdfView
import leaf.pdf.android.PdfiumAndroidView
import java.io.ByteArrayOutputStream
import java.io.File

/*
 * The engine's platform file, PHONE version (Android + PdfBox-Android, which is PDFBox 2.0). Same names as
 * pdf-engine-jvm/src/main/kotlin/leaf/pdf/jvm/Platform.kt; every other engine file is the Windows file itself, copied in at build time.
 */

/** Must run once before any engine call (the app does it at start): PDFBox's font tables and the context PDFium needs. */
object LeafEngine {
    @Volatile lateinit var context: Context
        private set

    fun init(c: Context) {
        context = c.applicationContext
        PDFBoxResourceLoader.init(context)
        // Leaf's own data (OCR languages): kept in the app's files, which Android does not clear by itself as it does the cache
        PdfBoxTools.dataDir = File(context.filesDir, "engine")
    }
}

// ---- pictures: Bitmap here, BufferedImage on Windows ----

internal typealias Raster = Bitmap

internal fun newRaster(w: Int, h: Int, opaque: Boolean = false): Raster =
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { if (opaque) { it.eraseColor(Color.BLACK); it.setHasAlpha(false) } }

private val decodeOptions get() = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inMutable = true }
internal fun decodeRaster(bytes: ByteArray): Raster? = try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) } catch (e: Exception) { null }
internal fun decodeRaster(file: File): Raster? = try { BitmapFactory.decodeFile(file.path, decodeOptions) } catch (e: Exception) { null }

internal fun Raster.pngBytes(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
internal fun Raster.savePng(file: File): Boolean = file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
internal fun Raster.saveJpeg(file: File, quality: Float) { file.outputStream().use { compress(Bitmap.CompressFormat.JPEG, (quality * 100).toInt().coerceIn(1, 100), it) } }

/** Android has no grey picture type: pages and photos are always colour here. */
internal val Raster.isGrey: Boolean get() = false
internal val Raster.isJpegReady: Boolean get() = !hasAlpha()

private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

internal fun Raster.scaledTo(w: Int, h: Int, forJpeg: Boolean = false): Raster {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    // like Windows: a JPEG copy has no see-through channel (see-through parts end up black, as on Windows)
    if (forJpeg) out.eraseColor(Color.BLACK)
    Canvas(out).drawBitmap(this, null, android.graphics.Rect(0, 0, w, h), smooth)
    if (forJpeg) out.setHasAlpha(false)
    return out
}

internal fun Raster.croppedCopy(x: Int, y: Int, w: Int, h: Int): Raster = Bitmap.createBitmap(this, x, y, w, h).copy(Bitmap.Config.ARGB_8888, true)

internal fun Raster.centredOn(w: Int, h: Int): Raster =
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(this, ((w - width) / 2).toFloat(), ((h - height) / 2).toFloat(), null) }

internal fun Raster.onWhite(): Raster = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
    it.eraseColor(Color.WHITE); Canvas(it).drawBitmap(this, 0f, 0f, null); it.setHasAlpha(false)
}

internal fun Raster.turnedClockwise(quarters: Int): Raster {
    val q = ((quarters % 4) + 4) % 4
    if (q == 0) return this
    // exact quarter turns: every pixel moves, none is blended
    val src = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    val w = width; val h = height
    val swap = q % 2 == 1
    val ow = if (swap) h else w; val oh = if (swap) w else h
    val dst = IntArray(ow * oh)
    for (y in 0 until h) for (x in 0 until w) {
        val (nx, ny) = when (q) { 1 -> (h - 1 - y) to x; 2 -> (w - 1 - x) to (h - 1 - y); else -> y to (w - 1 - x) }
        dst[ny * ow + nx] = src[y * w + x]
    }
    return Bitmap.createBitmap(dst, ow, oh, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
}

internal fun Raster.tilted(radians: Double, w: Int, h: Int): Raster = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
    Canvas(it).apply {
        translate(w / 2f, h / 2f); rotate(Math.toDegrees(radians).toFloat()); translate(-width / 2f, -height / 2f)
        drawBitmap(this@tilted, 0f, 0f, smooth)
    }
}

internal fun Raster.blackOut(boxes: List<IntArray>) {
    require(isMutable) { "This page picture cannot be painted on." }
    val c = Canvas(this); val p = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
    for (b in boxes) c.drawRect(b[0].toFloat(), b[1].toFloat(), (b[0] + b[2]).toFloat(), (b[1] + b[3]).toFloat(), p)
}

internal fun Raster.release() = recycle()

internal fun PDFRenderer.renderRgb(page: Int, dpi: Float): Raster = renderImageWithDPI(page, dpi, ImageType.RGB)

// ---- geometry: PointF here, Point2D on Windows ----

internal typealias GPoint = PointF
internal fun gpoint(x: Float, y: Float): GPoint = PointF(x, y)
internal val GPoint.fx: Float get() = x
internal val GPoint.fy: Float get() = y
internal typealias Winding = Path.FillType

internal fun Matrix.moved(x: Float, y: Float): Pair<Float, Float> = transformPoint(x, y).let { it.x to it.y }

// ---- PDFBox 2 here (PdfBox-Android), PDFBox 3 on Windows ----

internal fun parseTokens(stream: PDContentStream): MutableList<Any> = PDFStreamParser(stream).let { it.parse(); it.tokens.toMutableList() }
internal fun parseTokens(bytes: ByteArray): MutableList<Any> = PDFStreamParser(bytes).let { it.parse(); it.tokens.toMutableList() }

/** The operators that track where things are drawn (matrix, save and restore), for engines that measure pictures. */
internal fun com.tom_roush.pdfbox.contentstream.PDFStreamEngine.addStateOperators() {
    addOperator(com.tom_roush.pdfbox.contentstream.operator.state.Concatenate()); addOperator(com.tom_roush.pdfbox.contentstream.operator.state.Restore())
    addOperator(com.tom_roush.pdfbox.contentstream.operator.state.Save()); addOperator(com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters())
    addOperator(com.tom_roush.pdfbox.contentstream.operator.state.SetMatrix())
}

/** PDFBox 2 has no object streams: a plain save (pictures are where the size goes anyway). */
internal fun saveCompact(d: com.tom_roush.pdfbox.pdmodel.PDDocument, f: File) = d.save(f)

internal fun helvetica(): PDType1Font = PDType1Font.HELVETICA

internal fun loadFdf(file: File): FDFDocument = FDFDocument.load(file)
/**
 * PdfBox-Android's own XFDF loader asks Android's XML parser for a switch it does not have ("disallow-doctype-decl") and always fails.
 * Leaf refuses a DOCTYPE itself (no outside files, no entity tricks, as on Windows) and hands the parsed answers to PDFBox.
 */
internal fun loadXfdf(file: File): FDFDocument = FDFDocument(safeXmlBuilder().parse(java.io.ByteArrayInputStream(checkedXml(file.readBytes()))))

/** PDFBox 2 reads several kinds of note as general classes: wrap the same dictionary in the class of its kind. */
internal fun typedNote(a: PDAnnotation): PDAnnotation {
    val d = a.cosObject
    return when (a.subtype) {
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationHighlight.SUB_TYPE -> a as? com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationHighlight ?: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationHighlight(d)
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationUnderline.SUB_TYPE -> a as? com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationUnderline ?: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationUnderline(d)
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationStrikeout.SUB_TYPE -> a as? com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationStrikeout ?: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationStrikeout(d)
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquare.SUB_TYPE -> a as? com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquare ?: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquare(d)
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationCircle.SUB_TYPE -> a as? com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationCircle ?: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationCircle(d)
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationInk.SUB_TYPE -> a as? com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationInk ?: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationInk(d)
        else -> a
    }
}

internal fun glyphLookup(ttf: ByteArray): (Int) -> Int =
    com.tom_roush.fontbox.ttf.TTFParser().parse(java.io.ByteArrayInputStream(ttf)).unicodeCmap.let { c -> { cp -> c.getGlyphId(cp) } }

internal fun isCmyk(cs: com.tom_roush.pdfbox.pdmodel.graphics.color.PDColorSpace?): Boolean = cs?.name == "DeviceCMYK"

/** PDFBox 2 reads a text box as a plain markup note: Leaf's own [PDAnnotationFreeText] wraps the same dictionary. */
internal fun asFreeText(a: PDAnnotation): PDAnnotationFreeText? = when {
    a is PDAnnotationFreeText -> a
    a.subtype == PDAnnotationFreeText.SUB_TYPE -> PDAnnotationFreeText(a.cosObject)
    else -> null
}
internal fun newFreeText(): PDAnnotationFreeText = PDAnnotationFreeText()

internal fun glyphHasInk(font: PDVectorFont, code: Int): Boolean = RectF().also { font.getPath(code).computeBounds(it, true) }.let { !it.isEmpty }

internal fun ttfCovers(file: File, text: String): Boolean =
    com.tom_roush.fontbox.ttf.TTFParser().parse(file).use { ttf ->
        val cmap = ttf.unicodeCmap
        text.codePoints().toArray().all { cp -> Character.isWhitespace(cp) || cmap.getGlyphId(cp) > 0 }
    }

// ---- the rest ----

internal fun currentPid(): Long = android.os.Process.myPid().toLong()
/** Only this app's own process writes to its work folder; any other number is an earlier run that has ended. */
internal fun isProcessAlive(pid: Long): Boolean = pid == currentPid()

internal fun openView(file: File): PdfView = PdfiumAndroidView.openFile(LeafEngine.context, file)

/**
 * Edits always write the whole file on the phone. PDFBox 2 appends only what is marked changed, and Leaf's edits do not mark it,
 * so an appended edit could be silently empty (the phone spike's false pass, 2026-12-17).
 */
internal const val APPENDING_ALLOWED = false

/**
 * PdfBox-Android's font subsetter writes a text map that does not match the letters drawn (a line redrawn in Roboto read back as
 * other letters, in PDFBox and PDFium alike), so the phone embeds whole fonts: bigger files, right words.
 */
internal const val SUBSET_FONTS = false

// ---- fonts the phone has, for lines a PDF's own font cannot draw ----
internal const val THIS_DEVICE = "this phone"
internal const val THIS_DEVICE_SYSTEM = "Android"
internal val FONT_DIR: File get() = File("/system/fonts")
/** Android's own fonts (present on every phone since Android 8): Roboto and Droid Sans, Noto Serif in four styles, Droid Sans Mono. */
internal val FALLBACK_FAMILIES = listOf(
    FallbackFamily("Roboto", listOf("roboto", "arial", "helvetica", "liberationsans", "arimo", "calibri", "segoe", "verdana"), listOf("RobotoStatic-Regular.ttf", "DroidSans-Bold.ttf", "RobotoStatic-Regular.ttf", "DroidSans-Bold.ttf"), "sans"),
    FallbackFamily("Noto Serif", listOf("noto", "times", "tinos", "liberationserif", "georgia", "serif"), listOf("NotoSerif-Regular.ttf", "NotoSerif-Bold.ttf", "NotoSerif-Italic.ttf", "NotoSerif-BoldItalic.ttf"), "serif"),
    FallbackFamily("Droid Sans", listOf("droid"), listOf("DroidSans.ttf", "DroidSans-Bold.ttf", "DroidSans.ttf", "DroidSans-Bold.ttf"), "sans"),
    FallbackFamily("Droid Sans Mono", listOf("courier", "liberationmono", "cour", "mono"), listOf("DroidSansMono.ttf", "DroidSansMono.ttf", "DroidSansMono.ttf", "DroidSansMono.ttf"), "mono"),
)

// ---- reading XML from inside a PDF (XMP details) safely ----
// Android's XML parser does not take the "no DOCTYPE" switch, so Leaf refuses a DOCTYPE itself before parsing: no DOCTYPE means no
// outside files and no entity tricks, the same protection as on Windows.
internal fun safeXmlBuilder(): javax.xml.parsers.DocumentBuilder = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = true
    runCatching { setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true) }
}.newDocumentBuilder()
internal fun checkedXml(xml: ByteArray): ByteArray {
    val head = String(xml, Charsets.ISO_8859_1)
    require(!head.contains("<!DOCTYPE", ignoreCase = true) && !head.contains("<!ENTITY", ignoreCase = true)) { "The details inside this file use a form Leaf does not read." }
    return xml
}
internal fun safeTransformerFactory(): javax.xml.transform.TransformerFactory =
    javax.xml.transform.TransformerFactory.newInstance().apply { runCatching { setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true) } }

// ---- who may vouch for a certificate signature ----
/** The certificate issuers Android trusts; empty when the list cannot be read. */
internal fun trustedRoots(): List<java.security.cert.X509Certificate> = try {
    val ks = java.security.KeyStore.getInstance("AndroidCAStore").also { it.load(null, null) }
    ks.aliases().toList().mapNotNull { ks.getCertificate(it) as? java.security.cert.X509Certificate }
} catch (_: Throwable) { emptyList() }

/**
 * Where open documents keep their versions while they are edited: Leaf's own files, never the cache. Android empties the cache of a running
 * app when the phone is nearly full, which would take the file away from under the person's changes.
 */
internal fun workRoot(): File = File(LeafEngine.context.filesDir, "working/edits")
