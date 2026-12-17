# Performance measurements

Machine: Windows 11, Ryzen 5 7530U, 15.3 GB RAM, default JVM heap (25% of RAM, 3.9 GB). The machine is noisy (other programs running): compare variants only in interleaved runs, never across minutes.
Method: engine numbers from `:app-desktop:bench -Ppdf=<file>` (one process, 1000 px wide renders, one at a time); app numbers from the packaged `Leaf.exe` launched with a PDF argument and `LEAF_TIMING=<file>` set (the app writes how long after the launcher started the first page appeared), working set and private memory read 6-10 s later. Scripts are kept outside the repo; rerun by launching the exe the same way.

## Run of 2026-12-17: appended (incremental) versions for big files

`:app-desktop:bench -Ppdf=spikes/testdata/scan840.pdf` (992,942,439 bytes), Gradle daemon stopped before each series, same machine.

| Step | Before (whole file written) | After (appended) |
| --- | --- | --- |
| Turn one page (one undo step, ready to show) | 4710, 4688 ms | 1194, 1403 ms (first tries while tuning: 2545-3090 ms with PDFBox copying the old bytes itself, 1531-1910 ms reading them memory-mapped) |
| Undo / redo | 34-41 ms / - | 39-48 ms / 35-36 ms |
| Save a copy | 693, 837 ms | 514, 531 ms |

Where the remaining time goes (one run with timing lines, since removed): load and change 46-63 ms; writing 1.0-1.6 s, of which a Windows file copy of the 1 GB is about 0.45 s and the rest is PDFBox reading the old bytes it then hands over (`TailOnly` drops them); reopening the new version 50-70 ms. Getting under 1 s would mean giving PDFBox a pretend input, which was not done.
Only adding edits append, and only on files of 50 MB or more (`LeafDocument.appendFrom`); edits that remove or replace (delete pages, edit text, redact, erase, form answers, document details, flatten, remove hidden details...) still write the whole file, so they cost what they did before.

## Run of 2026-11-22: the agreed 1 GB file, frame times, editing one word

New test file: `spikes/testdata/scan840.pdf` (made by `spikes/src/main/kotlin/GenBigScan.kt`): 840 A4 pages at 300 dpi, noisy grey paper with 40 lines of text each, 992,942,439 bytes. Twenty distinct page pictures, each page with its own copy, so every page is decoded on its own. Same machine; Gradle daemon running (indicative); two runs where noted.

| Threshold | Measured | Result |
| --- | --- | --- |
| 1 GB / 840-page scan open under 3 s | Engine (`:app-desktop:bench`): open 591-746 ms, first page 286-348 ms; open + first page **0.88-1.10 s** | **Pass in the engine.** From double-click in the packaged exe: measured in the final hand-off run (Phase 9) |
| Under 1.2 GB with the 1 GB scan | Engine process after opening and rendering 60 pages: **153-166 MB** working set, 128-144 MB private, heap 4 MB | **Pass** (memory does not follow file size) |
| 60 fps scrolling | `:app-desktop:scrollCheck` now also scrolls smoothly for 4 s (60 px every 16 ms, no input sent) and records the window's frame clock (`FrameProbe`, only with `-Dleaf.frameProbe`). text300: frame time median **5.7 ms**, p95 7.9 ms, 4 of 624 frames over 25 ms (0.6%). scan840: median **5.2 ms**, p95 7.5 ms, 1 of 730 over 25 ms (0.1%). Fast scroll then stop: page ready 192 ms (text300), 724 ms (scan840) | **Pass for the window's frames.** The frame clock is not tied to the screen refresh (it runs above 60 per second), so this shows Leaf never blocks drawing; scan pages still appear about 0.14 s after they come into view (decoding a 300 dpi JPEG). Felt smoothness needs the user's eyes |
| Edit one word under 1 s | `EditWordTimingTest`: check + change (one undo step) + draw the page again, 5 edits each: report page 3 **209-444 ms**; text300 page 151 **161-258 ms** | **Pass** |
| OCR under 6 s a page at 300 dpi | `OcrTimingTest`: six dense pages of scan840, Careful (300 dpi), 12 processors: **2.30 s a page** wall time (pages read side by side) | **Pass**; one dense page alone on one core is still about 5 s (spike) |
| Merge 2x100 under 5 s | 35-53 ms text, 321 ms scanned (2026-10-21, below) | **Pass** |
| Compress 50 MB scan under 30 s | 12.1 s for a 152 MB scan (below) | **Pass** |

Known gap, not one of the thresholds: **turning one page of the 1 GB scan takes 6.5 s** (19 s in a run while Windows was busy with the new 1 GB files; save a copy 1.0 s and 21 s in the same two runs), because an edit writes the whole file again. It runs in the background, so the window does not freeze, and the busy label shows. Incremental saving (append only the changed objects) would cut it to about the time of a file copy; not done, because PDFBox's change tracking would have to be proven for every kind of edit first. **Done 2026-12-17 for adding edits: 1.2-1.4 s, see above.**

## Latest run: 2026-10-20, after memory-mapped files, PDFBox page sizes and handle recycling

| Threshold | Measured | Result |
| --- | --- | --- |
| Cold start under 2.5 s | Report (11 pages): about 2.0 s (interleaved A/B, 12 runs: 1.92-2.30 s). text300: 1.99, 1.99, 2.25 s. 409 MB scan: 2.13, 2.13, 2.25 s. Launcher start to first page shown | **Pass, thin margin.** Not measured: a cold OS cache after reboot |
| 300-page first page under 1 s | Engine: open 0.3 s (includes loading PDFium once) + first page 43 ms. From double-click to first page: about 2.0 s | **Ambiguous**: met if it means "open a file in a running app", not if it means "from double-click" |
| 1 GB / 840-page scan open under 3 s | No 1 GB file exists here. 409 MB / 120 pages: engine open 0.24 s; app first page 2.1-2.25 s from launch. Mapping and opening cost about 30 ms whatever the size; reading page sizes now costs about 2-5 ms per page through PDFBox | **Not measured at the agreed size**; expected to pass but not claimed |
| 60 fps scrolling | Frame rate itself is still not measurable without GUI automation. Render time per page at 1000 px: text300 median 10.7 ms (98% within one 16.7 ms frame); 409 MB scan median 102 ms (0%). **Fast-scroll check, real window, 409 MB scan** (50 jumps in 0.86 s, stop on page 101): page ready **0.47-0.63 s** after stopping with 15 renders; the old first-come queue took **9.4 s** with 133-139 renders and 60+ still waiting | **Scroll stalls fixed; pages on scans still pop in** (about 0.1 s each after you stop). Real frame rate unmeasured |
| Under 600 MB with 300 pages | text300 in the app: **282 MB** working set, 364 MB private | **Pass** |
| Under 1.2 GB with the 1 GB scan | 409 MB scan in the app: **about 295 MB** working set, 370 MB private (idle at first page). Engine process after rendering 60 scan pages: 291 MB working set, 129 MB private | **Pass at 409 MB; the 1 GB file itself is not tested.** Memory no longer follows the file size |
| Merge 2x100 pages under 5 s | Feature not built | Not measurable |
| Compress a 50 MB scan under 30 s | 12.1 s for a generated 152 MB, 25-page, 300 dpi noisy scan (Balanced; 9.5 MB result; JVM test run, not the exe) | Pass, by a wide margin; synthetic noise, so the 94% saving is flattering |
| OCR under 6 s/page at 300 dpi | In the app (JVM test run, 12-core laptop, 4 pages read at a time): 0.4 s per page wall time at 300 dpi on the sparse six-page test scan, 0.3 s at 150 and 200 dpi. Spike (one page at a time, dense pages): 4.8 s typical, 7.6 s dense | Pass on the test scan; a dense 300 dpi page still takes several seconds of one core, so a 300-page dense scan is minutes, not seconds. Not measured on a dense scan in the app |
| Edit one word under 1 s | Feature not built | Not measurable |

Edits on the 409 MB scan (engine, one run): rotate one page **1.7-1.8 s** (writes a whole new 409 MB snapshot; runs on the UI thread, so the window freezes for that time; known gap), undo 10-310 ms, redo 10-350 ms, Save a copy 0.22-0.28 s. On a 45 MB scan: rotate 0.4 s. On a small file: about 0.13-0.16 s.

## What changed since the first run (2026-10-20 earlier)
| | Before | After |
| --- | --- | --- |
| 409 MB scan, working set in the app | 1.60-1.63 GB | about 295 MB |
| 409 MB scan, Java heap after open | 412 MB | 2 MB |
| 409 MB scan, launcher to first page | 2.7 s | 2.1-2.25 s |
| Render median, 409 MB scan (engine) | 82 ms | 102 ms (the price of recycling PDFium's handle) |

How: (1) the file is memory-mapped and PDFium reads it in place (a probe opened the 409 MB scan in 33 ms with no 409 MB copy); (2) undo history is snapshot files on disk (cap 20 steps and 2 GB), not byte arrays; (3) page sizes come from PDFBox, because PDFium's `loadPage` parses the page and on a scan keeps the whole image cached (reading all 120 sizes alone cost +820 MB working set); (4) the PDFium document handle is re-opened every 12 pages touched, which frees that cache (about 30 ms).

## Edits off the UI thread, 2026-10-20
Open, rotate, delete, undo, redo, save and save-a-copy now run on one background worker; the old version stays readable until the new one is ready. `:app-desktop:freezeCheck` (real window, 5 ms heartbeat on the UI thread, rotate a page of the 409 MB scan, two runs each): old synchronous behaviour froze the window **1.92 s** (the call blocked the UI thread for 1.91-1.92 s); now the call takes **1 ms** and the largest UI-thread gap is **24-30 ms** (idle baseline 16-19 ms). The edit itself still takes about 1.9-3.2 s in the background (whole-file rewrite); incremental saves would shorten it.
Cold start after this change, real exe, quiet machine: report 1.94, 1.98, 1.99, 2.12 s and one 3.3 s outlier (8 runs including a noisier batch: 2.0-2.8 s); 409 MB scan 2.1-2.2 s. Memory unchanged: report 293-323 MB, 409 MB scan 310-344 MB working set. Occasional slow starts happen on this machine, so the 2.5 s threshold is met typically but not every run.

## Scroll queue, 2026-10-20
`RenderQueue` (app-desktop): one renderer, most important first (pages on screen, then two ahead and one behind, then thumbnails), and a request whose page scrolled away before its turn is dropped. Same check (`:app-desktop:scrollCheck`), same machine, two runs each: old behaviour 9.4 s / 133-139 renders; queue 0.47-0.48 s / 15 renders. After the change in the real exe: cold start 1.7-2.0 s, 409 MB scan 315 MB working set (look-ahead costs about 15-20 MB).
A low-resolution first pass was measured and rejected: on a scan a 200 px render still costs 67 ms against 100 ms at 1600 px, because JPEG decoding dominates. PDFium's cheaper-scaling flag gave about 25% but blurs or aliases pages, so it is not used.

## Home screen, 2026-10-20
Cold start "to the Home screen" is now logged (`home shown`, same LEAF_TIMING file). Real exe, no arguments, quiet machine: **1.30-1.46 s** after launcher start (4 runs); Home does no PDFium work. Launch with a PDF argument, interleaved 8+8: 2.17 s median with the recent list, 2.09 s without (about 0.1 s for recording the file); individual runs 2.0-2.6 s, so the 2.5 s limit is met typically, not every run.
**Measuring while a Gradle daemon was running gave 3.5-7 s** (Home 4.0-5.3 s, PDF 4.9-7.4 s): stop the daemon (`gradle --stop`) before any timing run. A leftover `python` process using about 70% of a core since 19:02 also sat on the machine; it is not Leaf's and was left alone.

## First run (before these changes), for the record
Cold start 1.8-2.2 s; 300 pages 310 MB; 409 MB scan 1.6 GB working set; scan render median 82 ms.

## What this means for the next work
1. Scans still take about 0.1 s per page to appear after you stop (decode-bound). Ideas: cache decoded pages across the recycle, render only the visible part when zoomed in (tiles), and measure real scroll frame rate.
2. Edits no longer freeze the window (done); they still take about 2 s on the 409 MB scan in the background: consider incremental saves.
3. Startup is close to the limit (about 2.0 s of 2.5 s): preload PDFium during a splash before adding more work to launch.
4. Make a 1 GB / 840-page test file (generator in `spikes`) before claiming the scan thresholds, and re-measure everything above.
5. Files over 2 GB cannot be mapped as one buffer; Leaf says so plainly instead of crashing. Windows also will not let another program replace or delete a PDF while Leaf has it open (normal for viewers).

## Tools: merge, split, organise (2026-10-20/21)
JVM test runs on this laptop, warm JVM, daemon not stopped (indicative, not the packaged exe):
- Merge 2 x 100 pages of `text300.pdf`: 35-53 ms. Merge 2 x 100 scanned pages of `scan120-small.pdf` (45 MB): 321 ms, 79 MB result. Threshold (under 5 s) met with a wide margin.
- Split `scan120-small.pdf` into 120 one-page files: 1.1 s (each piece reloads the source and saves only its page).
- Organise: reverse of 120 scanned pages 155 ms (one new file plus an undo snapshot).
Not measured: any of these on the 409 MB scan, in the packaged exe, or with several big files open in tabs. Merge/split are not on the UI thread (busy label), so a slow run shows as "Merging/Splitting ..." and does not freeze the window; confirm that in the real window.

## Sharp pages and page picture cost, 2026-11-22
The user's screen is 1920x1080 at 150% (`AppliedDPI 0x90`; Java reports scale 1.5; the installed `Leaf.exe` declares PerMonitorV2). Chrome's PDF viewer uses PDFium too, so any softness was Leaf's drawing, not the engine.
- **Sharpness** (`:app-desktop:sharpCheck`, offscreen, page 1 of the report at Fit width in a 1920x1080 window): before, the page box was 1518 px and the picture 1517 px (width cut, not rounded), so every page was stretched: ink pixels differed from PDFium's own picture by a mean of 3.22 (worst 186 of 255). After (box = picture, same rounding as the engine): **0 difference on every pixel at 125%, 150% and 200%.**
- **Page picture cost** (`:app-desktop:bench`, `LEAF_BENCH_W=1518`, one run each, noisy machine): PDFium now writes R,G,B,A itself (`FPDF_REVERSE_BYTE_ORDER`) and one bulk copy replaces the byte-by-byte copy and the swap loop. Render + screen picture, median: `text300.pdf` **43.4 -> 29.6 ms**, `scan120-small.pdf` **93.3 -> 74.4 ms**. The colour test `pageBytesAreRedGreenBlue` still passes.
- **Page pictures marked unchangeable** (`setImmutable`): Compose wraps the bitmap in a new Skia image on every draw; for a changeable bitmap Skia copies it and the GPU path has to upload it again. Offscreen (CPU) frame time showed no difference (15-20 ms either way, 3 interleaved pairs), so the gain, if any, is in the real Direct3D window and is **not measured** (scrollCheck needs a real window; the user's Leaf was open).
- Not done: gating the 16 page tool layers (they return early; no evidence they cost anything), tiles when zoomed in, smooth (animated) wheel scrolling.
- **ClearType:** Compose 1.12.2 draws UI text with grey smoothing on Windows and creates its window surface with `PixelGeometry.UNKNOWN`, so ClearType cannot be switched on from Leaf (checked in the sources; tried and reverted). Leaf's own text will look a little softer than Chrome's or Word's UI text; the pages are unaffected.

## Wheel glide and autoscroll, 2026-11-22
Constants at the top of `app-desktop/src/main/kotlin/leaf/app/ReaderScroll.kt`, chosen to match Chrome on Windows, not yet tuned by the user's hand:
- `WHEEL_STEP_DP = 100` per notch (Chrome: 100 px at 100% scale). Compose's own Windows rule was a twentieth of the view height per notch.
- `GLIDE_MS = 65`: each frame moves `1 - e^(-dt/65)` of what is left, so most of a notch is done in about 200 ms and it slows at the end.
- Autoscroll: still zone 12 dp, 9 dp/s per dp beyond it, cap 7000 dp/s; held-and-dragged threshold 16 dp.
- Offscreen check only (`wheel_scroll.py`): distances exact (100 / 300 px). Real-window frame rate during a glide is unmeasured.
