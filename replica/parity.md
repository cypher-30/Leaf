# Parity and readiness, 2026-11-22 (after the driver pass)

Run with the replica-diff tools on `replica/features.csv` and `replica/bugs.csv`.

## Parity with PDFgear 2.1.12 + PDFsam Enhanced 7: **94.0 / 100** (was 83.2 before the pass)
All 44 driver scenarios pass (four were updated to follow screens that had grown or changed; no Leaf bug found). 30 rows moved to `verified`, each naming its passing checks. Partial rows count half.

## Readiness: **not ready**, 10 rows, each waiting on something specific
- F007 Read aloud: speech through speakers (user).
- F010 Print: a real printer (user).
- F019 Edit text: font, size and colour changes not built; needs the user's Word/LibreOffice sample PDFs.
- F020 Add text and images: crop by dragging handles and turning text boxes not built.
- F034 Certificate signatures: empty signature fields to fill later not built; time stamps need a server (offline by design).
- F057 Scan to PDF: a real scanner (user).
- F071 App accessibility: a screen reader and real 150% scale (user).
- F078 Crash recovery: a real forced crash (user).
- F081 Splash and icon: icon chosen (green leaf); splash needs the real window (user).
- F083 Default PDF app: install Leaf and choose it in Windows' default apps (user).

```
- line 8 (F007): selected but partial, not verified
- line 11 (F010): selected but partial, not verified
- line 20 (F019): selected but partial, not verified
- line 21 (F020): selected but partial, not verified
- line 35 (F034): selected but partial, not verified
- line 58 (F057): selected but partial, not verified
- line 72 (F071): selected but partial, not verified
- line 79 (F078): selected but partial, not verified
- line 82 (F081): selected but partial, not verified
- line 84 (F083): selected but partial, not verified
```

## Leftover names sweep
0 hits in Leaf's code, resources, tests or UI text; 21 on purpose in planning notes and one spike (`replica/identity.json`).

## Notes
- `panels.py` T-F028-01 failed once in the full run and passed when run again: flaky, watch it.

## Full report (parity.py)
```
Parity: 94.0 / 100

features 94.0  (61 counted, must-haves 20 of 23 done)

Not shippable yet: 3 must-have features are not done.

By area, weakest first
- app-ux                        80.0  (2 features)
- edit                          85.0  (10 features)
- sign                          85.7  (3 features)
- convert                       90.0  (5 features)
- view                          91.3  (10 features)
- annotate                     100.0  (7 features)
- batch                        100.0  (2 features)
- compare                      100.0  (1 features)
- compress                     100.0  (1 features)
- forms                        100.0  (4 features)
- merge                        100.0  (4 features)
- ocr                          100.0  (1 features)
- organise                     100.0  (5 features)
- protect                      100.0  (3 features)
- split                        100.0  (3 features)

Missing, in build order
- [must] F020 edit: Add text and images; move, resize, crop, rotate objects, partial  (Slices 2026-10-27/28: pictures (Add picture from a file: place, move, resize, turn left/right, crop by trimming each edge, delete) and text boxes that are already on the page (drag to move, drag a corner to resize, size and colour in the Notes panel, click to change the words; text boxes are made under Add notes). One undo step each. Not yet: free rotation by angle, rotating text boxes, crop by dragging handles, moving or restyling pictures and text that were already part of the page content (that is also what Edit text F019 starts to cover), JPEG phone-photo orientation tag. 2026-11-20: turn a picture by any angle (tiltPicture; PictureTiltTest; driver T-F020-10) and arrow keys move a picked picture or text box (NudgeTest; driver T-F020-11). Still not: crop by dragging handles, rotating text boxes.)
- [must] F019 edit: Edit existing text in place (font, size, colour, alignment) without breaking the layout, partial  (Top risk. Theme T1 confirmed by user. Review: 'PDF Gear messes my text up every time.' | build 2026-10-27 (first slice): click one line of text, type new words, Leaf changes it in the PDF's own font when that font has every letter, otherwise (with the user pressing a button that names the stand-in font) draws the whole line again in a Windows font and removes the old text. One line at a time; the page shows the new words as they are typed (a live preview, kept or cancelled); first click edits on the page in a small box under the line, second click shows the panel with the explanations; keeps centred and right-aligned lines lined up (a guess from the other lines on the page); horizontal text only; no multi-line reflow; no font/size/colour change yet. Only tried on Leaf's own generated test PDFs; not on Word/LibreOffice/InDesign files.)
- [must] F010 view: Print with page range, copies, saved presets, partial  (Print screen states, copies, ranges, presets pass in the driver (pass4). Never sent to a real printer, so stays partial.)
- [should] F083 app-ux: Register as the default PDF app on Windows, partial  (Pretend-registry flow passes in the driver (pass4, 24 checks). Single instance (2026-11-22): a second launch hands its files to the running Leaf through the data folder (no network) and ends; checked with the packaged exe, two real processes (f083_single.py T-F083-10..13). Installer (2026-11-22): Leaf-0.1.0.msi registers .pdf -> Leaf (Open "%1", icon) for this Windows user; checked by reading the MSI tables and running an administrative extract, never installed here. Stays partial until the user installs it and picks Leaf in Windows' default apps.)
- [should] F057 convert: Scan to PDF (scanner), clipboard to PDF, blank PDF, partial
- [should] F034 sign: Certificate digital signature, signature fields, timestamp, partial
- [could] F007 view: Read aloud with offline Windows voices, partial

Excluded on purpose (not scored)
- PDF to Word, Excel, PowerPoint with good fidelity: Theme T6 confirmed by user: later pages turned into pictures. | Excluded by user 2026-10-19 (was an exclusion candidate: fidelity needs a heavy or paid engine). Conflicts with confirmed theme T6; revisit only if you want a text-only or LibreOffice route.
- AI chat, summaries and rewrite of PDF content: Online model; reviewers distrust accuracy (AlternativeTo 1-star). Excluded by user 2026-10-19.
- Cloud connectors (Evernote, SharePoint): Accounts and cloud services; out of scope for an offline personal app. Excluded by user 2026-10-19.
- Accounts, sign-in and registration: Free View/Create in PDFsam needs registration. Leaf has no accounts. Excluded by user 2026-10-19.

Yours, not in the original (not scored)
- Comment summary and export
- Request signatures from others (eSign service): Exclusion candidate: offline, no accounts. | Excluded by user 2026-10-19: needs a server and accounts, against offline and no-accounts.
- Remove blank pages; auto-rotate: Find blank pages passes in the driver (pass4). Auto-rotate NOT built, so stays partial. 2026-11-20: auto-rotate built: Find sideways or upside-down pages (text direction, or Tesseract OSD for scans) chooses them, Turn them upright turns each by its own amount in one step. PageOrientationTest, OrganiseUiTest.sidewaysPagesAreFoundThenTurnedOnRequest, driver f042_rotate T-F042-01..03. Ready for verification.
- N-up layout, booklet imposition, one large page
- Overlay one PDF on another
- Split by text found on the page
- Repair a broken PDF; linearise (fast web view)
- Grayscale; adjust or invert colours
- OCR a selected region; copy text from an image
- Saved workflows (chain tools, run on a folder)
- App accessibility: keyboard everywhere, focus rings, screen-reader labels, 150% scale: Leaf requirement from the design prompt. | Keyboard and accessible names pass in the driver (pass3). Screen reader and real 150% scale untested; B004 open.
- PDF accessibility checker and tagging (PDF/UA)
- Task-first Home with recent files and drag-and-drop: Leaf's own principle.
- Command palette (Ctrl+K) for tools, recent files, pages, settings
- One adaptive right-hand panel per task: build 2026-10-27: reader panels (Find, Add notes, Fill in form, Sign, Redact) share one frame and one open-at-a-time rule; Settings and the full-page tools (Merge/Split/Compress etc.) are screens not panels and were not changed | Driver f075_folding T-F075 pass (fold page list, fold panel, reading view). Real window by the user only.
- Undo and redo everywhere: build 2026-10-19: Slice: undo/redo for page edits (snapshot history, max 20). Missing: other edit types.
- Explicit Save vs Save as a copy, with a summary of changes: Theme T2 confirmed by user. | build 2026-10-19: Slice: Save (atomic temp file + replace) vs Save a copy, unsaved badge, discard prompt. Missing: summary of changes.
- Autosave and crash recovery so work is never lost: Theme T2: lost work on save.
- Plain names plus one-line explanations and jargon tooltips: build 2026-10-27: audit of every Home card and palette command (all have a one-line sentence); Jargon glossary + HintedTerm tooltip used for Owner password; stale OCR message fixed; not every screen audited by a person | Driver pass3: Home and palette have no bare jargon; Jargon glossary + HintedTerm. Not every screen audited by a person.
- Animated splash with a reduce-motion static version; Windows app icon: 2026-11-22: the user chose the current green leaf (leaf-icon-32-48.svg, leaf.ico) as the app icon for now; variations later if the logo changes. Splash still needs the real window (not drivable).
- Fully offline, no account, no ads, no telemetry, no paywall of any kind: User rule: no paywall at all (theme T4 confirmed). Hard constraint, not a feature to trade. | Driver pass3 (no sign-in/upgrade/trial wording) + OfflineTest + 0-connection idle check of the exe (build-log).
- Translate PDF text: Needs an online translation service. Excluded by user 2026-10-19.
```
