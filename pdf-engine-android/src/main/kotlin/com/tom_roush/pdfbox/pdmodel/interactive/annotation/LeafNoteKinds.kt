package com.tom_roush.pdfbox.pdmodel.interactive.annotation

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor

/*
 * Note kinds PDFBox 3 has as their own classes and PDFBox 2 (PdfBox-Android) reads as general ones. Leaf's engine names the
 * PDFBox 3 classes, so the phone supplies them here, writing the same keys PDFBox 3 writes. Notes read back from a file are
 * turned into these by leaf.pdf.jvm.typedNote (they share the file's dictionary, so changes land in the file).
 */

class PDAnnotationHighlight : PDAnnotationTextMarkup { constructor() : super(SUB_TYPE); constructor(d: COSDictionary) : super(d)
    companion object { const val SUB_TYPE = "Highlight" } }
class PDAnnotationUnderline : PDAnnotationTextMarkup { constructor() : super(SUB_TYPE); constructor(d: COSDictionary) : super(d)
    companion object { const val SUB_TYPE = "Underline" } }
class PDAnnotationStrikeout : PDAnnotationTextMarkup { constructor() : super(SUB_TYPE); constructor(d: COSDictionary) : super(d)
    companion object { const val SUB_TYPE = "StrikeOut" } }
class PDAnnotationSquare : PDAnnotationSquareCircle { constructor() : super(SUB_TYPE); constructor(d: COSDictionary) : super(d)
    companion object { const val SUB_TYPE = "Square" } }
class PDAnnotationCircle : PDAnnotationSquareCircle { constructor() : super(SUB_TYPE); constructor(d: COSDictionary) : super(d)
    companion object { const val SUB_TYPE = "Circle" } }

/** A freehand drawing; PDFBox 2's markup class already reads and writes the strokes (InkList). */
class PDAnnotationInk : PDAnnotationMarkup {
    constructor() : super() { cosObject.setName(COSName.SUBTYPE, SUB_TYPE) }
    constructor(d: COSDictionary) : super(d)
    companion object { const val SUB_TYPE = "Ink" }
}

@Suppress("unused") private fun keep(c: PDColor?) = c
