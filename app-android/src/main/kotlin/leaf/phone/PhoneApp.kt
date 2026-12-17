package leaf.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.android.PasswordNeeded
import leaf.pdf.android.PdfiumAndroidView
import leaf.ui.theme.ThemeChoice

enum class Screen { Home, Reader, Settings }

/** A plain-words problem to show: what happened and what to do. */
class Problem(val title: String, val body: String, val forget: String? = null)

/** The file waiting for its password ([wrong] = the last one typed did not open it). */
class PasswordAsk(val uri: Uri, val name: String, val wrong: Boolean)

/** An open file: the reader's own state lives in [reader]. */
class OpenFile(val uri: Uri, val name: String, val view: PdfiumAndroidView, startPage: Int) {
    val reader = ReaderState(view, startPage)
}

/** Everything the phone app shows, outside the reader's scrolling and zoom. One per activity; survives turning the phone. */
class PhoneApp(private val context: Context, val prefs: Prefs = Prefs(context)) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var screen by mutableStateOf(Screen.Home)
    /** Where Settings goes back to. */
    var settingsFrom = Screen.Home
    var theme by mutableStateOf(prefs.theme)
    var recents by mutableStateOf(prefs.recents())
    var opening by mutableStateOf<String?>(null)
    var problem by mutableStateOf<Problem?>(null)
    var askPassword by mutableStateOf<PasswordAsk?>(null)
    var file by mutableStateOf<OpenFile?>(null)
    private var openJob: Job? = null

    fun chooseTheme(t: ThemeChoice) { theme = t; prefs.theme = t }

    fun openSettings() { settingsFrom = screen; screen = Screen.Settings }

    /** The name Android gives the file, or the last part of its address. */
    private fun nameOf(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "PDF"

    /** Opens [uri] (from the file picker, "Open with", "Share" or the recent list). */
    fun open(uri: Uri, password: String? = null, fromRecents: Boolean = false) {
        openJob?.cancel()
        problem = null
        val known = recents.firstOrNull { it.uri == uri.toString() }
        openJob = scope.launch {
            val name = known?.name ?: withContext(Dispatchers.IO) { nameOf(uri) }
            opening = name
            try {
                // Keep the right to open it again from the recent list (only files from the file picker allow this)
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val view = withContext(Dispatchers.IO) {
                    val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw java.io.FileNotFoundException()
                    PdfiumAndroidView.open(context, fd, password)
                }
                closeFile()
                val start = known?.page?.coerceIn(0, view.pageCount - 1) ?: 0
                file = OpenFile(uri, name, view, start)
                askPassword = null
                recents = prefs.remember(RecentFile(uri.toString(), name, System.currentTimeMillis(), start, view.pageCount))
                screen = Screen.Reader
            } catch (e: PasswordNeeded) {
                askPassword = PasswordAsk(uri, name, e.wrong)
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

    /** Back to Home, remembering the page the person was on. */
    fun closeToHome() {
        file?.let { f -> recents = prefs.updatePage(f.uri.toString(), f.reader.currentPage) }
        closeFile()
        screen = Screen.Home
    }

    private fun closeFile() {
        val f = file ?: return
        file = null
        f.reader.dispose()
        scope.launch(Dispatchers.IO) { f.view.close() }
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
