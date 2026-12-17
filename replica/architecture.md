# Architecture: Leaf (personal PDF editor replacing PDFgear 2.1.12 and PDFsam Enhanced 7)

Status: **approved by the user 2026-10-19 (thresholds, spikes, LibreOffice as an optional tool, limited PDF/A). Spikes run the same day; results in `spikes.md` and summarised in section 6.** No app code yet.
Target: Windows 11 desktop, Kotlin + Compose Multiplatform for Desktop. Android phone app later (see section 5).
Device: HP 245 G10, 15.4 GB RAM, Radeon integrated GPU, JDK 17 (Microsoft build 17.0.20.1).
Scope: 81 selected features in `features.csv`. Design: `replica/design/` (Claude Design project, 41 screens, tokens pass WCAG AA).

## 1. Stack

| layer | choice | why |
| --- | --- | --- |
| Language / UI | Kotlin, Compose Multiplatform for Desktop (`org.jetbrains.compose` 1.12.2, released 2026-10-15) | You chose it; the same Compose UI code can later serve Android. |
| Build | Gradle Kotlin DSL with `libs.versions.toml`, run from IntelliJ IDEA 2025.1 | The IDE bundles Gradle and Kotlin; nothing extra to install. |
| JDK | 17 for now. The PDFium binding needs Kotlin 2.3.20+ and Gradle 8.10+; **Pinned 2026-10-19:** Kotlin 2.3.20, Compose 1.12.2, Gradle 9.7.1, JDK 17 (**moved 2026-12-17 to Kotlin 2.4.20 and Gradle 9.9.1** for the shared phone build; all tests pass) (builds and renders; see `replica/design/components.md`). | JDK 17 is installed; PDFBox 3 needs Java 8, Tess4J 5.20 targets Java 17. |
| State | ViewModel-style classes with `StateFlow`, one undo/redo stack per open document | Undo everywhere (F076) and change counts for Save (F077) fall out of one command history. |
| Local data | Settings and recent files in a JSON file under `%APPDATA%\Leaf`; recovery copies in `%LOCALAPPDATA%\Leaf\recovery` | No database needed: no accounts, nothing online (F082). |
| Network | **None.** The only optional online step is the certificate-signature timestamp (F034), off by default and labelled in the UI. | Offline rule; matches the design copy. |
| Background work | Kotlin coroutines on a bounded worker pool; batch queue with cancel | Batch screen needs progress, cancel and "keep working" (F068). |
| Tests | JUnit 5, Compose UI tests, golden-PDF fixtures, a benchmark harness for the performance thresholds | See section 7. |

## 2. PDF engines (costed, licence-checked)

Dates are when I checked. All "approved" cells are **proposed**, because every row is free and permissive. Nothing AGPL, GPL, commercial or paid is used.

| need | engine | licence | latest seen | how it is called | approved |
| --- | --- | --- | --- | --- | --- |
| Page structure, merge, split, forms, annotations, encryption, signatures, metadata, bookmarks | **Apache PDFBox** 3.0.8 (needs Java 8) | Apache-2.0 | 3.0.8; 2.0.37 on the old line (apache.org, 2026-10-19) | JVM library | proposed |
| Fast rendering, page thumbnails, text extraction and search | **PDFium** through `dev.nucleusframework:pdfium` (Compose Multiplatform binding built on bblanchon's PDFium binaries) | binding MIT; PDFium itself BSD-3 / Apache-2.0 (from my knowledge; confirm the NOTICE file shipped in the jar) | binding 157.0.8100.0 (Maven Central, 2026-10-19); bblanchon builds `chromium/8100`, published 2026-10-12; `pdfium-win-x64` exists | JVM library with natives | proposed |
| Repair, linearise, object-stream compression | **qpdf** | Apache-2.0 (older versions Artistic 2.0) | 12.4.2, 2026-09-27; Windows zips `qpdf-12.4.2-msvc64.zip` | bundled command-line tool, run as a child process | proposed |
| OCR | **Tesseract** through **Tess4J** | Tess4J Apache-2.0; Tesseract Apache-2.0 | Tess4J 5.20.0 (2026-07-27): Tesseract 5.5.3, Java 17, 64-bit Windows only; needs the Microsoft Visual C++ 14 redistributable | JVM library with natives | proposed |
| Office / HTML to PDF (F056) | **LibreOffice** headless as an optional external tool | MPL-2.0 (from my knowledge) | not checked | Leaf asks before using it; found on the PC, never bundled (the design says this too) | proposed |
| Scanner (F057) | Windows WIA through JNA | JNA is Apache-2.0 / LGPL-2.1 (dual) | not checked | JVM library | proposed, check in the scan spike |
| Certificate signing (F034) | PDFBox + **BouncyCastle** + Windows certificate store through the JDK | BouncyCastle MIT-style | not checked | JVM | proposed |
| Compare, redaction, compress, convert to images, PDF/A conversion | Leaf's own code on top of PDFBox / PDFium | yours | n/a | n/a | n/a |

**Not used, and why:** MuPDF, Ghostscript and iText (AGPL or commercial: need your approval first); OCRmyPDF (needs Ghostscript); commercial SDKs for text editing. **PDF/A:** PDFBox validates but does not convert, and the free converter (Ghostscript) is AGPL, so F058 will be Leaf's own conversion for the simple cases and says plainly when a file can't be converted. This is a quality risk, listed in section 4.

**Word/Excel/PowerPoint export (F055):** excluded, and the updated design agrees ("out of scope").

## 3. Data sources

None. The core app needs no online data. `project.json` `data.sources` stays empty.

## 4. Risky parts, most dangerous first

1. **Editing text in place (F019, theme T1, the reason PDFgear got complaints).** What I found:
   - Word-level replacement in the raw content stream is fragile. PDFBox's own maintainers removed their replace-text example because words are split across `TJ` arrays with kerning, subset fonts re-encode glyphs so the visible letters are not in the file, and ligatures are single codes (PDFBox 2.0 migration guide).
   - PDFium can create text objects with standard fonts (`FPDFPageObj_NewTextObj`, `FPDFText_SetText`, then `FPDFPage_GenerateContent`). It does not by itself keep subset-font glyphs or reflow.
   - **Approach (spike 2: partly proven, see `spikes.md`):** edit at the level of a text *run/line*. Read the run's font, size, colour and position. If the font is embedded with the needed glyphs, re-encode the new text with it. Otherwise cover the old run and write the new text with the closest installed font, and **show the banner the design already has** ("The font X is not on this PC…"). Never reflow the whole page silently. This is the honest fallback and matches screen 33.
   - **Spike result:** the same-font path works and looks right (Latin and Cyrillic, subset font). The first fallback was visibly wrong (a longer word overlapped the next word), so the fallback must redraw the whole line. Real-world PDFs are untested.
   - Success criterion for the spike: change one word in the middle of a paragraph in 10 sample files (Latin, Cyrillic, subset fonts, TJ-kerned text) with no other text on the page moving.
2. **Smooth scrolling on this laptop (F001, theme T3).** Measured: text pages render in about 10 ms (fine), but a 300 dpi scan page takes about 197 ms, so scrolling scans needs a low-resolution first pass, a bitmap cache and look-ahead. Four PDFium document handles decoding the big scan at once crashed the JVM inside `pdfium.dll`, so use one PDFium thread until that is understood. The nucleus binding is read-only and loads the whole file into a `ByteArray` (2 GB hard limit): write Leaf's own thin file-based wrapper over the same PDFium DLL for big files. The binding does bundle the Windows x64 DLLs.
3. **True redaction (F065).** The text must be removed from the file, not covered. Proof step: after redacting, re-extract text and search the raw bytes for the removed words.
4. **PDF/A, high-fidelity layout conversion, form-field creation:** large effort or limited quality without paid engines. Each gets a plain "can't do this file" message instead of a bad result.
5. **Native libraries on Windows:** PDFium and Tesseract ship DLLs. The Visual C++ runtime is needed for Tess4J (said so in its README). The installer must include or check it.
6. **Licence hygiene:** keep a `THIRD-PARTY-NOTICES` file generated from the Gradle dependency list. Fonts: Atkinson Hyperlegible (SIL OFL 1.1); icons: Material Symbols Rounded (Apache-2.0).
7. **Memory with very large files:** PDFBox with temp-file memory mode (`MemoryUsageSetting`), PDFium opened by file path (memory-mapped), never load a whole 1 GB file into a byte array.

## 5. Modules (Android-ready)

```
:pdf-core        plain Kotlin: Document, PageOps, Annotations, Forms, Signing, Ocr, Convert, Redact interfaces + models + the undo/command history. No UI, no engine types leak out.
:pdf-engine-jvm  implementations: PDFBox + PDFium + qpdf + Tess4J (desktop)
:ui-core         Compose Multiplatform: design tokens, theme (generated from replica/design/tokens*.json), components from the Components sheet
:app-desktop     windows, tabs, tasks (Read, Edit text, Add notes, Fill and sign, Organise, Merge, Split, Convert, Compress, Protect, Scan to text, ...), settings, batch queue, installer config
:app-android     later (phone phase): PdfBox-Android (Apache-2.0, based on PDFBox 2.0.27, so check parity), the same PDFium binding, Tesseract4Android
```

Rule: only `:pdf-engine-*` imports an engine. The UI works on `:pdf-core` types, so the Android phase swaps engines, not screens.

The phone phase will apply your Android rules: transparent status and navigation bars, `enableEdgeToEdge` with `SystemBarStyle.auto` driven by the app's own theme choice, a System/Light/Dark setting, and light and dark screenshots before calling it done.

## 6. Spikes (throwaway, in `spikes/`, not part of the app) and proposed performance thresholds

**Thresholds are proposals. You must agree them before I measure anything** (`acceptance.performance_thresholds_agreed` stays false until then).

| measure | proposed threshold | on |
| --- | --- | --- |
| Cold start to the Home screen | under 2.5 s (the splash is 1.75 s, so the app is usable as it ends) | this laptop, installed build |
| Open a 300-page text PDF, first page visible | under 1 s | this laptop |
| Open an 840-page / 1 GB scan, first page visible | under 3 s, and the UI stays responsive while the rest loads (screen "Loading a large file") | this laptop |
| Scrolling | 60 frames/s typical, never a visible freeze over 100 ms, on the 300-page file | this laptop |
| Memory | under 600 MB with a 300-page file open; under 1.2 GB with the 1 GB scan | this laptop (15.4 GB) |
| Merge two 100-page files | under 5 s | this laptop |
| Compress a 50 MB scan to a "medium" preset | under 30 s; result must keep text selectable | this laptop |
| Scan to text | under 6 s per page at 300 dpi (Tesseract on CPU) | this laptop |
| Edit one word and save | under 1 s for the edit; no other text moves | spike 2 |

**Results (1 run each, synthetic files; details in `spikes.md`):** first page of a text PDF 1629 ms (cold library load; over 1 s); text page render 10 ms (pass); scan page render 197 ms (fail without caching); the 409 MB scan opens in 773 ms (pass) but occupies 411 MB of heap; OCR 4.8 s per page at 300 dpi (pass), 7.6 s on a dense page (over); compression 89% smaller on the test scan, about 14 s per 50 MB (pass).

Spikes in order: (1) render and scroll, (2) change one word in place, (3) OCR speed and quality, (4) compression ratio against PDFgear on the same files (you run PDFgear, I never touch the installed app).

## 7. Build order

1. **Vertical slice:** open a PDF, render and scroll it with thumbnails and the Contents panel, undo/redo, Save vs Save as a copy, light/dark theme from the tokens, splash. Features F001, F003, F006, F076, F077, F080 (theme only). Source: none.
2. **Spike results decide the next step** (text editing approach, OCR bundling).
3. **Must-haves by area** (Organise, Merge, Split, Annotate, Fill and sign, Edit text, Protect, Convert to images, Compress, Batch, Command palette, Recovery, Print, Settings).
4. **Should, then could:** OCR, certificate signing, form builder, compare, accessibility check, workflows, other file types.
5. **Confirmed improvements** from feedback: no paywall anywhere (hard rule), fast on old PCs, big files, Mix pages.
6. **Installer and update check** (button-only), `THIRD-PARTY-NOTICES`, then the diff stage against both original apps with your captures.

### Build status (2026-10-22)
Done as `partial` rows (see `HANDOFF.md` and `build-log.md`): vertical slice, Home, splash, Find, command palette, Settings, tabs, Merge, Split, Organise, Add notes, Fill in form, Sign, Compress, Scan to text, Convert, Protect, Redact, Batch, Print, crash recovery, right-click menus, page layouts and full screen, keyboard/focus/150% scale. Remaining in step 3: Edit text and objects (F019/F020) and the three audit rows F075, F079, F082. Steps 4 and 5 are mostly not started (compare, accessibility checker, workflows, other file types, form builder, certificate signing).

New modules and files since the last status: engine `Ocr.kt`, `Pictures.kt`, `Protect.kt`, `Redact.kt`, `Printing.kt` (Printing uses PDFBox `PDFPrintable` and `javax.print`); pdf-core types for each; app `Recovery.kt` (`RecoveryStore`, per-run lock folder, hard-linked safety copies), `ContextMenu.kt`, `PageLayout.kt`/`PageLayoutUi.kt`, `PrintPresets.kt`. Decision recorded: Redact rasterises pages that have boxes (words truly removed); recovery copies are not encrypted.

## 8. Decisions I need from you

1. Agree (or change) the performance thresholds in section 6.
2. OK to run the four spikes? They create a few throwaway projects under `spikes/`, need Gradle through the IDE (or I check whether the IDE's bundled Gradle can be run from the command line), and use test PDFs I generate or that you supply. No installs outside the project without asking.
3. OK for LibreOffice as an *optional, user-installed* tool for Office-to-PDF (F056)?
4. OK that PDF/A conversion (F058) is Leaf's own limited conversion with a clear "can't convert this file" message, rather than using AGPL Ghostscript?
5. For spike 4, can you compress 3 sample files with PDFgear and tell me the sizes?
