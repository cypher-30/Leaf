package leaf.app

import java.io.File
import java.util.zip.ZipFile

/** Takes the pages out of a comic book file (CBZ: a zip of pictures) so they can be turned into a PDF (F009). */
object Comics {
    private val PICTURES = setOf("png", "jpg", "jpeg", "gif", "bmp", "tif", "tiff")
    const val MAX_PAGES = 5000
    const val MAX_BYTES = 1_500_000_000L

    /** "page2" before "page10": numbers inside names are compared as numbers. */
    internal val natural = Comparator<String> { a, b ->
        val x = Regex("\\d+|\\D+").findAll(a.lowercase()).map { it.value }.toList(); val y = Regex("\\d+|\\D+").findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]; val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) (p.trimStart('0').padStart(20, '0')).compareTo(q.trimStart('0').padStart(20, '0')) else p.compareTo(q)
            if (c != 0) return@Comparator c
        }
        x.size - y.size
    }

    /**
     * Writes the pictures of [cbz] into a new folder inside [into] and returns them in reading order. Names inside the zip are never used as paths, so a
     * crafted file cannot write outside the folder. Throws a plain-words [IllegalArgumentException] if there is nothing usable.
     */
    fun extract(cbz: File, into: File): List<File> {
        if (!cbz.name.endsWith(".cbz", true) && !cbz.name.endsWith(".zip", true)) throw IllegalArgumentException("${cbz.name} is not a comic book file. Leaf opens .cbz files (a zip of page pictures). A .cbr needs unpacking with another program first.")
        val zip = try { ZipFile(cbz) } catch (_: Exception) { throw IllegalArgumentException("Leaf could not open ${cbz.name}. It may be damaged, or it may not be a zip file.") }
        zip.use { z ->
            val entries = z.entries().asSequence().filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in PICTURES && !it.name.substringAfterLast('/').startsWith(".") && !it.name.startsWith("__MACOSX") }
                .sortedWith { a, b -> natural.compare(a.name, b.name) }.toList()
            if (entries.isEmpty()) throw IllegalArgumentException("There are no page pictures in ${cbz.name}. Leaf reads PNG, JPG, BMP, GIF and TIFF pictures.")
            if (entries.size > MAX_PAGES) throw IllegalArgumentException("${cbz.name} has ${entries.size} pictures, more than the ${MAX_PAGES} Leaf will take at once.")
            if (entries.sumOf { it.size.coerceAtLeast(0) } > MAX_BYTES) throw IllegalArgumentException("The pictures in ${cbz.name} add up to more than 1.5 GB, which is too much to turn into one PDF.")
            val dir = File(into, cbz.nameWithoutExtension.take(60) + "-" + System.currentTimeMillis()).also { it.mkdirs() }
            val out = ArrayList<File>(); var written = 0L
            for ((i, e) in entries.withIndex()) {
                val f = File(dir, "%04d.%s".format(i + 1, e.name.substringAfterLast('.').lowercase()))
                z.getInputStream(e).use { input -> f.outputStream().use { o -> val buf = ByteArray(65536); while (true) { val n = input.read(buf); if (n < 0) break; written += n; if (written > MAX_BYTES) throw IllegalArgumentException("The pictures in ${cbz.name} are larger than they claimed, so Leaf stopped."); o.write(buf, 0, n) } } }
                out += f
            }
            return out
        }
    }
}
