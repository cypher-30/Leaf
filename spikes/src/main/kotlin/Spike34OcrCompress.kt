import net.sourceforge.tess4j.Tesseract
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdfwriter.compress.CompressParameters
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File

fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}0-9]+")).filter { it.length > 2 }

fun spike3() {
    println("== Spike 3: OCR (Tess4J 5.20 / Tesseract 5.5.3, English fast model) ==")
    val tess = Tesseract().apply { setDatapath(File("tessdata").absolutePath); setLanguage("eng") }
    fun run(label: String, img: BufferedImage, expected: List<String>) {
        val t = System.nanoTime()
        val txt = tess.doOCR(img)
        val ms = (System.nanoTime() - t) / 1e6
        val got = words(txt); val exp = expected.toSet()
        val hit = got.count { it in exp }
        println("[$label] ${img.width}x${img.height} px: ${"%.0f".format(ms)} ms, words read=${got.size}, found in expected vocabulary=${hit} (${if (got.isEmpty()) 0 else 100 * hit / got.size}%)")
        println("    first line: " + txt.lines().firstOrNull { it.isNotBlank() }?.take(80))
    }
    val vocab = words(LOREM.joinToString(" ") + " page greenway allotment rules")
    // clean text page rendered at 300 dpi
    Loader.loadPDF(File("testdata/text300.pdf")).use { d -> run("clean page, 300 dpi", PDFRenderer(d).renderImageWithDPI(0, 300f, ImageType.GRAY), vocab) }
    // noisy scan page rendered at its native 300 dpi, then at 200 dpi
    Loader.loadPDF(File("testdata/scan120.pdf")).use { d ->
        val r = PDFRenderer(d)
        run("noisy scan, 300 dpi", r.renderImageWithDPI(0, 300f, ImageType.GRAY), vocab)
        run("noisy scan, 200 dpi", r.renderImageWithDPI(3, 200f, ImageType.GRAY), vocab)
    }
}

fun downsample(src: BufferedImage, scale: Double): BufferedImage {
    val w = (src.width * scale).toInt(); val h = (src.height * scale).toInt()
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.drawImage(src, 0, 0, w, h, null); g.dispose(); return out
}

fun spike4() {
    println("== Spike 4: compression (absolute ratios; PDFgear comparison was not possible) ==")
    // 4a. scan: re-sample every page image to 150 dpi, JPEG quality 0.6
    val scan = File("testdata/scan120.pdf")
    val out = File("testdata/scan120-small.pdf")
    val t = System.nanoTime()
    Loader.loadPDF(RandomAccessReadBufferedFile(scan)).use { doc ->
        var n = 0
        for (page in doc.pages) {
            val res = page.resources
            for (name in res.xObjectNames.toList()) {
                val x = res.getXObject(name)
                if (x is PDImageXObject) {
                    val small = downsample(x.image, 0.5)
                    res.put(name, JPEGFactory.createFromImage(doc, small, 0.6f, 150))
                    n++
                }
            }
        }
        doc.save(out)
        println("[scan120] re-sampled $n images")
    }
    val ms = (System.nanoTime() - t) / 1e6
    val a = scan.length() / 1048576.0; val b = out.length() / 1048576.0
    println("[scan120] ${"%.1f".format(a)} MB -> ${"%.1f".format(b)} MB (${"%.0f".format(100 - 100 * b / a)}% smaller) in ${"%.1f".format(ms / 1000)} s = ${"%.0f".format(ms / 120)} ms/page")
    // 4b. text: structural compression only (object streams + flate), text must stay identical
    val txt = File("testdata/text300.pdf"); val txt2 = File("testdata/text300-objstm.pdf")
    val t2 = System.nanoTime()
    Loader.loadPDF(RandomAccessReadBufferedFile(txt)).use { it.save(txt2, CompressParameters.DEFAULT_COMPRESSION) }
    val ms2 = (System.nanoTime() - t2) / 1e6
    val same = Loader.loadPDF(txt).use { PDFTextStripper().getText(it) } == Loader.loadPDF(txt2).use { PDFTextStripper().getText(it) }
    println("[text300] ${txt.length() / 1024} KB -> ${txt2.length() / 1024} KB in ${"%.0f".format(ms2)} ms, extracted text identical=$same")
    // 4c. is the scan still readable after compression? OCR one page of the small file
    val tess = Tesseract().apply { setDatapath(File("tessdata").absolutePath); setLanguage("eng") }
    Loader.loadPDF(out).use { d ->
        val img = PDFRenderer(d).renderImageWithDPI(0, 150f, ImageType.GRAY)
        val tt = System.nanoTime(); val s = tess.doOCR(img); val dt = (System.nanoTime() - tt) / 1e6
        val vocab = words(LOREM.joinToString(" ")).toSet(); val got = words(s)
        println("[scan120-small] OCR at 150 dpi: ${"%.0f".format(dt)} ms, words=${got.size}, in vocabulary=${got.count { it in vocab }}")
    }
}

fun main(args: Array<String>) {
    if (args.contains("ocr") || args.isEmpty()) spike3()
    if (args.contains("compress") || args.isEmpty()) spike4()
}
