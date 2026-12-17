// PDFBox 3 file readers named by Leaf's engine, mapped onto what PdfBox-Android can open (spike only).
package com.tom_roush.pdfbox.io

import java.io.File

open class FileSource(val file: File)
class RandomAccessReadBufferedFile(file: File) : FileSource(file)
class RandomAccessReadMemoryMappedFile(file: File) : FileSource(file)
class RandomAccessReadBuffer(val bytes: ByteArray)
