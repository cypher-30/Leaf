package leaf.app

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * The list of recently opened PDFs, kept on this PC only (a small text file in [dir]) and never sent anywhere.
 * Newest first, no duplicates, capped at [max]. Page-1 pictures for Home are small PNGs in [dir]/thumbs, named after the file's
 * path, size and modified time so a changed file gets a fresh picture.
 */
class RecentFiles(private val dir: File, private val max: Int = 12) {
    class Entry(val path: String, val openedAt: Long, val pages: Int)

    private val listFile get() = File(dir, "recent.txt")

    @Synchronized fun list(): List<Entry> {
        val f = listFile
        if (!f.isFile) return emptyList()
        return runCatching {
            f.readLines(Charsets.UTF_8).mapNotNull { line ->
                val p = line.split('\t', limit = 3)
                if (p.size < 3) null else Entry(p[2], p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toIntOrNull() ?: 0)
            }
        }.getOrDefault(emptyList()) // an unreadable list is the same as an empty one; the next open writes a fresh file
    }

    /** Puts [file] at the top. Call it only after the file opened successfully. Failing to write never stops the open. */
    @Synchronized fun record(file: File, pages: Int, now: Long = System.currentTimeMillis()) {
        val path = file.absoluteFile.path
        if (path.any { it == '\t' || it == '\n' || it == '\r' }) return
        val next = listOf(Entry(path, now, pages)) + list().filter { !it.path.equals(path, ignoreCase = true) }
        write(next.take(max))
    }

    /** Forgets every recent file and deletes the page pictures. The files themselves are never touched. */
    @Synchronized fun clear() {
        write(emptyList())
        File(dir, "thumbs").listFiles()?.forEach { it.delete() }
    }

    val folder: File get() = dir

    @Synchronized fun remove(path: String) { write(list().filter { it.path != path }) }

    private fun write(entries: List<Entry>) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "recent.txt.tmp")
            tmp.writeText(entries.joinToString("\n") { "${it.openedAt}\t${it.pages}\t${it.path}" }, Charsets.UTF_8)
            // Write beside, then swap in one step: a crash mid-write cannot leave a half-written list.
            Files.move(tmp.toPath(), listFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    fun thumbnailFile(file: File): File {
        val key = "${file.absoluteFile.path.lowercase()}|${file.length()}|${file.lastModified()}"
        val hash = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(dir, "thumbs"), "$hash.png")
    }

    /** Drops thumbnails nobody in the list points to any more, so the folder does not grow without limit. */
    @Synchronized fun tidyThumbnails() {
        val keep = list().map { thumbnailFile(File(it.path)).name }.toSet()
        File(dir, "thumbs").listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    companion object {
        /** %APPDATA%\Leaf, or the folder named by LEAF_DATA_DIR (used by checks so they never touch the real list). */
        fun defaultDir(): File {
            val dir = System.getenv("LEAF_DATA_DIR") ?: (System.getenv("APPDATA")?.let { "$it\\Leaf" } ?: "${System.getProperty("user.home")}\\.leaf")
            return File(dir)
        }
        fun default(): RecentFiles = RecentFiles(defaultDir())
    }
}
