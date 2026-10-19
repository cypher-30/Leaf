# Spike results (2026-10-19)

Machine: HP 245 G10, 12 logical cores, 15.4 GB RAM, integrated Radeon, JDK 17.0.20.1, JVM heap capped at 2 GB. Code: `spikes/src/main/kotlin`. Test files are generated (not committed): `text300.pdf` (300 pages, standard font, 205 KB), `scan120.pdf` (120 noisy A4 300 dpi JPEG pages, 409 MB), five small edit samples. Absolute numbers, because PDFgear could not be run for a comparison.

Caveat for every number: synthetic files, one machine, one run each (no repeats yet). Real-world PDFs will differ, especially for editing.

## Spike 1: render and scroll (PDFium through the nucleus binding's JNI bridge, plus PDFBox for comparison)

| measure | result | threshold | verdict |
| --- | --- | --- | --- |
| Open 300-page text PDF, first page visible | 1629 ms (almost all of it is first-time loading of the native library: 1599 ms "open") | under 1000 ms | **over**, cold start only; needs a re-measure with the library pre-loaded during the splash |
| Render one text page at 1000 px | median 9.9 ms, p95 13.6 ms | under 16.7 ms | pass |
| Extract text of all 300 pages (search) | 915 ms | n/a | fine |
| Four threads, 120 text pages | 3.1 to 3.3 ms per page effective | n/a | pass |
| Open the 409 MB scan, first page visible | 773 ms (433 ms of that is reading the file) | under 3000 ms | pass |
| Render one scan page at 1000 px | median 197 ms, p95 206 ms (2480x3508 JPEG decode) | under 16.7 ms | **fail for plain scrolling**; needs a low-resolution first pass, a bitmap cache and look-ahead |
| Memory with the 409 MB scan open | 411 MB of JVM heap (the whole file is a `ByteArray`) plus a native copy | under 1.2 GB for 1 GB | the 1 GB case would not fit in a 2 GB heap |
| PDFBox's own renderer, same pages | text: median 50 ms, p95 399 ms; scan: median 979 ms | | about 5x slower than PDFium |

Findings:
- The binding's public API is Compose-only; I called its native bridge by reflection. It bundles the Windows x64 `pdfium.dll` (7.5 MB) and a JNI glue DLL, so that open question is answered.
- It can only read: render, text, links, metadata. No editing.
- It needs the whole file in memory (`ByteArray`, so a 2 GB hard limit). **Leaf should wrap PDFium's file-based open itself for big files.**
- **Crash found:** four document handles sharing one native buffer crashed the JVM (illegal instruction inside `pdfium.dll`, in `FPDF_LoadPage`) while decoding the big scan, even with one handle per dedicated thread. One handle on the same shared buffer worked (193 ms/page). The same four-handle setup worked on the text PDF. So multi-handle parallel rendering of image-heavy files is **not safe as used**; keep one PDFium thread until that is understood.

## Spike 2: change one word in place (PDFBox content-stream rewrite)

| sample | change | path | extraction | other lines moved | looks right? |
| --- | --- | --- | --- | --- | --- |
| standard font, simple Tj | fruit to tulip, zucchini | same font | ok | 0 of 2 | not viewed (extraction only) |
| words split by TJ kerning | fruit to tulip | same font | ok | 0 of 2 | not viewed |
| embedded subset font, Latin | fruit to tulip | same font | ok | 0 of 2 | **yes, viewed** |
| embedded subset font, Latin | fruit to zucchini (z, c not in subset) | cover + fallback font | new word at line end | 0 of 2 | **no**: the new word is longer and collides with the next word |
| embedded subset, Cyrillic | цветы to ягоды / плоды (letters already in the file) | same font | ok | 0 of 2 | **yes, viewed** (плоды) |

Result: **partly proven.** When the font can encode the new letters, the word changes, kerning outside it is kept, and the rest of the line shifts to follow. The edit takes 10 to 850 ms (the first call includes JIT warm-up). When it can't, the first version of the fallback covers only the old word and draws the new one over its neighbour. **The fallback must redraw the whole line (or the rest of it) in the fallback font, and the "font not on this PC" banner must be shown.** Not tested: PDFs from Word, InDesign or LibreOffice, multi-font lines, Type 3 fonts, right-to-left text, ligatures, justified paragraphs, text in rotated or clipped boxes, multi-line reflow. Those need real sample files from you.

## Spike 3: OCR (Tess4J 5.20 with Tesseract 5.5.3, English "fast" model)

| page | time | words read | in the known vocabulary |
| --- | --- | --- | --- |
| clean page, 300 dpi, 483 words | 7.6 s | 483 | 100% |
| noisy scan, 300 dpi | 4.8 s | 295 | 100% |
| noisy scan, 200 dpi | 3.3 s | 291 | 100% |
| compressed scan (150 dpi), after Spike 4 | 3.0 s | 295 | 100% |

Threshold was under 6 s per page at 300 dpi: **pass for a typical page (4.8 s), over for a very dense one (7.6 s).** "Vocabulary" is a closed list of the words I wrote, so 100% is a weak accuracy test (it says nothing about numbers, names, other languages, or real scanner noise). Offering 200 dpi as the default cuts the time by about a third with no visible loss here.

## Spike 4: compression (PDFBox)

| file | before | after | time | notes |
| --- | --- | --- | --- | --- |
| scan120 (409 MB, 120 pages) | 409.3 MB | 45.6 MB (89% smaller) | 112 s (932 ms/page; about 14 s for a 50 MB file) | JPEGs re-sampled to 150 dpi, quality 0.6; OCR still reads all words |
| text300 (205 KB) | 205 KB | 205 KB | 79 ms | structure-only compression; extracted text identical; this file had nothing to save |

Threshold: a 50 MB scan under 30 s with text staying selectable. Pass by extrapolation (about 14 s), not measured directly. **The 89% is flattering**: the test pages are noise plus text, and real scans compress differently. No comparison with PDFgear.

## What changes in the architecture
See `architecture.md` section 4 and the "Results" paragraph in section 6. Short version: PDFium for display (single thread until the crash is understood, own file-based loader for large files); PDFBox for editing; fallback text editing needs a whole-line redraw; scan scrolling needs a progressive low-resolution pass plus a cache; cold start must load PDFium during the splash.
