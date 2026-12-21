package leaf.pdf.jvm

import leaf.pdf.PrintOptions
import leaf.pdf.PrinterInfo
import java.io.File

/*
 * Phone stand-in for the Windows engine's printing (javax.print). On the phone, Leaf prints through Android's own print screen from the
 * app (PrintManager, see app-android's Printing.kt), so the engine lists no printers and does not print by itself.
 */
internal object PdfPrinting {
    fun printers(): List<PrinterInfo> = emptyList()
    fun print(source: File, o: PrintOptions, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): Unit =
        throw UnsupportedOperationException("On the phone, Leaf prints through Android's print screen: choose Print in the file's More menu.")
}
