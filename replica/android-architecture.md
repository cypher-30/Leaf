# Leaf on the phone: architecture from the spike (2026-12-17)

**Approved by the user, 2026-12-17:** the four omissions below are accepted; the three could-be-rebuilt items (qpdf fast web view, DjVu, plain ePub) are built in a later round, after the main port. Settled the same day: one build on Kotlin 2.4.20; the phone ships the seven Windows OCR languages. **Round 1 done 2026-12-17** (see `replica/build-log.md`); `android_status` in `replica/features.csv` tracks the phone. **Rounds 2 and 3 built 2026-12-18 to 2026-12-21 and checked on the emulator only** (editing, page tools, whole-file tools, Black out, Print, Read aloud, Scan paper); see the build log. **On the user's phone 2026-12-21** (OPPO CPH2159, Android 13, USB): engine 373/373, screens 57/58 then the one test fixed, 56 pictures without a grey band. **Polish 2026-12-22:** the Windows splash (drawing shared in `ui-core/.../SplashArt.kt`, copied into the phone build like Tokens.kt), screen slides and an animated shared tab bar in `MainActivity`/`Navigation.kt`, and Android's press ripple through `androidx.compose.material:material-ripple-android:1.12.0` (Apache 2.0; the node only, no Material components).

Phase B of the plan. Everything below was tried on the user's own phone over USB unless it says otherwise.

**Phone:** OPPO CPH2159, Android 13 (API 33), arm64-v8a, 1080 x 2400 at 480 dpi.
**Spike:** `spikes/android/` (its own Gradle build, so it cannot break the Windows build). App id `dev.leaf.spike`, shown as "Leaf spike" on the phone; remove it with `adb uninstall dev.leaf.spike` or from the phone's app list.

## Choices

| Part | Windows | Phone (chosen) | Licence | Why |
| --- | --- | --- | --- | --- |
| Drawing pages, text, search, links, contents list | PDFium through the nucleus pdfium-jvm jar | **PDFium through `io.legere:pdfiumandroid` 2.0.3** (its own native layer, arm64 and other ABIs) | Apache 2.0 (PDFium itself BSD-3/Apache) | The desktop jar has no Android libraries. Android's built-in `PdfRenderer` only gains text, search and forms on Android 15 (API 35); this phone is Android 13, so it could only draw pages. |
| Editing | PDFBox 3.0.8 | **PdfBox-Android 2.0.27.0** (`com.tom-roush:pdfbox-android`) | Apache 2.0 | PDFBox 3 needs `java.awt`, which Android does not have. |
| OCR | Tess4J (Tesseract 5, Windows DLLs) | **Tesseract4Android 4.8.0** (JitPack) | Apache 2.0 | Same `.traineddata` models. |
| Pure logic | `pdf-core` | **`pdf-core` unchanged** | Leaf's GPL-3.0 | Compiled straight into the app: runs as is. |
| Interface | Compose Multiplatform 1.12.2 (desktop) | Jetpack Compose (BOM 2026.08.00, Kotlin 2.4.20, AGP 9.5.3: what Kumbuka already uses, all in the Gradle cache) | Apache 2.0 | See "Building it" for sharing ui-core. |

No AGPL or paid library is involved. BouncyCastle (certificate signatures) still has to be proved on Android: Android ships its own trimmed copy under the same names, which can clash.

## Measured on the phone (spike, debug build)

| Check | First run (cold) | Second run |
| --- | --- | --- |
| pdf-core: page ranges parsed | not captured (log read too late) | 57 ms; 60 ms on a third run |
| PDFium opens the 11-page report and draws page 1 at 1080 px | 201 ms to draw | 19 ms |
| PDFium page text ("Honey Bee"), find "colony" in all pages (30 hits), 50 links, 10 contents entries | 431 ms | 79 ms |
| PDFium draws a 200 dpi scan page at 1080 px | 237 ms | 178 ms |
| PdfBox-Android turns page 1 and adds a note, saves 253 KB; PDFium sees the turn | 4.0 s | 1.2 s |
| PdfBox-Android appends an edit: page 3 turned, 777 bytes after the old bytes; PdfBox-Android and PDFium both read the turn back | not measured (see note) | 1.3 s |
| PdfBox-Android fills a form field and reads it back | 4.5 s | 0.46 s |
| Tesseract reads the scan page at 200 dpi ("Hosepipes", "Greenway", "Allotment") | 4.0 s | 1.3 s |
| Java heap in use | 12 MB | 34 MB of 384 MB |

Note on appending: the first version of this check passed while appending only an empty cross-reference table (191 bytes, the turn was not saved): it checked size, not content. PDFBox 2 writes only objects marked for update along the chain from the catalog, so the catalog, the page list and the page must all be marked. The check now reads the turned page back and passed on the phone.

The first-run times include Android compiling the app and PDFBox loading its font tables; a release build with a baseline profile should start closer to the second run. Not measured yet: a 300-page file, the 1 GB scan, scrolling frame rate, memory with big scans.

**System bars (global Android rules):** transparent status and navigation bars, `enableEdgeToEdge` with `SystemBarStyle.auto` driven by the app's own choice and re-applied in `DisposableEffect(dark)`, content padded with `statusBarsPadding`/`navigationBarsPadding`. Screenshots of the top of the screen in Light and Dark (chosen inside the app, the phone left in its own dark mode): the status bar shows Leaf's own background (#F7F4EC light, #171814 dark) with black or white icons. **No grey band.**

## Moving the editing engine (measured by compiling it)

`spikes/android/port-check` copies every file of `pdf-engine-jvm` with `org.apache.pdfbox` renamed to `com.tom_roush.pdfbox` and compiles it against PdfBox-Android.

- Straight copy: 920 errors in 28 of 40 files.
- With a 25-line layer that gives PdfBox-Android the PDFBox 3 calls for opening files (`Loader.loadPDF`, the file readers): **578 errors in 22 files; 18 files compile unchanged.**
- What is left, by cause:
  - small layers like the one above: `Point2D` (FieldDetect, Flatten), PDFBox 3 font names (`Standard14Fonts.FontName`), the FDF/XFDF loaders, `ProcessHandle` (work folders), a few Kotlin/Java library calls;
  - the free-text note class PDFBox 2 does not have (text boxes in Notes): write it as a plain annotation dictionary;
  - **picture code written with `java.awt`** (PageImages, Pictures, Compress, PictureOverlay, Redact, parts of Notes): rewrite the picture steps for Android `Bitmap`, behind a small interface both platforms implement;
  - **printing** (javax.print): Android's print framework instead;
  - **OCR and page orientation** (Tess4J): Tesseract4Android instead;
  - PDFBox 2 does not mark changes by itself, so appended (incremental) edits need each change marked; on the phone, edits write the whole file (phone files are seldom 50 MB).
- Plan: keep **one copy of the engine source**. The Android engine module builds from the same files (package renamed at build time, as the port check does), adds the layer, and swaps in Android versions of the few files that touch pictures, printing, OCR and PDFium. Desktop behaviour does not change; every desktop test keeps running.

## Building it

1. `:pdf-engine-android` (Android library) built from `pdf-engine-jvm`'s sources as above, plus `PdfiumAndroidView` (the phone's `PdfView`, on pdfiumandroid, one PDFium thread as on Windows).
2. `:app-android` (Jetpack Compose) in the main build only after it resolves offline; until then it lives beside the spike so `packageMsi` is never at risk.
3. Interface: generate a phone copy of the design tokens with `tools/gen_theme.py` (same values, Android package) and build the phone screens from Leaf's components rewritten for touch. Sharing ui-core itself through Compose Multiplatform's Android target is possible later but needs downloads this network drops; not needed to start.
4. Tests: unit tests for the engine on the JVM where possible, instrumented tests on the phone for each feature, and `adb exec-out screencap` light and dark (top of the screen checked for a grey band) in the same commit as the feature. A new `android_status` column in `replica/features.csv` keeps "verified" meaning one thing per platform.

## Every Windows feature that changes on the phone (for the user to approve)

**Works differently on a phone (same result, phone way of doing it):**

| Feature | On the phone |
| --- | --- |
| F007 Read aloud | Android's own offline voices (text to speech) |
| F010 Print | Android's print screen (any printer or "Save as PDF" the phone knows) |
| F057 Scan to PDF | The phone's camera, with page edges found and straightened by Leaf (no Google Play scanner, so it stays offline) |
| F083 Default PDF app | Leaf appears in "Open with" for PDFs; Android lets the person choose it |
| F073 Drag and drop on Home | Files arrive by "Open with" and "Share to Leaf" instead |
| F041 Right-click menus | Press and hold |
| F074 Command palette (Ctrl+K) | The same search, from a search button (and Ctrl+K with a keyboard attached) |
| F071 App accessibility | TalkBack labels, the phone's font size, large touch targets |
| F081 Splash and app icon | Android's own start-up screen with the leaf |
| F004 Tabs and side by side | Open files as a list to switch between; side by side only on a tablet or a phone turned sideways |
| F026 Spell check | Android's spell checker (the keyboard's) instead of hunspell |
| F019/F020 Editing text in a different font | The closest font on the phone instead of the closest Windows font |
| F035 Who issued a certificate | Checked against the phone's trusted list instead of Windows' |
| File choosing and saving everywhere | Android's own file picker (any folder, SD card or cloud app the person allows) |

**Possible on the phone only with extra native work (the user chooses: do it in a later round, or leave it out):**

Android does not let an app run a program it saved in its own storage, but a program shipped inside the app as a native library can be started. So these Windows helpers could be rebuilt for Android; not tried in the spike.

| Feature | What it needs | Estimate |
| --- | --- | --- |
| F060 Fast web view (linearise) | Build qpdf (Apache-2.0) for Android with the NDK | 1-2 days, mostly build set-up |
| F009 DjVu | Build DjVuLibre (GPL) for Android; its licence must be checked against Leaf's GPL-3.0 first | 2-3 days |
| F009 plain ePub (no copy protection) | No helper: an ePub is web pages in a zip, drawn to PDF by Android's own web view (the same way as web pages) | 1-2 days |

**Cannot be on the phone, as far as can be done offline and free (needs the user's yes, one by one):**

| Feature | What is lost | Why |
| --- | --- | --- |
| F056 Office to PDF (Word, Excel, PowerPoint, OpenDocument, RTF) | Converting Office files | Windows uses LibreOffice, which is far too large to build into a phone app, and there is no free offline Office converter for Android Leaf may include. **Text and web pages to PDF can stay**, using Android's own web view. |
| F009 Mobi, AZW3, FB2, CBR | Opening these e-books and RAR comics | Windows uses Calibre (too large to rebuild; RAR has no free unpacking licence fit for this). **CBZ comics (pictures in a zip) can stay.** |
| F009 XPS | Opening XPS files | Windows uses Ghostscript's XPS tool, which is AGPL: not approved for building into Leaf. |
| F058 PDF/A (archive) | Making archive-ready PDF/A files | Windows runs Ghostscript (AGPL) as a separate program; building it into the phone app is not approved, and PDFBox alone cannot make a reliable PDF/A from any file. |

**Repairing a broken PDF (F060) stays** (PDFBox does it).

**Open questions for later rounds:** the main build uses Kotlin 2.3.20 and the spike Kotlin 2.4.20 with AGP 9.5.3, and one Gradle build cannot mix them: either move the whole project to 2.4.20 (and check Compose Multiplatform 1.12.2 with it) or keep the phone app in its own build that reads the shared sources; which OCR languages to put inside the app (each adds 2-15 MB; Windows has seven, the spike has English only), and whether BouncyCastle certificate signing works on Android as it is.
