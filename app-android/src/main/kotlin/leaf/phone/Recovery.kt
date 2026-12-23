package leaf.phone

import kotlinx.coroutines.asCoroutineDispatcher
import leaf.pdf.PdfDocument
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Unsaved work found after Leaf was closed before it could be saved (F078). */
class Unsaved(
    val id: String,
    /** Android's address of the file the changes were made to, and its name. */
    val uri: String,
    val name: String,
    /** The page the person was on (zero-based), and when the copy was made. */
    val page: Int,
    val savedAt: Long,
    /** The fingerprint of the file as it was without the changes; a different one now means it changed since. Empty: there is no such file (a separate copy). */
    val base: String,
    /** Leaf already tried to open it by itself and was closed again before it settled: from now on it waits for the person. */
    val tried: Boolean,
    val copy: File,
)

/**
 * Safety copies of unsaved work, so nothing is lost when Android closes Leaf in the background, the phone restarts or Leaf crashes: `<id>.pdf`
 * (the open version) and `<id>.json` (whose it is) in Leaf's own files. Not in its cache, which Android empties when the phone is full. The copy
 * goes when the changes are saved or thrown away on purpose. Leaf is one activity with one open file, so all that is found at the start is left over.
 */
class PhoneRecovery(private val dir: File) {
    private fun pdf(id: String) = File(dir, "$id.pdf")
    private fun meta(id: String) = File(dir, "$id.json")

    @Synchronized fun keep(id: String, uri: String, name: String, page: Int, base: String, doc: PdfDocument?) {
        if (doc != null) doc.keepCopy(pdf(id)) // written whole under another name first, so a copy is never half a file
        if (pdf(id).isFile) write(id, uri, name, page, System.currentTimeMillis(), base, tried = false)
    }

    private fun write(id: String, uri: String, name: String, page: Int, at: Long, base: String, tried: Boolean) {
        val tmp = File(dir, "$id.json.tmp")
        tmp.writeText(JSONObject().put("uri", uri).put("name", name).put("page", page).put("at", at).put("base", base).put("tried", tried).toString())
        if (!tmp.renameTo(meta(id))) { tmp.delete(); throw java.io.IOException("could not write the note beside the safety copy") }
    }

    @Synchronized fun markTried(u: Unsaved) = write(u.id, u.uri, u.name, u.page, u.savedAt, u.base, tried = true)

    @Synchronized fun drop(id: String) { meta(id).delete(); pdf(id).delete(); File(dir, "$id.pdf.tmp").delete(); File(dir, "$id.json.tmp").delete() }

    /** What was left over, newest first. Anything half written, and copies older than 30 days, are cleaned up. */
    @Synchronized fun find(): List<Unsaved> {
        val files = dir.listFiles() ?: return emptyList()
        val oldest = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        val out = files.filter { it.name.endsWith(".json") }.mapNotNull { m ->
            val id = m.name.removeSuffix(".json")
            runCatching {
                val o = JSONObject(m.readText())
                Unsaved(id, o.getString("uri"), o.getString("name"), o.optInt("page"), o.getLong("at"), o.optString("base"), o.optBoolean("tried"), pdf(id))
            }.getOrNull()?.takeIf { it.copy.isFile && it.savedAt > oldest }
        }
        val known = out.flatMap { listOf("${it.id}.json", "${it.id}.pdf") }.toSet()
        files.filter { it.name !in known }.forEach { it.delete() }
        return out.sortedByDescending { it.savedAt }
    }

    companion object {
        /** One at a time and in order, also when Android makes the screen again in the same run: a copy is finished before anyone looks for it. */
        private val line = Executors.newSingleThreadExecutor { Thread(it, "leaf-recovery") }
        val inOrder = line.asCoroutineDispatcher()

        /** Waits until every copy asked for so far is written (tests). */
        internal fun settle() { line.submit { }.get() }

        fun fingerprint(f: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
            return d.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
