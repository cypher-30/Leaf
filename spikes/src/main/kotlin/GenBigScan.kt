import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * The agreed performance file: an 840-page, about 1 GB scan (A4, 300 dpi, noisy grey paper with lines of text).
 * Twenty distinct page pictures are made; every page carries its own copy (its own image stream), so the file is really
 * 1 GB and every page must be decoded on its own. Run: gradle -p spikes run -Pspike=GenBigScanKt
 */
fun main() {
    val out = File("testdata").apply { mkdirs() }
    val target = File(out, "scan840.pdf")
    val pages = 840; val distinct = 20
    val wantBytes = 1_000_000_000L / pages // about 1.19 MB a page
    val rnd = Random(7)
    fun page(seed: Int, quality: Float): ByteArray {
        val img = BufferedImage(2480, 3508, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color(240, 238, 232); g.fillRect(0, 0, img.width, img.height)
        g.color = java.awt.Color(30, 30, 30); g.font = java.awt.Font("Georgia", java.awt.Font.PLAIN, 56)
        for (l in 0 until 40) g.drawString(LOREM.drop((l * 5 + seed) % LOREM.size).take(9).joinToString(" "), 200, 300 + l * 78)
        g.dispose()
        val r = Random(seed.toLong())
        val px = (img.raster.dataBuffer as java.awt.image.DataBufferInt).data
        for (i in px.indices) {
            val n = r.nextInt(40) - 20; val c = px[i]
            val rr = ((c shr 16 and 255) + n).coerceIn(0, 255); val gg = ((c shr 8 and 255) + n).coerceIn(0, 255); val b = ((c and 255) + n).coerceIn(0, 255)
            px[i] = (rr shl 16) or (gg shl 8) or b
        }
        val w = ImageIO.getImageWritersByFormatName("jpeg").next()
        val p = w.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
        val bos = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(bos).use { ios -> w.output = ios; w.write(null, IIOImage(img, null, null), p) }
        w.dispose()
        return bos.toByteArray()
    }
    // find the JPEG quality that gives about the wanted size per page
    var q = 0.5f
    repeat(6) { val s = page(0, q).size; println("quality $q -> ${s / 1024} KB"); q = (q * (wantBytes.toFloat() / s).let { Math.pow(it.toDouble(), 0.7).toFloat() }).coerceIn(0.05f, 0.95f) }
    val pool = (0 until distinct).map { page(it + 1, q) }
    println("pool of $distinct pictures, ${pool.sumOf { it.size } / distinct / 1024} KB each on average, quality $q")
    PDDocument().use { doc ->
        for (i in 0 until pages) {
            val pg = PDPage(PDRectangle.A4); doc.addPage(pg)
            val im = JPEGFactory.createFromByteArray(doc, pool[(i * 7 + rnd.nextInt(3)) % distinct])
            PDPageContentStream(doc, pg).use { it.drawImage(im, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height) }
        }
        doc.save(target)
    }
    println("${target.name}: $pages pages, ${target.length() / (1024 * 1024)} MB")
}
