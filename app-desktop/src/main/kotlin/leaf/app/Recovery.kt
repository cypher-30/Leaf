package leaf.app

import leaf.pdf.PdfDocument
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.util.Properties

/** A file whose unsaved changes Leaf kept a safety copy of, found after Leaf closed without finishing. */
class Recoverable(
    val name: String,
    /** The file the changes were made to, or null when it was a working copy with no file. */
    val original: File?,
    /** What the original's last-changed time was when the safety copy was made; a different time now means it changed since. */
    val originalModified: Long,
    /** When the safety copy was made (milliseconds since 1970). */
    val savedAt: Long,
    val copy: File,
    internal val meta: File,
)

/**
 * Safety copies of unsaved work, so a crash or power cut never loses it. While Leaf runs it keeps `<dir>/<session>/<tab>.pdf` (a hard link
 * to the version Leaf already holds, so it costs no time or space) plus a small `<tab>.properties` saying whose it is. The session folder holds
 * a lock for as long as Leaf lives; a folder whose lock is free belongs to a Leaf that is gone, and its copies are offered at the next start.
 * Leaf ending normally (Close, with the unsaved-changes question answered) removes its own folder, so only unexpected endings leave anything.
 */
class RecoveryStore(private val root: File) {
    private val session = File(root, "${ProcessHandle.current().pid()}-${System.nanoTime()}")
    private var lockChannel: FileChannel? = null
    private fun lockFile(dir: File) = File(dir, ".lock")

    @Synchronized private fun begin() {
        if (lockChannel != null) return
        session.mkdirs()
        lockChannel = FileChannel.open(lockFile(session).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).also { it.lock() }
    }

    /** Keeps (or replaces) the safety copy for tab [id] with what [doc] holds now. */
    @Synchronized fun keep(id: Int, name: String, original: File?, doc: PdfDocument) {
        begin()
        val pdf = File(session, "$id.pdf")
        doc.keepCopy(pdf)
        val p = Properties().apply {
            setProperty("name", name); setProperty("original", original?.absolutePath ?: "")
            setProperty("originalModified", (original?.takeIf { it.isFile }?.lastModified() ?: 0L).toString()); setProperty("savedAt", System.currentTimeMillis().toString())
        }
        val tmp = File(session, "$id.properties.tmp")
        tmp.outputStream().use { p.store(it, "Leaf safety copy") }
        java.nio.file.Files.move(tmp.toPath(), File(session, "$id.properties").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    /** Forgets the safety copy of tab [id] (it was saved, closed or discarded on purpose). */
    @Synchronized fun drop(id: Int) {
        File(session, "$id.pdf").delete(); File(session, "$id.properties").delete(); File(session, "$id.properties.tmp").delete()
    }

    /** Leaf is ending on purpose: remove everything this run kept and let go of the lock. */
    @Synchronized fun endSession() {
        runCatching { lockChannel?.close() }; lockChannel = null
        session.deleteRecursively()
    }

    /** Test only: what a crash leaves, the lock gone but the copies still there. */
    @Synchronized internal fun simulateCrash() { runCatching { lockChannel?.close() }; lockChannel = null }

    /** Whether the Leaf that made [dir] is gone: its lock can be taken (or there is no lock at all). */
    private fun orphan(dir: File): Boolean {
        val lf = lockFile(dir)
        if (!lf.isFile) return true
        return try {
            FileChannel.open(lf.toPath(), StandardOpenOption.WRITE).use { ch -> ch.tryLock()?.also { it.release() } != null }
        } catch (_: OverlappingFileLockException) { false } // held by this very process
        catch (_: Exception) { false } // cannot tell: leave it alone
    }

    /** Safety copies left by Leaf runs that did not end normally, oldest first. Copies older than 30 days are removed. */
    @Synchronized fun orphans(): List<Recoverable> {
        val out = ArrayList<Recoverable>()
        val cutoff = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        root.listFiles { f -> f.isDirectory && f != session }?.forEach { dir ->
            if (!orphan(dir)) return@forEach
            dir.listFiles { f -> f.name.endsWith(".properties") }?.forEach { meta ->
                val pdf = File(dir, meta.name.removeSuffix(".properties") + ".pdf")
                val r = runCatching {
                    val p = Properties().also { pr -> meta.inputStream().use { pr.load(it) } }
                    // a description without a name and a time is not one of ours (half written, damaged): it is cleaned up, not offered
                    Recoverable(p.getProperty("name")?.takeIf { it.isNotBlank() } ?: error("no name"), p.getProperty("original")?.takeIf { it.isNotBlank() }?.let { File(it) },
                        p.getProperty("originalModified")?.toLongOrNull() ?: 0L, p.getProperty("savedAt")?.toLongOrNull() ?: error("no time"), pdf, meta)
                }.getOrNull()
                if (r == null || !pdf.isFile || r.savedAt in 1 until cutoff) { meta.delete(); pdf.delete() } else out += r
            }
            if (dir.listFiles { f -> f.name.endsWith(".properties") }.isNullOrEmpty()) dir.deleteRecursively()
        }
        return out.sortedBy { it.savedAt }
    }

    /** Throws a safety copy away (restored, or the user does not want it). */
    @Synchronized fun discard(r: Recoverable) {
        r.copy.delete(); r.meta.delete()
        val dir = r.meta.parentFile
        if (dir.listFiles { f -> f.name.endsWith(".properties") }.isNullOrEmpty()) dir.deleteRecursively()
    }

    companion object { fun default(): RecoveryStore = RecoveryStore(File(RecentFiles.defaultDir(), "recovery")) }
}
