package leaf.phone

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Print on the phone (approved substitute for Windows' printer list): the open version, with its unsaved changes, is handed to Android's
 * own print screen ([only]: just that page), which chooses the printer (or Save as PDF), pages, copies, paper and colour. Leaf sends nothing anywhere itself.
 */
fun printOpenFile(context: Context, app: PhoneApp, file: OpenFile, only: Int? = null) {
    val pm = context.getSystemService(PrintManager::class.java) ?: run { app.toast = "This phone has no printing service."; return }
    app.scope.launch {
        val copy = File(app.files.runFolder(), "print.pdf")
        val ok = withContext(Dispatchers.IO) { runCatching { if (only == null) file.doc.saveCopy(copy) else file.doc.extractPages(listOf(only), copy) }.isSuccess }
        if (!ok) { app.problem = Problem("Could not print", "Leaf could not get ${file.name} ready to print."); return@launch }
        val pages = if (only == null) file.reader.pageCount else 1
        pm.print(file.name, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
                if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
                callback.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), old != new)
            }
            override fun onWrite(range: Array<out PageRange>, out: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
                try {
                    java.io.FileOutputStream(out.fileDescriptor).let { o -> copy.inputStream().use { it.copyTo(o, 1 shl 16) }; o.flush() }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { callback.onWriteFailed("Leaf could not send the pages to the printer.") }
            }
            override fun onFinish() { copy.parentFile?.deleteRecursively() }
        }, null)
    }
}
