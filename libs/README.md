Place `pdfium-jvm-157.0.8100.0.jar` here (Maven Central: dev.nucleusframework:pdfium-jvm:157.0.8100.0, MIT; it bundles PDFium, BSD-3 / Apache-2.0).
It is git-ignored because it is 22 MB. The build fails with a clear missing-file error if it is absent.

## Helper programs (`libs/resources/common/tools`, git-ignored, about 100 MB)
Leaf runs these as separate programs (never linked into its code) and the packaged app carries them in its resources folder. All free; the AGPL ones are used only as stand-alone executables and their licence files must stay beside them.
| Folder | What | Source (fetch and unpack here) | Licence |
|---|---|---|---|
| `qpdf/bin` | qpdf 12.4.2 (fast web view) | https://github.com/qpdf/qpdf/releases/download/v12.4.2/qpdf-12.4.2-msvc64.zip: keep `bin` (and `share/doc` licence) | Apache-2.0 |
| `gs` | Ghostscript 10.08.0 (PDF/A) | https://github.com/ArtifexSoftware/ghostpdl-downloads/releases/download/gs10080/gs10080w64.exe run `/S /D=<folder>`, keep `bin`, `lib`, `Resource`, `iccprofiles`, `COPYING` | AGPL-3.0 |
| `xps` | ghostxps 10.08.0 (XPS to PDF) | https://github.com/ArtifexSoftware/ghostpdl-downloads/releases/download/gs10080/ghostxps-10.08.0-win64.zip | AGPL-3.0 |
| `hunspell` | hunspell.exe 1.7.0 + `dict/` (en_US, en_GB, es_ES, fr from LibreOffice's dictionary extensions, with their licence texts) | winget `FSFhu.Hunspell` (portable zip) | MPL/LGPL/GPL, dictionaries per their README |
| `djvu` | ddjvu.exe and its DLLs from DjVuLibre 3.5.29 (DjVu to PDF), no Qt or viewer | winget `DjVuLibre.DjView`, run the setup with `/S /D=<folder>` | GPL-2.0 |
LibreOffice (Office files) and Calibre (e-books) are used when the user has them installed; Leaf does not bundle them.
