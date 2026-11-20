package leaf.pdf.jvm

import leaf.pdf.PageFit
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.PicturesResult
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** PDF pages to picture files, and picture files to PDF pages. */
internal object PdfPictures {
    /** Pages bigger than this many pixels are refused, so a huge page at high detail cannot use up the memory. */
    private const val MAX_PIXELS = 120_000_000L
    private const val JPEG_QUALITY = 0.9f
    /** A picture with no known size is placed at this many dots per inch, which makes a phone photo about page sized. */
    private const val ASSUMED_DPI = 150f
    private const val MAX_PAGE_POINTS = 14400f
    private const val MARGIN = 18f

    fun toPictures(source: File, pages: List<Int>, format: PictureFormat, detail: PictureDetail, folder: File,
                   onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, ownerPassword: String? = null): PicturesResult {
        require(pages.isNotEmpty()) { "Choose at least one page." }
        require(!folder.exists()) { "The folder ${folder.name} already exists. Choose a different name." }
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val base = source.name.removeSuffix(".pdf").removeSuffix(".PDF")
        var made = false
        try {
            Loader.loadPDF(RandomAccessReadBufferedFile(source), password).use { d ->
                val total = d.numberOfPages
                require(pages.all { it in 0 until total }) { "A chosen page is not in this file." }
                val scale = detail.dpi / 72f
                for (p in pages) {
                    val box = d.getPage(p).cropBox
                    val pixels = (box.width * scale).toLong() * (box.height * scale).toLong()
                    require(pixels <= MAX_PIXELS) { "Page ${p + 1} is very large and would need too much memory at ${detail.label} detail. Choose Small, or leave that page out." }
                }
                folder.mkdirs(); made = true
                val digits = maxOf(2, total.toString().length)
                val renderer = PDFRenderer(d)
                val writer = if (format == PictureFormat.Jpeg) ImageIO.getImageWritersByFormatName("jpeg").next() else null
                try {
                    for ((i, p) in pages.withIndex()) {
                        if (cancelled()) throw CancellationException("Stopped.")
                        val img = renderer.renderImageWithDPI(p, detail.dpi.toFloat(), ImageType.RGB)
                        val out = File(folder, "$base page ${(p + 1).toString().padStart(digits, '0')}.${format.extension}")
                        if (writer == null) require(ImageIO.write(img, "png", out)) { "Leaf could not save ${out.name}." }
                        else Files.newOutputStream(out.toPath()).use { os ->
                            ImageIO.createImageOutputStream(os).use { ios ->
                                writer.output = ios
                                val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = JPEG_QUALITY }
                                writer.write(null, IIOImage(img, null, null), param)
                            }
                        }
                        img.flush()
                        onProgress(i + 1, pages.size)
                    }
                } finally { writer?.dispose() }
            }
            val files = folder.listFiles().orEmpty()
            return PicturesResult(folder, files.size, files.sumOf { it.length() })
        } catch (e: Throwable) {
            if (made) folder.deleteRecursively()
            throw e
        }
    }

    private fun pictureOf(doc: PDDocument, file: File): PDImageXObject {
        val ext = file.extension.lowercase()
        if (ext == "jpg" || ext == "jpeg") {
            // keep the original JPEG bytes, so the picture is not re-compressed (and so not blurred a second time)
            try { return JPEGFactory.createFromStream(doc, file.inputStream().buffered()) } catch (_: Exception) { /* unusual colour mode: decode it instead */ }
        }
        val img: BufferedImage = try { ImageIO.read(file) } catch (_: Exception) { null }
            ?: throw IllegalArgumentException("Leaf could not read the picture ${file.name}. It may be damaged or not really a picture.")
        return LosslessFactory.createFromImage(doc, img)
    }

    fun fromPictures(pictures: List<File>, fit: PageFit, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): Int {
        require(pictures.isNotEmpty()) { "Add at least one picture." }
        require(!target.exists()) { "${target.name} already exists. Choose a different name." }
        val missing = pictures.firstOrNull { !it.isFile }
        require(missing == null) { "Leaf cannot find ${missing!!.name} any more." }
        val tmp = File(target.path + ".leaf-tmp")
        try {
            PDDocument().use { d ->
                for ((i, f) in pictures.withIndex()) {
                    if (cancelled()) throw CancellationException("Stopped.")
                    val image = pictureOf(d, f)
                    val w = image.width.toFloat(); val h = image.height.toFloat()
                    val page: PDRectangle; val x: Float; val y: Float; val dw: Float; val dh: Float
                    if (fit == PageFit.PictureSize) {
                        var pw = w * 72f / ASSUMED_DPI; var ph = h * 72f / ASSUMED_DPI
                        val shrink = minOf(1f, MAX_PAGE_POINTS / maxOf(pw, ph)); pw *= shrink; ph *= shrink
                        page = PDRectangle(pw, ph); x = 0f; y = 0f; dw = pw; dh = ph
                    } else {
                        val base = if (fit == PageFit.A4) PDRectangle.A4 else PDRectangle.LETTER
                        page = if (w > h) PDRectangle(base.height, base.width) else base
                        val k = minOf((page.width - 2 * MARGIN) / w, (page.height - 2 * MARGIN) / h)
                        dw = w * k; dh = h * k; x = (page.width - dw) / 2f; y = (page.height - dh) / 2f
                    }
                    val p = PDPage(page); d.addPage(p)
                    PDPageContentStream(d, p).use { it.drawImage(image, x, y, dw, dh) }
                    onProgress(i + 1, pictures.size)
                }
                d.save(tmp)
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return pictures.size
        } finally { if (tmp.exists()) tmp.delete() }
    }
}
