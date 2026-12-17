package com.tom_roush.pdfbox.pdmodel.interactive.annotation

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName

/**
 * A text box note (FreeText). PDFBox 3 has this class; PdfBox-Android (PDFBox 2.0) does not, so Leaf supplies the parts its engine
 * uses, writing the same keys PDFBox 3 writes.
 */
class PDAnnotationFreeText : PDAnnotationMarkup {
    constructor() : super() { cosObject.setName(COSName.SUBTYPE, SUB_TYPE) }
    constructor(field: COSDictionary) : super(field)

    companion object {
        const val SUB_TYPE = "FreeText"
        const val IT_FREE_TEXT = "FreeText"
    }
}
