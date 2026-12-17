// A thin layer giving PdfBox-Android (PDFBox 2.0 API) the PDFBox 3 calls Leaf's engine uses to open files, so the engine
// sources can be shared between Windows and the phone. Spike only: measures what is left once this exists.
package com.tom_roush.pdfbox

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.io.FileSource
import com.tom_roush.pdfbox.io.RandomAccessReadBuffer
import java.io.File

object Loader {
    fun loadPDF(file: File): PDDocument = PDDocument.load(file)
    fun loadPDF(file: File, password: String): PDDocument = PDDocument.load(file, password)
    fun loadPDF(bytes: ByteArray): PDDocument = PDDocument.load(bytes)
    fun loadPDF(bytes: ByteArray, password: String): PDDocument = PDDocument.load(bytes, password)
    fun loadPDF(source: FileSource): PDDocument = PDDocument.load(source.file)
    fun loadPDF(source: FileSource, password: String): PDDocument = PDDocument.load(source.file, password)
    fun loadPDF(source: RandomAccessReadBuffer): PDDocument = PDDocument.load(source.bytes)
}
