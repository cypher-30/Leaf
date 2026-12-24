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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.PdfDocument
import leaf.pdf.android.PasswordNeeded
import leaf.pdf.android.PdfiumAndroidView
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import leaf.ui.theme.ThemeChoice

enum class Screen { Home, Reader, Settings, Tools, Merge, Split, Organise, Compress, Protect, Ocr, Convert, Batch, Scan, Compare, Repair }

/** A plain-words problem to show: what happened and what to do. [forget]: a recent file to offer to remove; [repair]: a file to offer to repair. */
class Problem(val title: String, val body: String, val forget: String? = null, val repair: Uri? = null)

/** The file waiting for its password ([wrong] = the last one typed did not open it). */
class PasswordAsk(val uri: Uri, val name: String, val wrong: Boolean)

/**
 * An open file. Leaf edits a private copy ([work], in its own cache) through the shared engine ([doc]); Save writes that copy back over
 * the file at [uri]. [locked]: it was opened with a password, so only Save a copy works (the copy has no password), as on Windows.
 */
class OpenFile(val uri: Uri, val name: String, val doc: PdfDocument, val work: File, val locked: Boolean, startPage: Int,
    /** Unsaved work brought back when the file at [uri] had changed or could not be read: a separate copy that never writes over that file. */
    val separate: Boolean = false,
    /** The name of its safety copy ([PhoneRecovery]). */
    val id: String = System.nanoTime().toString()) {
    /** Save is not possible, only Save a copy. */
    val copyOnly get() = locked || separate || signed
    /** The file has a certificate signature: saving over it would break that, so it is never written over (F034). Looked up just after opening. */
    var signed by mutableStateOf(false)
    /** The person was told once that changes to a signed file go into a copy. */
    var signedTold = false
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
    @Volatile var unwritten = false
    /** For a [separate] copy or a [signed] file: the version last saved with Save a copy. */
    @Volatile var copiedRevision = -1
    /** The version the safety copy holds, or -1 when there is none. */
    @Volatile var keptRevision = -1
    @Volatile var closed = false
    /** The person was told once that no safety copy could be made. */
    var warned = false
    /** The fingerprint of the file as it is without the changes ([work] holds that until Save); worked out when first needed, and again after a save. */
    @Volatile var base: String? = if (separate) "" else null
    val unsaved get() = if (separate) doc.revision != copiedRevision else (doc.dirty || unwritten) && !(signed && doc.revision == copiedRevision)

    /** Another file is shown now: lets go of this one's page pictures; [wake] draws them again on the same page. */
    fun rest() = reader.dispose()
    fun wake() { val at = reader.currentPage; reader = ReaderState({ doc.view as PdfiumAndroidView }, at.coerceIn(0, maxOf(0, doc.view.pageCount - 1))) }

    /** Call after anything that changed the document: the reader drops its old pictures, the buttons update. */
    fun refresh() {
        if (doc.revision != revision) {
            val now = layoutKey()
            if (now != shape) {
                val at = reader.mostShown
                reader.dispose()
                reader = ReaderState({ doc.view as PdfiumAndroidView }, at.coerceIn(0, maxOf(0, doc.view.pageCount - 1)))
                shape = now
            } else reader.changed()
        }
        revision = doc.revision; dirty = unsaved; canUndo = doc.canUndo; canRedo = doc.canRedo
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
    var repairState: RepairState? = null
    /** Where a tool goes back to (Home, the Tools list or the reader). */
    private var toolFrom = Screen.Home

    /** Opens a tool screen; Back returns to the screen it was opened from. */
    /** A PDF chosen in Organise to add pages from (its picker, or a test); Organise copies it and asks which pages and where. */
    var organiseAdd by mutableStateOf<Uri?>(null)
    /** Set before [organiseAdd] when the chosen PDF's pages replace these pages (zero-based) instead of being added (F038). */
    var organiseReplacing by mutableStateOf<List<Int>?>(null)

    /** A comic book, text or web page file chosen in Convert (its picker, or a test). */
    var convertFrom by mutableStateOf<Uri?>(null)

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
    /** The file being shown. */
    var file by mutableStateOf<OpenFile?>(null)
    /** The other open files, last shown first (F004). They keep their changes and their page. */
    var parked by mutableStateOf<List<OpenFile>>(emptyList()); private set
    var busy by mutableStateOf<Busy?>(null)
    var saveRefused by mutableStateOf<SaveRefused?>(null)
    /** Set when the person asked to leave a file with unsaved changes: asks Save, Don't save or Cancel. */
    var askLeave by mutableStateOf(false)
    /** A short message after an action, such as "Saved". */
    var toast by mutableStateOf<String?>(null)
    private var openJob: Job? = null
    /** What the person searched for on the Tools tab ([FileThing.label]), started once the file they choose is open. */
    var wanted by mutableStateOf<String?>(null)
    /** Everything the reader can start right now, by name; set while a file is shown. */
    var readerActions: (() -> List<MenuItem>)? = null

    /** How pages are laid out in the reader (F002), for every file. */
    var pageLayout by mutableStateOf(prefs.pageLayout); private set
    var coverAlone by mutableStateOf(prefs.coverAlone); private set
    fun choosePages(l: leaf.pdf.PageLayout, cover: Boolean = coverAlone) { pageLayout = l; coverAlone = cover; prefs.pageLayout = l; prefs.coverAlone = cover }
    /** Pages light on dark while reading (F006), for every file. */
    var darkPages by mutableStateOf(prefs.darkPages); private set
    fun chooseDarkPages(on: Boolean) { darkPages = on; prefs.darkPages = on }
    /** Only the pages: Leaf's bars and Android's are hidden until the page is tapped. */
    var fullScreen by mutableStateOf(false)

    /** What Read words in an area found in the file being shown. */
    var words: WordsState? = null
    /** Words picked by pressing and holding, and the page menu, in the file being shown. */
    var hold: HoldState? = null
    /** The picture or text box being moved in the file being shown. */
    var move: MoveState? = null

    /** Opens [uri] and then starts [thing] in it. */
    fun openFor(thing: String, uri: Uri) { open(uri); wanted = thing }

    /** Leaf's private copies of open files. */
    private val openDir get() = File(context.cacheDir, "open").apply { mkdirs() }

    private val recovery = PhoneRecovery(File(context.filesDir, RECOVERY_DIR))
    /** Unsaved work left from last time, offered on Home. */
    var unsaved by mutableStateOf<List<Unsaved>>(emptyList()); private set
    /** Keeps lines just drawn that are not a note yet; set by the reader, called when Leaf goes to the background. */
    var finishDrawing: (() -> Unit)? = null
    private val looked: Job

    init {
        looked = scope.launch { unsaved = withContext(PhoneRecovery.inOrder) { runCatching { recovery.find() }.getOrDefault(emptyList()) } }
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

    /**
     * Puts the file being shown aside, still open, once Leaf has finished what it is doing to it.
     */
    private suspend fun park() {
        val idle = suspend { androidx.compose.runtime.snapshotFlow { busy }.first { it == null } }
        idle(); finishDrawing?.invoke(); idle() // lines just drawn belong to this file
        val f = file ?: return
        // a question about this file must never be answered for the next one
        askLeave = false
        if (saveRefused != null) { saveRefused = null; toast = "${f.name} is not saved yet. It is still open, with its changes." }
        recents = prefs.updatePage(f.uri.toString(), f.reader.currentPage)
        safeguard(f, place = true)
        file = null
        f.rest()
        parked = listOf(f) + parked
    }

    /** After one more file was opened: when too many are open, closes the one not looked at for longest that has no unsaved changes. */
    private fun keepWithinLimit() { while (parked.size >= MAX_OPEN) closeQuietly(parked.lastOrNull { !it.dirty } ?: break) }

    /** Shows [f], one of the [parked] files. */
    fun show(f: OpenFile) {
        openJob?.cancel()
        problem = null
        openJob = scope.launch { bringUp(f) }
    }

    private suspend fun bringUp(f: OpenFile) {
        if (f.closed || f === file) return
        park()
        parked = parked - f
        f.wake(); f.refresh()
        file = f
        screen = Screen.Reader
        tellSigned(f)
    }

    /** Closes an open file from the list; with unsaved changes it is shown first and Leaf asks. */
    fun close(f: OpenFile) {
        if (f === file) { closeToHome(); return }
        if (!f.dirty) { closeQuietly(f); return }
        openJob?.cancel()
        openJob = scope.launch { bringUp(f); if (file === f) askLeave = true }
    }

    private fun closeQuietly(f: OpenFile) { parked = parked - f; letGo(f) }

    /** The open file from [uri] that must not be opened again beside itself: it has changes, or it needed a password. */
    private fun openFrom(uri: Uri) = (listOfNotNull(file) + parked).firstOrNull { it.uri == uri && !it.separate && (it.dirty || it.locked) }

    /** Closes the unchanged open files from [uri], which has just been read again (another app may have changed it). Gives the page they were on. */
    private fun closeOlder(uri: Uri): Int? {
        val old = parked.filter { it.uri == uri && !it.dirty && !it.separate }
        old.forEach { closeQuietly(it) }
        return old.firstOrNull()?.reader?.currentPage
    }

    /** Opens [uri] (from the file picker, "Open with", "Share" or the recent list). The file open now stays open beside it. */
    fun open(uri: Uri, password: String? = null, fromRecents: Boolean = false) {
        openJob?.cancel()
        val again = openFrom(uri)
        if (again != null && password == null) { // it is open already, perhaps with changes: do not open it twice
            problem = null
            if (again === file) screen = Screen.Reader else { wanted = null; show(again) }
            return
        }
        problem = null
        if (password == null) wanted = null // after a password the same wish still stands
        val known = recents.firstOrNull { it.uri == uri.toString() }
        openJob = scope.launch {
            val name = known?.name ?: withContext(Dispatchers.IO) { nameOf(uri) }
            opening = name
            var made: Pair<PdfDocument, File>? = null // read, but not shown yet
            try {
                // Keep the right to open it again from the recent list, and to save over it (only files from the file picker allow this)
                val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { context.contentResolver.takePersistableUriPermission(uri, rw) }
                    .onFailure { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                val (doc, work) = withContext(Dispatchers.IO) {
                    val work = copyIn(uri)
                    try {
                        (if (password == null) Pdf.open(work) else Pdf.openProtected(work, password)).let { it to work }.also { made = it }
                    } catch (t: Throwable) { work.delete(); throw t }
                }
                park()
                val start = (closeOlder(uri) ?: known?.page)?.coerceIn(0, doc.view.pageCount - 1) ?: 0
                file = OpenFile(uri, name, doc, work, locked = password != null, start).also { it.refresh(); lookForSignature(it) }
                made = null
                keepWithinLimit()
                askPassword = null
                recents = prefs.remember(RecentFile(uri.toString(), name, System.currentTimeMillis(), start, doc.view.pageCount))
                screen = Screen.Reader
            } catch (e: PasswordNeeded) {
                askPassword = PasswordAsk(uri, name, e.wrong)
            } catch (e: IllegalArgumentException) {
                if (password != null && e.message == "That password is not right.") askPassword = PasswordAsk(uri, name, true)
                else problem = cannotRead(uri, name, e)
            } catch (e: SecurityException) {
                problem = Problem("Leaf can no longer open this file", "Android no longer lets Leaf read $name. Open it again with Open a PDF, or from the app it came from.", forget = if (fromRecents) uri.toString() else null)
            } catch (e: java.io.FileNotFoundException) {
                problem = Problem("Could not find this file", "$name may have been moved or deleted. Open it again with Open a PDF.", forget = if (fromRecents) uri.toString() else null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = cannotRead(uri, name, e)
            } finally {
                made?.let { (d, w) -> forgetRead(d, w) }
                opening = null
            }
        }
    }

    /** A file that will not open: damaged, or no PDF at all. One that says it is a PDF can be tried in Repair (F060). */
    private fun cannotRead(uri: Uri, name: String, e: Exception) =
        Problem("Could not open this file", "$name is not a PDF Leaf can read, or it is damaged. (${e.message ?: "no detail"})", repair = uri.takeIf { name.endsWith(".pdf", ignoreCase = true) })

    /** Opens Repair with the file at [uri] already chosen. */
    fun tryRepair(uri: Uri) {
        problem = null
        val r = repairState ?: RepairState(this).also { repairState = it }
        r.choose(uri); openTool(Screen.Repair)
    }

    /** Finds out in the background whether [f] is signed: opening does not wait for it, and [save] looks again itself. */
    private fun lookForSignature(f: OpenFile) {
        if (f.locked || f.separate) return // never written over anyway
        scope.launch {
            if (withContext(Dispatchers.IO) { runCatching { PdfBoxTools.hasSignatures(f.work) }.getOrDefault(false) }) { f.signed = true; f.refresh(); tellSigned(f) }
        }
    }

    /** Once per file, after the first change to a signed one: where the changes go. */
    private fun tellSigned(f: OpenFile) {
        if (file !== f || !f.signed || !f.dirty || f.signedTold) return
        f.signedTold = true
        toast = "This file is signed, so Leaf leaves it as it is. Keep your changes with Save a copy."
    }

    fun cancelPassword() { askPassword = null; wanted = null }

    fun forget(uri: String) { recents = prefs.forget(uri); if (problem?.forget == uri) problem = null }

    /** The person chose Save or Don't save in the unsaved-changes question: carry on to Home. */
    fun leave(save: Boolean) {
        askLeave = false
        val go = { closeToHome(discard = true) }
        if (save && file?.copyOnly != true) save(then = go) else if (save) save() else go()
    }

    fun stayOnFile() { askLeave = false }

    /** Back to Home, remembering the page the person was on. With unsaved changes it asks first (see [askLeave]). */
    fun closeToHome(discard: Boolean = false) {
        val f = file
        if (f != null && f.dirty && !discard) { askLeave = true; return }
        askLeave = false
        f?.let { recents = prefs.updatePage(it.uri.toString(), it.reader.currentPage) }
        closeFile()
        screen = Screen.Home
    }

    private fun closeFile() {
        val f = file ?: return
        file = null
        letGo(f)
    }

    /** A document that was read but never shown, because the person went on to something else. */
    private fun forgetRead(doc: PdfDocument, work: File) { scope.launch(Dispatchers.IO) { runCatching { doc.close() }; work.delete() } }

    private fun letGo(f: OpenFile) {
        f.closed = true
        scope.launch(PhoneRecovery.inOrder) { recovery.drop(f.id) } // saved, or thrown away on purpose
        f.reader.dispose()
        scope.launch(Dispatchers.IO) { runCatching { f.doc.close() }; f.work.delete() }
    }

    /**
     * Runs one change to the open document off the main thread, one at a time, then redraws. [label] says what Leaf is doing ("Adding
     * the highlight"); a problem is shown in plain words and the document stays as it was.
     */
    fun edit(label: String, change: (PdfDocument) -> Unit, after: () -> Unit = {}) { editIn(file ?: return, label, change, after) }

    private fun editIn(f: OpenFile, label: String, change: (PdfDocument) -> Unit, after: () -> Unit) {
        if (busy != null) { toast = "Leaf is still ${busy!!.label.replaceFirstChar { it.lowercase() }}. Try again in a moment."; return }
        busy = Busy(label)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { change(f.doc) }
                after()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: SignedFileException) {
                f.signed = true
                saveRefused = signedRefusal(f)
            } catch (e: SaveRefusedException) {
                saveRefused = SaveRefused("Android does not let Leaf change ${f.name} where it is (it may have come from another app, or from a folder Leaf cannot write to). Save a copy instead, and choose where it goes.")
            } catch (e: Exception) {
                problem = Problem("Could not finish that", e.message ?: "Something went wrong. The file is as it was before.")
            } finally {
                busy = null
                if (!f.closed) { f.refresh(); safeguard(f); tellSigned(f) }
            }
        }
    }

    // ---- Safety copies of unsaved work (F078) ----

    /**
     * Keeps a safety copy of [f] when it has changes that are not saved, and drops it when it has none. A file opened with a password gets
     * none, as on Windows: its contents are never left on the phone without the password. [place]: also note the page the person is on.
     */
    private fun safeguard(f: OpenFile, place: Boolean = false) {
        if (f.locked) return
        val page = f.reader.currentPage
        scope.launch(PhoneRecovery.inOrder) {
            try { keepNow(f, page, place) } catch (e: Exception) {
                if (!f.closed) withContext(Dispatchers.Main) { if (!f.warned) { f.warned = true; toast = "Leaf could not keep a safety copy of your changes. The phone may be full. Save soon." } }
            }
        }
    }

    private fun keepNow(f: OpenFile, page: Int, place: Boolean) = synchronized(f) {
        if (f.locked || f.closed) return
        if (!f.unsaved) { if (f.keptRevision != -1) { recovery.drop(f.id); f.keptRevision = -1 }; return }
        val now = f.doc.revision
        if (now == f.keptRevision && !place) return
        val base = f.base ?: PhoneRecovery.fingerprint(f.work).also { f.base = it }
        recovery.keep(f.id, f.uri.toString(), f.name, page, base, f.doc.takeIf { now != f.keptRevision })
        f.keptRevision = now
    }

    /** Leaf is going to the background, where Android may close it without a word: keep everything that is not saved, and the page. */
    fun goingAway() {
        if (busy == null) finishDrawing?.invoke()
        rememberPlace()
        file?.let { safeguard(it, place = true) }
    }

    /** Android closed Leaf in the background and the person came back: carry on with the file [id] they were changing. */
    fun carryOn(id: String) {
        scope.launch {
            looked.join()
            val u = unsaved.firstOrNull { it.id == id && !it.tried } ?: return@launch
            if (file != null || opening != null) return@launch // they already opened something else: it is offered on Home
            withContext(PhoneRecovery.inOrder) { runCatching { recovery.markTried(u) } } // if this very file makes Leaf stop, the next start does not open it again by itself
            bringBack(u)
        }
    }

    /**
     * Opens the kept copy [u] with its changes. When the file it came from is as it was, Save writes into it and Undo goes back to it. When
     * that file has changed since, or Android no longer lets Leaf read it, the copy opens on its own and nothing is written over.
     */
    fun bringBack(u: Unsaved) {
        openJob?.cancel()
        problem = null
        openJob = scope.launch {
            opening = u.name
            var made: OpenFile? = null // read, but not shown yet
            try {
                val uri = Uri.parse(u.uri)
                val rival = openFrom(uri) != null // open already with other changes: two versions must not save over each other
                val f = withContext(Dispatchers.IO) {
                    var work = if (rival) null else runCatching { copyIn(uri) }.getOrNull()
                    val now = work?.let { PhoneRecovery.fingerprint(it) }
                    if (now != null && now == PhoneRecovery.fingerprint(u.copy)) { // Leaf was closed just after the save had finished
                        val w = work!!
                        val doc = try { Pdf.open(w) } catch (t: Throwable) { w.delete(); throw t }
                        return@withContext OpenFile(uri, u.name, doc, w, locked = false, u.page.coerceIn(0, doc.view.pageCount - 1), id = u.id).also { made = it }
                    }
                    if (now != u.base) { work?.delete(); work = null }
                    val doc = try { Pdf.openRecovered(work, u.copy, u.name) } catch (t: Throwable) { work?.delete(); throw t }
                    OpenFile(uri, u.name, doc, work ?: File(openDir, "none"), locked = false, u.page.coerceIn(0, doc.view.pageCount - 1), separate = work == null, id = u.id)
                        .also { it.keptRevision = doc.revision; it.base = if (work == null) "" else u.base; made = it }
                }
                park()
                if (!f.separate) closeOlder(uri)
                f.refresh()
                file = f
                made = null
                keepWithinLimit()
                lookForSignature(f)
                unsaved = unsaved.filter { it.id != u.id }
                if (!f.separate) recents = prefs.remember(RecentFile(u.uri, u.name, System.currentTimeMillis(), f.reader.currentPage, f.doc.view.pageCount))
                screen = Screen.Reader
                when {
                    f.separate -> problem = Problem("Your changes are back, in a separate copy", if (rival) "${u.name} is also open with other changes, so Leaf keeps these apart. Use Save a copy to keep this version." else "${u.name} has changed since, or Android no longer lets Leaf open it, so Leaf will not write over it. Use Save a copy to keep this version.")
                    f.dirty -> toast = "Your changes are back. Press Save to keep them."
                    else -> { toast = "These changes were already saved."; withContext(PhoneRecovery.inOrder) { recovery.drop(u.id) } }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                problem = Problem("Could not get ${u.name} back", "Leaf could not open its safety copy. The copy is still here, so you can try again. (${e.message ?: "no detail"})")
            } finally { made?.let { forgetRead(it.doc, it.work) }; opening = null }
        }
    }

    /** The person does not want the changes kept in [u]. */
    fun throwAway(u: Unsaved) {
        unsaved = unsaved.filter { it.id != u.id }
        scope.launch(PhoneRecovery.inOrder) { recovery.drop(u.id) }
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
        if (f.separate) { saveRefused = SaveRefused("This is a separate copy of ${f.name} with the changes Leaf brought back. Choose where to save it; the file it came from is left as it is."); return }
        if (f.signed) { saveRefused = signedRefusal(f); return }
        val page = f.reader.currentPage
        edit("Saving", { doc ->
            if (PdfBoxTools.hasSignatures(f.work)) throw SignedFileException() // Save was quicker than the look after opening
            checkWritable(f) // before anything is written, so a refusal leaves everything as it was
            runCatching { keepNow(f, page, place = false) } // if Leaf is stopped halfway through writing the file, the safety copy is still whole
            doc.save()
            f.unwritten = true
            writeBack(f)
            f.unwritten = false
            f.base = null // the file is now the saved version
        }, after = { toast = "Saved"; then() })
    }

    private fun signedRefusal(f: OpenFile) = SaveRefused("${f.name} has a certificate signature, and saving over it would break that. Leaf saves your changes as a new copy, which is not signed, and leaves the signed file as it is.")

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
    /** Thrown inside [save] when the file is signed. */
    private class SignedFileException : RuntimeException()

    /** The file Android's "Save as" screen was opened for: another file may have been opened into Leaf before the person answered it. */
    var copyFor: OpenFile? = null

    /** Writes the open version, with its changes, to [target] (a new file the person chose with Android's "Save as" screen). */
    fun saveCopy(target: Uri) {
        val f = copyFor ?: file ?: return
        copyFor = null
        if (f.closed) { toast = "${f.name} was closed, so no copy was saved."; return } // never another file under this one's name
        saveRefused = null
        editIn(f, "Saving a copy", { doc ->
            val tmp = File(openDir, "copy-${System.nanoTime()}.pdf")
            try {
                doc.saveCopy(tmp)
                val out = context.contentResolver.openOutputStream(target, "wt") ?: throw java.io.FileNotFoundException()
                out.use { o -> tmp.inputStream().use { it.copyTo(o, 1 shl 16) } }
            } finally { tmp.delete() }
        }, after = { f.copiedRevision = f.doc.revision; toast = "Saved a copy" })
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

    companion object { internal const val RECOVERY_DIR = "recovery"; const val MAX_OPEN = 8 }
}
