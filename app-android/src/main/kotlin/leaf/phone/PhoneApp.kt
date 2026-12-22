package leaf.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.PdfDocument
import leaf.pdf.android.PasswordNeeded
import leaf.pdf.android.PdfiumAndroidView
import leaf.pdf.jvm.Pdf
import java.io.File
import leaf.ui.theme.ThemeChoice

enum class Screen { Home, Reader, Settings, Tools, Merge, Split, Organise, Compress, Protect, Ocr, Convert, Batch, Scan, Compare }

/** A plain-words problem to show: what happened and what to do. */
class Problem(val title: String, val body: String, val forget: String? = null)

/** The file waiting for its password ([wrong] = the last one typed did not open it). */
class PasswordAsk(val uri: Uri, val name: String, val wrong: Boolean)

/**
 * An open file. Leaf edits a private copy ([work], in its own cache) through the shared engine ([doc]); Save writes that copy back over
 * the file at [uri]. [locked]: it was opened with a password, so only Save a copy works (the copy has no password), as on Windows.
 */
class OpenFile(val uri: Uri, val name: String, val doc: PdfDocument, val work: File, val locked: Boolean, startPage: Int) {
    /** The scrolling pages. Made again when an edit changes the number of pages or a page's size (Organise, Crop, Resize). */
    var reader by mutableStateOf(ReaderState({ doc.view as PdfiumAndroidView }, startPage)); private set
    private var shape = layoutKey()

    /** The page count and every page's size: when this changes, the pages are laid out again. */
    private fun layoutKey(): List<Float> = doc.view.let { v -> (0 until v.pageCount).flatMap { i -> v.pageSize(i).let { listOf(it.widthPt, it.heightPt) } } }
    /** Mirrors doc.revision so the screen redraws its buttons after an edit, undo, redo or save. */
    var revision by mutableIntStateOf(doc.revision)
    /** Mirrors doc.dirty: there are changes not yet written to the file. */
    var dirty by mutableStateOf(false)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    /** Leaf's copy is saved but could not be written over the person's file yet: still counts as unsaved. */
    var unwritten = false

    /** Call after anything that changed the document: the reader drops its old pictures, the buttons update. */
    fun refresh() {
        if (doc.revision != revision) {
            val now = layoutKey()
            if (now != shape) {
                val at = reader.currentPage
                reader.dispose()
                reader = ReaderState({ doc.view as PdfiumAndroidView }, at.coerceIn(0, maxOf(0, doc.view.pageCount - 1)))
                shape = now
            } else reader.changed()
        }
        revision = doc.revision; dirty = doc.dirty || unwritten; canUndo = doc.canUndo; canRedo = doc.canRedo
    }
}

/** What Leaf is doing that the person waits for (shown as a small bar; other edits wait until it is done). */
class Busy(val label: String)

/** Save could not write over the file: [reason] in plain words; Save a copy is offered instead. */
class SaveRefused(val reason: String)

/** Everything the phone app shows, outside the reader's scrolling and zoom. One per activity; survives turning the phone. */
class PhoneApp(private val context: Context, val prefs: Prefs = Prefs(context)) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var screen by mutableStateOf(Screen.Home)
    /** Files the whole-file tools read and write. */
    val files = PhoneFiles(context)
    /** Each tool's choices, kept while the person visits Android's file screens or another tool. */
    var mergeState: MergeState? = null
    var splitState: SplitState? = null
    /** Where a tool goes back to (Home, the Tools list or the reader). */
    private var toolFrom = Screen.Home

    /** Opens a tool screen; Back returns to the screen it was opened from. */
    /** A PDF chosen in Organise to add pages from (its picker, or a test); Organise copies it and asks which pages and where. */
    var organiseAdd by mutableStateOf<Uri?>(null)
    /** Set before [organiseAdd] when the chosen PDF's pages replace these pages (zero-based) instead of being added (F038). */
    var organiseReplacing by mutableStateOf<List<Int>?>(null)

    fun openTool(s: Screen) { if (screen != s) { if (screen == Screen.Home || screen == Screen.Reader) toolFrom = screen; screen = s } }

    fun backFromTool() {
        screen = when {
            screen != Screen.Tools && toolFrom == Screen.Home && screen != Screen.Organise -> Screen.Tools
            toolFrom == Screen.Reader && file != null -> Screen.Reader
            else -> Screen.Home
        }
    }
    /** Where Settings goes back to. */
    var settingsFrom = Screen.Home
    var theme by mutableStateOf(prefs.theme)
    var recents by mutableStateOf(prefs.recents())
    var opening by mutableStateOf<String?>(null)
    var problem by mutableStateOf<Problem?>(null)
    var askPassword by mutableStateOf<PasswordAsk?>(null)
    var file by mutableStateOf<OpenFile?>(null)
    var busy by mutableStateOf<Busy?>(null)
    var saveRefused by mutableStateOf<SaveRefused?>(null)
    /** Set when the person asked to leave a file with unsaved changes: asks Save, Don't save or Cancel. */
    var askLeave by mutableStateOf(false)
    /** A short message after an action, such as "Saved". */
    var toast by mutableStateOf<String?>(null)
    private var openJob: Job? = null

    /** Leaf's private copies of open files. */
    private val openDir get() = File(context.cacheDir, "open").apply { mkdirs() }

    init {
        // copies left by a file that was open when the app was closed last time
        runCatching { openDir.listFiles()?.forEach { it.delete() } }
    }

    /** Copies the file at [uri] into Leaf's cache, so the engine can edit it and Save can write it back. */
    private fun copyIn(uri: Uri): File {
        val f = File(openDir, "${System.nanoTime()}.pdf")
        val input = context.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException()
        input.use { i -> f.outputStream().use { i.copyTo(it, 1 shl 16) } }
        return f
    }

    fun chooseTheme(t: ThemeChoice) { theme = t; prefs.theme = t; tellAndroidTheTheme() }

    /** Android draws its launch screen before Leaf runs: tell it Leaf's own light or dark choice, so a start is never dark, then light. */
    fun tellAndroidTheTheme() {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val m = android.app.UiModeManager.MODE_NIGHT_AUTO.takeIf { prefs.theme == ThemeChoice.System } // for one app, "auto" means as the phone is
            ?: if (prefs.theme == ThemeChoice.Dark) android.app.UiModeManager.MODE_NIGHT_YES else android.app.UiModeManager.MODE_NIGHT_NO
        context.getSystemService(android.app.UiModeManager::class.java)?.setApplicationNightMode(m)
    }

    /** The tab bar's height in pixels without Android's own navigation area (it grows with the phone's text size); tab pages keep this free. */
    var tabBarPx by mutableIntStateOf(0)

    fun openSettings() { settingsFrom = screen; screen = Screen.Settings }

    /** The name Android gives the file, or the last part of its address. */
    private fun nameOf(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "PDF"

    /** The file to open once the person has decided about the unsaved changes of the one open now. */
    private var pendingOpen: Pair<Uri, Boolean>? = null

    /** Opens [uri] (from the file picker, "Open with", "Share" or the recent list). Asks first when the open file has unsaved changes. */
    fun open(uri: Uri, password: String? = null, fromRecents: Boolean = false, force: Boolean = false) {
        if (!force && password == null && file?.dirty == true) { pendingOpen = uri to fromRecents; askLeave = true; return }
        openJob?.cancel()
        problem = null
        val known = recents.firstOrNull { it.uri == uri.toString() }
        openJob = scope.launch {
            val name = known?.name ?: withContext(Dispatchers.IO) { nameOf(uri) }
            opening = name
            try {
                // Keep the right to open it again from the recent list, and to save over it (only files from the file picker allow this)
                val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { context.contentResolver.takePersistableUriPermission(uri, rw) }
                    .onFailure { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                val (doc, work) = withContext(Dispatchers.IO) {
                    val work = copyIn(uri)
                    try {
                        (if (password == null) Pdf.open(work) else Pdf.openProtected(work, password)) to work
                    } catch (t: Throwable) { work.delete(); throw t }
                }
                closeFile()
                val start = known?.page?.coerceIn(0, doc.view.pageCount - 1) ?: 0
                file = OpenFile(uri, name, doc, work, locked = password != null, start).also { it.refresh() }
                askPassword = null
                recents = prefs.remember(RecentFile(uri.toString(), name, System.currentTimeMillis(), start, doc.view.pageCount))
                screen = Screen.Reader
            } catch (e: PasswordNeeded) {
                askPassword = PasswordAsk(uri, name, e.wrong)
            } catch (e: IllegalArgumentException) {
                if (password != null && e.message == "That password is not right.") askPassword = PasswordAsk(uri, name, true)
                else problem = Problem("Could not open this file", "$name is not a PDF Leaf can read, or it is damaged. (${e.message ?: "no detail"})")
            } catch (e: SecurityException) {
                problem = Problem("Leaf can no longer open this file", "Android no longer lets Leaf read $name. Open it again with Open a PDF, or from the app it came from.", forget = if (fromRecents) uri.toString() else null)
            } catch (e: java.io.FileNotFoundException) {
                problem = Problem("Could not find this file", "$name may have been moved or deleted. Open it again with Open a PDF.", forget = if (fromRecents) uri.toString() else null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = Problem("Could not open this file", "$name is not a PDF Leaf can read, or it is damaged. (${e.message ?: "no detail"})")
            } finally {
                opening = null
            }
        }
    }

    fun cancelPassword() { askPassword = null }

    fun forget(uri: String) { recents = prefs.forget(uri); if (problem?.forget == uri) problem = null }

    /** The person chose Save or Don't save in the unsaved-changes question: carry on to Home, or to the file they were opening. */
    fun leave(save: Boolean) {
        askLeave = false
        val go = {
            val next = pendingOpen; pendingOpen = null
            if (next != null) open(next.first, fromRecents = next.second, force = true) else closeToHome(discard = true)
        }
        if (save && file?.locked != true) save(then = go) else if (save) save() else go()
    }

    fun stayOnFile() { askLeave = false; pendingOpen = null }

    /** Back to Home, remembering the page the person was on. With unsaved changes it asks first (see [askLeave]). */
    fun closeToHome(discard: Boolean = false) {
        val f = file
        if (f != null && f.dirty && !discard) { pendingOpen = null; askLeave = true; return }
        askLeave = false
        f?.let { recents = prefs.updatePage(it.uri.toString(), it.reader.currentPage) }
        closeFile()
        screen = Screen.Home
    }

    private fun closeFile() {
        val f = file ?: return
        file = null
        f.reader.dispose()
        scope.launch(Dispatchers.IO) { runCatching { f.doc.close() }; f.work.delete() }
    }

    /**
     * Runs one change to the open document off the main thread, one at a time, then redraws. [label] says what Leaf is doing ("Adding
     * the highlight"); a problem is shown in plain words and the document stays as it was.
     */
    fun edit(label: String, change: (PdfDocument) -> Unit, after: () -> Unit = {}) {
        val f = file ?: return
        if (busy != null) { toast = "Leaf is still ${busy!!.label.replaceFirstChar { it.lowercase() }}. Try again in a moment."; return }
        busy = Busy(label)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { change(f.doc) }
                after()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: SaveRefusedException) {
                saveRefused = SaveRefused("Android does not let Leaf change ${f.name} where it is (it may have come from another app, or from a folder Leaf cannot write to). Save a copy instead, and choose where it goes.")
            } catch (e: Exception) {
                problem = Problem("Could not finish that", e.message ?: "Something went wrong. The file is as it was before.")
            } finally {
                busy = null
                if (file === f) f.refresh()
            }
        }
    }

    fun undo() = edit("Undoing", { it.undo() })
    fun redo() = edit("Redoing", { it.redo() })

    /**
     * Writes the changes into the file the person opened. A file opened with a password, or one Android does not let Leaf change
     * (from another app's "Open with", or a read-only folder), cannot be saved over: [saveRefused] explains and offers Save a copy.
     */
    fun save(then: () -> Unit = {}) {
        val f = file ?: return
        if (f.locked) { saveRefused = SaveRefused("${f.name} was opened with a password. Leaf saves your changes as a new copy, without the password, and leaves the original as it is."); return }
        edit("Saving", { doc ->
            checkWritable(f) // before anything is written, so a refusal leaves everything as it was
            doc.save()
            f.unwritten = true
            writeBack(f)
            f.unwritten = false
        }, after = { toast = "Saved"; then() })
    }

    /** Throws [SaveRefusedException] when Android will not let Leaf write to the file (opening it for adding changes nothing). */
    private fun checkWritable(f: OpenFile) {
        try {
            if (f.uri.scheme == "file") { if (!File(f.uri.path!!).canWrite()) throw SaveRefusedException(); return }
            (context.contentResolver.openOutputStream(f.uri, "wa") ?: throw SaveRefusedException()).close()
        } catch (e: SaveRefusedException) { throw e } catch (e: Exception) { throw SaveRefusedException() }
    }

    /** Copies Leaf's saved copy over the file at the address it came from. */
    private fun writeBack(f: OpenFile) {
        try {
            if (f.uri.scheme == "file") { f.work.copyTo(File(f.uri.path!!), overwrite = true); return }
            val out = context.contentResolver.openOutputStream(f.uri, "wt") ?: throw SecurityException("no stream")
            out.use { o -> f.work.inputStream().use { it.copyTo(o, 1 shl 16) } }
        } catch (e: Exception) {
            if (e is java.io.IOException && e !is java.io.FileNotFoundException) throw IllegalStateException("Leaf could not finish writing ${f.name}: ${e.message}. Your changes are still open here; try Save a copy.")
            throw SaveRefusedException()
        }
    }

    /** Thrown inside [save] when Android does not let Leaf write over the file. */
    class SaveRefusedException : RuntimeException()

    /** Writes the open version, with its changes, to [target] (a new file the person chose with Android's "Save as" screen). */
    fun saveCopy(target: Uri) {
        val f = file ?: return
        saveRefused = null
        edit("Saving a copy", { doc ->
            val tmp = File(openDir, "copy-${System.nanoTime()}.pdf")
            try {
                doc.saveCopy(tmp)
                val out = context.contentResolver.openOutputStream(target, "wt") ?: throw java.io.FileNotFoundException()
                out.use { o -> tmp.inputStream().use { it.copyTo(o, 1 shl 16) } }
            } finally { tmp.delete() }
        }, after = { toast = "Saved a copy" })
    }

    /** Called when the app goes to the background: keeps the page for next time. */
    fun rememberPlace() { file?.let { f -> recents = prefs.updatePage(f.uri.toString(), f.reader.currentPage) } }

    /** Share the open file with another app (mail, messages, cloud...), through Android's share sheet. */
    fun shareIntent(): Intent? {
        val f = file ?: return null
        if (f.uri.scheme != "content") return null // a plain file address cannot be handed to another app on Android 7+
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, f.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share ${f.name}")
    }
}
