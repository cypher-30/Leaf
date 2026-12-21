package leaf.phone

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File

/**
 * Files for the whole-file tools (Merge, Split, Make smaller, Passwords, Scan to text, Convert, Batch). The engine works on plain files,
 * so a file the person picks is copied into Leaf's cache first; results are written to Leaf's cache and then copied to the place the
 * person chose with Android's own screens (a new file, or a folder for several files). Nothing is sent anywhere.
 */
class PhoneFiles(private val context: Context) {
    /** Leaf's working folder for tools: emptied when the app starts. */
    val work: File get() = File(context.cacheDir, "tools").apply { mkdirs() }

    init { runCatching { File(context.cacheDir, "tools").deleteRecursively() } }

    /** A new empty folder inside [work] for one run of a tool. */
    fun runFolder(): File = File(work, "run-${System.nanoTime()}").apply { mkdirs() }

    /** The name Android gives the file, or the last part of its address. */
    fun nameOf(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    /** Copies the file at [uri] into [folder] under its own name (made unique), and returns the copy. */
    fun copyIn(uri: Uri, folder: File = runFolder()): File {
        val base = nameOf(uri).replace(Regex("""[\\/:*?"<>|]"""), "_")
        var f = File(folder, base); var n = 2
        while (f.exists()) { f = File(folder, base.substringBeforeLast('.') + " ($n)." + base.substringAfterLast('.', "pdf")); n++ }
        val input = if (uri.scheme == "file") File(uri.path!!).inputStream() else context.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException()
        input.use { i -> f.outputStream().use { i.copyTo(it, 1 shl 16) } }
        return f
    }

    /** Writes [file] into the new file at [target] (from Android's "Save as" screen). */
    fun copyOut(file: File, target: Uri) {
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw java.io.FileNotFoundException()
        out.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 16) } }
    }

    /**
     * Writes each of [files] as a new file in the folder at [tree] (from Android's "choose a folder" screen). Android adds " (1)" to a
     * name that is already taken, so nothing there is replaced. Returns how many were written.
     */
    fun copyOutToFolder(files: List<File>, tree: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        var done = 0
        for (f in files) {
            val made = DocumentsContract.createDocument(context.contentResolver, parent, mimeOf(f), f.name)
                ?: throw java.io.IOException("Android did not let Leaf make ${f.name} in that folder.")
            copyOut(f, made)
            done++; onProgress(done, files.size)
        }
        return done
    }

    /** The folder's name as Android shows it, for the Done message. */
    fun folderName(tree: Uri): String = runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: "the folder you chose"

    companion object {
        fun mimeOf(f: File): String = when (f.extension.lowercase()) {
            "pdf" -> "application/pdf"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"
            "txt" -> "text/plain"; "md" -> "text/markdown"; "html", "htm" -> "text/html"
            else -> "application/octet-stream"
        }

        /** "report.pdf" -> "report (merged).pdf": the name offered in the "Save as" screen. */
        fun suggested(original: String, what: String, ext: String = "pdf"): String = original.substringBeforeLast('.').ifBlank { "Leaf" } + " ($what).$ext"
    }
}
