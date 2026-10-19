# Performance measurements

Machine: Windows 11, 15.3 GB RAM, default JVM heap (25% of RAM, 3.9 GB). Date: 2026-10-20. Code: commit after `4916e7f` (form fields, links, icon).
Method: engine numbers from `:app-desktop:bench -Ppdf=<file>` (one process, 1000 px wide renders, one at a time); app numbers from the packaged `Leaf.exe` launched with a PDF argument and `LEAF_TIMING=<file>` set (the app writes how long after process start the first page appeared), working set read 6-10 s later. Script kept outside the repo; rerun by launching the exe the same way.

| Threshold | Measured | Result |
| --- | --- | --- |
| Cold start under 2.5 s | Report (11 pages): 1.79, 1.82, 1.92 s to first page shown (3 runs). text300: 2.04, 2.19 s. Scan 409 MB: 2.69, 2.71 s. Measured from launcher start, files likely in the OS cache after the first run | **Pass, thin margin** (2.2 s on the 300-page file). Not measured: a truly cold OS cache after reboot |
| 300-page first page under 1 s | Engine: open 118 ms + first page 31 ms = 152 ms. In the app the whole launch to first page is about 2.0-2.2 s, so if the threshold means "from double-click" it is **not met**; if it means "open a file in a running app" it is met | **Ambiguous, needs the user's reading of the threshold** |
| 1 GB / 840-page scan open under 3 s | No 1 GB file exists here. Closest: `scan120.pdf` 409 MB, 120 pages: engine open 0.92 s, first page 120 ms; app launch to first page 2.7 s | **Not measured** at the agreed size; no claim made |
| 60 fps scrolling | Not measurable without GUI automation. Engine render time per page at 1000 px: text300 median 9.1 ms (98% within one 16.7 ms frame); report median 8.1 ms (81%); 45 MB scan median 25 ms (0%); 409 MB scan median 82 ms (0%) | **Text pages likely fine; scans will drop frames** (known risk 3: no cancel, no low-resolution first pass). Real fps unmeasured |
| Under 600 MB with 300 pages | text300 in the app: about 310 MB working set (peak 337 MB) | **Pass** |
| Under 1.2 GB with the 1 GB scan | 409 MB scan in the app: **1.60-1.63 GB** working set. That is about 4x the file size, so a 1 GB file would need around 4 GB | **Fail by projection** (not run at 1 GB). Cause: the whole file is a byte array in the heap, PDFium keeps its own copy, plus the 256 MB page cache (known risk 1) |
| Merge 2x100 pages under 5 s | Feature not built | Not measurable |
| Compress a 50 MB scan under 30 s | Feature not built | Not measurable |
| OCR under 6 s/page at 300 dpi | Not built in the app (spike: 4.8 s typical, 7.6 s dense page) | Not measurable in the app |
| Edit one word under 1 s | Feature not built | Not measurable |

## What this means for the next work
1. Memory for big files is the clear failure: switch to a file-based PDFium open (no byte array, no native copy) and stop keeping the whole file in the heap. This is the first structural fix.
2. Scans scroll slowly by design right now: add a render queue with cancel and a low-resolution first pass.
3. Startup is close to the limit; preload PDFium during a splash before adding more work to launch.
4. Re-measure every number above after each of those, and add a 1 GB test file (generator in `spikes`) before claiming the scan thresholds.
