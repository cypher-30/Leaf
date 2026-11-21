package leaf.app

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException

/**
 * F083: one Leaf at a time. The first Leaf holds a lock on `instance.lock` in its data folder for as long as it runs (Windows lets
 * the lock go if it ends in any way). A second launch (double-clicking another PDF) cannot take the lock, so it writes the files it
 * was given into `open-requests` and ends; the running Leaf picks them up, opens them as tabs and comes to the front.
 * Files only, no network socket, so Leaf still makes no connection of any kind.
 */
object SingleInstance {
    private const val LOCK = "instance.lock"
    private const val REQUESTS = "open-requests"
    @Volatile private var held: FileLock? = null
    private var raf: RandomAccessFile? = null

    /** True when this process is the one Leaf (it keeps the lock until it ends); false when another Leaf already runs. */
    @Synchronized fun claim(dir: File): Boolean {
        if (held != null) return true
        dir.mkdirs()
        val f = RandomAccessFile(File(dir, LOCK), "rw")
        val lock = try { f.channel.tryLock() } catch (_: OverlappingFileLockException) { null } catch (_: java.io.IOException) { null }
        if (lock == null) { f.close(); return false }
        raf = f; held = lock
        File(dir, REQUESTS).listFiles()?.forEach { it.delete() } // left from an earlier run that ended before reading them
        return true
    }

    /** Lets the lock go (tests, and a clean end). */
    @Synchronized fun release() { runCatching { held?.release() }; runCatching { raf?.close() }; held = null; raf = null }

    /** Hands [files] to the running Leaf. An empty list only asks it to come to the front. Written whole, then renamed, so it is never read half-written. */
    fun handOver(dir: File, files: List<File>) {
        val req = File(dir, REQUESTS).also { it.mkdirs() }
        val name = "${System.currentTimeMillis()}-${ProcessHandle.current().pid()}"
        val tmp = File(req, "$name.tmp")
        tmp.writeText(files.joinToString("\n") { it.absolutePath }, Charsets.UTF_8)
        if (!tmp.renameTo(File(req, "$name.req"))) tmp.delete()
    }

    /** Requests waiting now, oldest first; each is removed once read. */
    fun take(dir: File): List<List<File>> {
        val req = File(dir, REQUESTS)
        val files = req.listFiles { f -> f.name.endsWith(".req") }?.sortedBy { it.name } ?: return emptyList()
        return files.mapNotNull { f ->
            val lines = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()
            f.delete()
            lines?.lines()?.filter { it.isNotBlank() }?.map { File(it) }
        }
    }

    /** In the running Leaf: looks for requests twice a second and passes each to [open] (on a background thread; [open] moves to the UI thread itself). */
    fun watch(dir: File, open: (List<File>) -> Unit) {
        Thread {
            while (true) {
                runCatching { for (r in take(dir)) open(r) }
                Thread.sleep(500)
            }
        }.apply { isDaemon = true; name = "leaf-open-requests" }.start()
    }
}
