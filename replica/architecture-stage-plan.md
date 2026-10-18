# Architecture stage plan (for the next session; not the architecture itself)

Date: 2026-10-18. Nothing below is decided. This lists what must be verified before engines are chosen. Input: your picks from `feature-menu.md`.

## Rules for this stage
- For each candidate record: licence file URL and date checked, latest release and cadence, how it is called from the JVM, Windows behaviour on this laptop (HP 245 G10, 15.4 GB RAM, integrated Radeon, JDK 17), and Android reuse.
- Apache-2.0, BSD, MIT, MPL and LGPL are fine. **AGPL or commercial (MuPDF, Ghostscript, iText, PDFsam Basic code) and anything paid need your explicit approval recorded in `project.json` first.**
- Free tools and libraries first. Re-verify every route right before planning on it and record the date.
- Performance thresholds (startup, open large PDF, scroll frames, memory) are proposed here and agreed with you before anything is measured.

## What to verify, per need
| need | candidates | questions | flag |
| --- | --- | --- | --- |
| Render with smooth scroll (T3) | PDFium via `dev.nucleusframework:pdfium` (MIT, 2026-05-13), kpdfium, `limuyang2/pdf-viewer-kmp`, own JNI; PDFBox renderer; MuPDF | frames per second and memory on a 300-page file and a very large scan; tile cache; licence of the binding and of the prebuilt PDFium binaries | MuPDF is AGPL |
| Structure edits: pages, merge, split, forms, encrypt | Apache PDFBox 3.0.8 (Apache-2.0); qpdf (Apache-2.0) | memory use with temp-file mode; qpdf repair and linearise from the JVM | |
| **Edit text in place (T1, top risk)** | own content-stream rewrite on PDFBox; PDFium page-object edit API; MuPDF; commercial SDKs | can one word change without reflowing the rest, with subset fonts and non-Latin text (Cyrillic review)? **Throwaway spike first.** Fallback: whiteout plus a new text object | commercial SDKs cost money |
| Annotations | PDFBox `PDAnnotation`; PDFium annotation API | appearance streams that look the same in other viewers | |
| Forms | PDFBox AcroForm | XFA unsupported (accept); field creation effort | |
| Signatures | PDFBox + BouncyCastle (MIT); Windows certificate store | optional online timestamp server; long-term validation | |
| OCR | Tesseract via tess4j or CLI (Apache-2.0); OCRmyPDF (MPL-2.0, needs Python, Tesseract and Ghostscript) | speed per page, bundle size, language packs | Ghostscript is AGPL |
| Compression | own image downsampling with PDFBox; qpdf object streams; Ghostscript | ratio versus PDFgear on the same files; must work offline | Ghostscript AGPL |
| Convert to Word/Excel/PowerPoint (T6) | own text-and-layout export; LibreOffice headless (MPL, large); commercial | is a good free route possible, or exclude, or a clear "text only" mode | possibly paid |
| Office to PDF | LibreOffice headless as an optional external tool | detect if installed; do not bundle | |
| PDF/A | PDFBox validates only; conversion needs Ghostscript or own code | | AGPL |
| Redaction | PDFBox content-stream filtering plus image region clearing | re-extract text to prove it is gone | |
| Compare | own text diff plus a visual pixel diff | | |
| Scanner | Windows WIA through JNA | | |

## Android reuse (phone phase, after Windows works)
Gradle multi-module. `:pdf-core` holds plain Kotlin interfaces (Document, PageOps, Annotations, Forms, Sign, Ocr) and the models, kept Kotlin-Multiplatform-ready; implementations sit behind them. Desktop uses PDFBox and PDFium. Android would use PdfBox-Android (Apache-2.0, based on PDFBox 2.0.27; check feature parity with 3.0), the same PDFium binding, and a Tesseract Android build. UI modules `:ui-desktop` now, `:ui-android` later, sharing Compose Multiplatform components where it pays. The phone phase applies your Android rules (transparent status and navigation bars, `enableEdgeToEdge` with `SystemBarStyle.auto`, System/Light/Dark setting, light and dark screenshots).

## Spikes, in order (each a throwaway prototype in its own folder, only after you approve this stage)
1. Render and scroll a large PDF; measure on this laptop.
2. Change one word in a paragraph in place.
3. OCR speed on a scanned page.
4. Compression ratio versus PDFgear on the same files.

## From Claude Design exports to the Compose theme
1. You export from Claude Design as listed in `PROMPT-claude-design.md` (logo and icon SVGs, icon-size sheet, splash storyboard and timing table, token table for light and dark, type scale, component sheet, 14 mockups). Put them in `replica\design\`.
2. Map the role table (`bg`, `surface`, `border`, `border-input`, `text`, `text-muted`, `accent`, `on-accent`, `danger`, `success`) to `replica\design\tokens.json` (light) and `replica\design\tokens.dark.json` (same keys). Add type scale, spacing, radii, shadows, motion.
3. Run `python -I "$HOME\.claude\skills\replica-design\contrast.py" <file>` on each file (it checks one colour set per run). Every pair must pass WCAG AA (4.5:1 body, 3:1 large text and UI borders); send failures back to Claude Design rather than adjusting by eye.
4. The design stage generates the Compose `ColorScheme`/`Typography`/`Shapes` from those files. The brand is never invented in code.
5. The splash is rebuilt in Compose from the storyboard timings, with a static version when reduce-motion is on.
6. Fonts and icons: confirm the licence Claude Design states (Google Fonts open licences; Material Symbols or Lucide) before bundling.
