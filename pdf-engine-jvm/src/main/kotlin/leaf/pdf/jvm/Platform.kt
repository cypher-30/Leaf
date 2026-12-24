package leaf.pdf.jvm

import leaf.pdf.PdfView
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.contentstream.PDContentStream
import org.apache.pdfbox.pdmodel.fdf.FDFDocument
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.PDVectorFont
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFreeText
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.util.Matrix
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Point2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/*
 * The engine's platform file, WINDOWS version. The engine's other files are shared with the phone (pdf-engine-android copies them
 * in at build time); everything that differs between desktop Java + PDFBox 3 and Android + PdfBox-Android (PDFBox 2) lives here.
 * The phone's pdf-engine-android/src/main/kotlin/leaf/pdf/jvm/Platform.kt has the same names. Keep the two in step.
 */

// ---- pictures: BufferedImage here, Bitmap on the phone ----

internal typealias Raster = BufferedImage

/** A new picture, see-through unless [opaque]. */
internal fun newRaster(w: Int, h: Int, opaque: Boolean = false): Raster = BufferedImage(w, h, if (opaque) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB)

/** A picture file's bytes (PNG, JPEG, GIF, BMP) as a picture, or null when it is not one. */
internal fun decodeRaster(bytes: ByteArray): Raster? = try { ImageIO.read(ByteArrayInputStream(bytes)) } catch (e: Exception) { null }
internal fun decodeRaster(file: File): Raster? = try { ImageIO.read(file) } catch (e: Exception) { null }

internal fun Raster.pngBytes(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(this, "png", it) }.toByteArray()
internal fun Raster.savePng(file: File): Boolean = ImageIO.write(this, "png", file)

internal fun Raster.saveJpeg(file: File, quality: Float) {
    val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
    try {
        file.outputStream().use { os ->
            ImageIO.createImageOutputStream(os).use { ios ->
                writer.output = ios
                val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
                writer.write(null, IIOImage(this, null, null), param)
            }
        }
    } finally { writer.dispose() }
}

internal val Raster.isGrey: Boolean get() = type == BufferedImage.TYPE_BYTE_GRAY

/** Grey or plain RGB: a JPEG can be made from it as it is. */
internal val Raster.isJpegReady: Boolean get() = type == BufferedImage.TYPE_BYTE_GRAY || type == BufferedImage.TYPE_INT_RGB

/**
 * This picture redrawn [w] x [h]. [forJpeg]: grey stays grey and everything else becomes plain RGB (what a JPEG holds), drawn with
 * the smoothest scaling; otherwise a see-through copy with quicker smooth scaling.
 */
internal fun Raster.scaledTo(w: Int, h: Int, forJpeg: Boolean = false): Raster {
    val out = if (forJpeg) BufferedImage(w, h, if (isGrey) BufferedImage.TYPE_BYTE_GRAY else BufferedImage.TYPE_INT_RGB) else BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    if (forJpeg) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    } else g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.drawImage(this, 0, 0, w, h, null); g.dispose()
    return out
}

/** A see-through copy of the part from ([x], [y]), [w] x [h]. */
internal fun Raster.croppedCopy(x: Int, y: Int, w: Int, h: Int): Raster {
    val part = getSubimage(x, y, w, h)
    return BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { drawImage(part, 0, 0, null); dispose() } }
}

/** A see-through [w] x [h] canvas with this picture in its middle. */
internal fun Raster.centredOn(w: Int, h: Int): Raster =
    BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { c -> c.createGraphics().apply { drawImage(this@centredOn, (w - width) / 2, (h - height) / 2, null); dispose() } }

/** A copy without the see-through channel, on white (a JPEG cannot hold one). */
internal fun Raster.onWhite(): Raster =
    BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { o -> o.createGraphics().apply { color = Color.WHITE; fillRect(0, 0, o.width, o.height); drawImage(this@onWhite, 0, 0, null); dispose() } }

/** This picture turned clockwise by [quarters] quarter turns (0 gives it back as it is). */
internal fun Raster.turnedClockwise(quarters: Int): Raster {
    val q = ((quarters % 4) + 4) % 4
    if (q == 0) return this
    val w = width; val h = height
    val swap = q % 2 == 1
    val out = BufferedImage(if (swap) h else w, if (swap) w else h, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until h) for (x in 0 until w) {
        val (nx, ny) = when (q) { 1 -> (h - 1 - y) to x; 2 -> (w - 1 - x) to (h - 1 - y); else -> y to (w - 1 - x) }
        out.setRGB(nx, ny, getRGB(x, y))
    }
    return out
}

/** This picture turned by [radians] about its middle, on a see-through [w] x [h] canvas, smoothly. */
internal fun Raster.tilted(radians: Double, w: Int, h: Int): Raster {
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    out.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        translate(w / 2.0, h / 2.0); rotate(radians); translate(-this@tilted.width / 2.0, -this@tilted.height / 2.0)
        drawImage(this@tilted, 0, 0, null); dispose()
    }
    return out
}

/** Paints solid black boxes over this picture (redaction). Each box is (x, y, w, h) in pixels. */
internal fun Raster.blackOut(boxes: List<IntArray>) {
    val g = createGraphics(); g.color = Color.BLACK
    for (b in boxes) g.fillRect(b[0], b[1], b[2], b[3])
    g.dispose()
}

internal fun Raster.release() = flush()

/** Page [page] drawn as an RGB picture at [dpi]. */
internal fun PDFRenderer.renderRgb(page: Int, dpi: Float): Raster = renderImageWithDPI(page, dpi, ImageType.RGB)

// ---- geometry: Point2D here, PointF on the phone ----

internal typealias GPoint = Point2D
internal fun gpoint(x: Float, y: Float): GPoint = Point2D.Float(x, y)
internal val GPoint.fx: Float get() = x.toFloat()
internal val GPoint.fy: Float get() = y.toFloat()
/** How PDFBox names a fill rule in its drawing callbacks. */
internal typealias Winding = Int

/** Where [m] takes the point ([x], [y]). */
internal fun Matrix.moved(x: Float, y: Float): Pair<Float, Float> = transformPoint(x, y).let { it.x.toFloat() to it.y.toFloat() }

// ---- PDFBox 3 here, PDFBox 2 (PdfBox-Android) on the phone ----

/** The drawing instructions of a page, appearance or form picture, as PDFBox tokens. */
internal fun parseTokens(stream: PDContentStream): MutableList<Any> = PDFStreamParser(stream).parse()
internal fun parseTokens(bytes: ByteArray): MutableList<Any> = PDFStreamParser(bytes).parse()

/** The operators that track where things are drawn (matrix, save and restore), for engines that measure pictures. */
internal fun org.apache.pdfbox.contentstream.PDFStreamEngine.addStateOperators() {
    addOperator(org.apache.pdfbox.contentstream.operator.state.Concatenate(this)); addOperator(org.apache.pdfbox.contentstream.operator.state.Restore(this))
    addOperator(org.apache.pdfbox.contentstream.operator.state.Save(this)); addOperator(org.apache.pdfbox.contentstream.operator.state.SetGraphicsStateParameters(this))
    addOperator(org.apache.pdfbox.contentstream.operator.state.SetMatrix(this))
}

/** Saves with object streams, which also packs the file's own structure (PDFBox 3). */
internal fun saveCompact(d: org.apache.pdfbox.pdmodel.PDDocument, f: File) = d.save(f, org.apache.pdfbox.pdfwriter.compress.CompressParameters.DEFAULT_COMPRESSION)

internal fun helvetica(): PDType1Font = PDType1Font(Standard14Fonts.FontName.HELVETICA)

internal fun loadFdf(file: File): FDFDocument = Loader.loadFDF(file)
internal fun loadXfdf(file: File): FDFDocument = Loader.loadXFDF(file)

/** [a] as the class of its kind (PDFBox 3 already reads each kind of note as its own class). */
internal fun typedNote(a: PDAnnotation): PDAnnotation = a

/** A font file's glyph number for each character (0 = the font has no letter for it). */
internal fun glyphLookup(ttf: ByteArray): (Int) -> Int =
    org.apache.fontbox.ttf.TTFParser().parse(org.apache.pdfbox.io.RandomAccessReadBuffer(ttf)).unicodeCmapLookup.let { c -> { cp -> c.getGlyphId(cp) } }

internal fun isCmyk(cs: org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace?): Boolean = cs is org.apache.pdfbox.pdmodel.graphics.color.PDDeviceCMYK

/** [a] as a text box (FreeText), or null. */
internal fun asFreeText(a: PDAnnotation): PDAnnotationFreeText? = a as? PDAnnotationFreeText
internal fun newFreeText(): PDAnnotationFreeText = PDAnnotationFreeText()

/** True when [font] draws something for [code] (a space or a missing glyph draws nothing). */
internal fun glyphHasInk(font: PDVectorFont, code: Int): Boolean = !font.getPath(code).bounds2D.isEmpty

/** True when the TrueType font [file] has a letter for every character of [text]. */
internal fun ttfCovers(file: File, text: String): Boolean =
    org.apache.fontbox.ttf.TTFParser().parse(org.apache.pdfbox.io.RandomAccessReadBufferedFile(file)).use { ttf ->
        val cmap = ttf.getUnicodeCmapLookup(false)
        text.codePoints().toArray().all { cp -> Character.isWhitespace(cp) || cmap.getGlyphId(cp) > 0 }
    }

// ---- the rest ----

internal fun currentPid(): Long = ProcessHandle.current().pid()
internal fun isProcessAlive(pid: Long): Boolean = ProcessHandle.of(pid).isPresent

/** Opens a read view of [file] for the reader (PDFium). */
internal fun openView(file: File): PdfView = PdfiumView(file)

/** Big files may get edits appended instead of written whole (PDFBox 3 records what changed by itself). */
internal const val APPENDING_ALLOWED = true

/** Fonts are embedded with only the letters used (the phone embeds whole fonts: see its Platform.kt). */
internal const val SUBSET_FONTS = true

// ---- fonts the device has, for lines a PDF's own font cannot draw ----
/** How messages name this computer. */
internal const val THIS_DEVICE = "this PC"
internal const val THIS_DEVICE_SYSTEM = "Windows"
internal val FONT_DIR: java.io.File get() = java.io.File((System.getenv("WINDIR") ?: "C:\\Windows") + "\\Fonts")
/** In the order Leaf tries them (Arial first); a PDF naming one of them gets it first. */
internal val FALLBACK_FAMILIES = listOf(
    FallbackFamily("Georgia", listOf("georgia"), listOf("georgia.ttf", "georgiab.ttf", "georgiai.ttf", "georgiaz.ttf"), "serif"),
    FallbackFamily("Calibri", listOf("calibri"), listOf("calibri.ttf", "calibrib.ttf", "calibrii.ttf", "calibriz.ttf"), "sans"),
    FallbackFamily("Times New Roman", listOf("times", "tinos", "liberationserif"), listOf("times.ttf", "timesbd.ttf", "timesi.ttf", "timesbi.ttf"), "serif"),
    FallbackFamily("Arial", listOf("arial", "helvetica", "liberationsans", "arimo"), listOf("arial.ttf", "arialbd.ttf", "ariali.ttf", "arialbi.ttf"), "sans"),
    FallbackFamily("Courier New", listOf("courier", "liberationmono", "cour"), listOf("cour.ttf", "courbd.ttf", "couri.ttf", "courbi.ttf"), "mono"),
    FallbackFamily("Verdana", listOf("verdana"), listOf("verdana.ttf", "verdanab.ttf", "verdanai.ttf", "verdanaz.ttf"), "sans"),
    FallbackFamily("Segoe UI", listOf("segoeui", "segoe"), listOf("segoeui.ttf", "segoeuib.ttf", "segoeuii.ttf", "segoeuiz.ttf"), "sans"),
).sortedBy { listOf("Arial", "Times New Roman", "Segoe UI", "Georgia", "Calibri", "Verdana", "Courier New").indexOf(it.display) } // the order before families moved here

// ---- reading XML from inside a PDF (XMP details) safely: no DOCTYPE, so no outside files and no entity tricks ----
internal fun safeXmlBuilder(): javax.xml.parsers.DocumentBuilder = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = true
    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true)
}.newDocumentBuilder()
/** The parser itself refuses a DOCTYPE on Windows, so the bytes pass as they are. */
internal fun checkedXml(xml: ByteArray): ByteArray = xml
internal fun safeTransformerFactory(): javax.xml.transform.TransformerFactory =
    javax.xml.transform.TransformerFactory.newInstance().apply { setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true) }

// ---- who may vouch for a certificate signature ----
/** The certificate issuers Windows trusts; empty when the list cannot be read. */
internal fun trustedRoots(): List<java.security.cert.X509Certificate> = try {
    val ks = java.security.KeyStore.getInstance("Windows-ROOT").also { it.load(null, null) }
    ks.aliases().toList().mapNotNull { ks.getCertificate(it) as? java.security.cert.X509Certificate }
} catch (_: Throwable) { emptyList() }

/** Where open documents keep their versions while they are edited. */
internal fun workRoot(): java.io.File = java.io.File(System.getProperty("java.io.tmpdir"), "leaf-work")
