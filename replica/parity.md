# Parity and readiness, 2026-11-22

Run with the replica-diff tools on `replica/features.csv` and `replica/bugs.csv`. Numbers as printed, not rounded up.

## Parity with PDFgear 2.1.12 + PDFsam Enhanced 7: **83.2 / 100**
Must-haves done: 18 of 23 (partial counts half). Partial rows count 0.5 until the test stage verifies them, so this score rises only from evidence.
No screen layout scores: Leaf's look is its own by design (do not resemble the originals), so screens are not diffed against them.

## Readiness (`--ready`): **not ready**, 40 blockers, all of one kind
Every blocker is a selected row that is `partial` or `implemented` rather than `verified`. No open S1/S2 bug, no bad exclusion, no duplicate id.
Phase 9 runs every driver scenario and promotes rows with evidence; rows that need a printer, scanner, real install, screen reader or the user's eyes stay partial with the reason in their notes.

```
- line 5 (F004): selected but implemented, not verified
- line 8 (F007): selected but partial, not verified
- line 9 (F008): selected but partial, not verified
- line 10 (F009): selected but partial, not verified
- line 11 (F010): selected but partial, not verified
- line 17 (F016): selected but partial, not verified
- line 18 (F017): selected but partial, not verified
- line 19 (F018): selected but partial, not verified
- line 20 (F019): selected but partial, not verified
- line 21 (F020): selected but partial, not verified
- line 22 (F021): selected but partial, not verified
- line 23 (F022): selected but partial, not verified
- line 26 (F025): selected but partial, not verified
- line 27 (F026): selected but partial, not verified
- line 31 (F030): selected but partial, not verified
- line 32 (F031): selected but partial, not verified
- line 33 (F032): selected but partial, not verified
- line 34 (F033): selected but partial, not verified
- line 35 (F034): selected but partial, not verified
- line 36 (F035): selected but partial, not verified
- line 43 (F042): selected but implemented, not verified
- line 44 (F043): selected but partial, not verified
- line 48 (F047): selected but partial, not verified
- line 49 (F048): selected but partial, not verified
- line 52 (F051): selected but partial, not verified
- line 57 (F056): selected but partial, not verified
- line 58 (F057): selected but partial, not verified
- line 59 (F058): selected but implemented, not verified
- line 61 (F060): selected but partial, not verified
- line 62 (F061): selected but partial, not verified
- line 64 (F063): selected but partial, not verified
- line 68 (F067): selected but partial, not verified
- line 69 (F068): selected but partial, not verified
- line 70 (F069): selected but partial, not verified
- line 71 (F070): selected but partial, not verified
- line 72 (F071): selected but partial, not verified
- line 73 (F072): selected but implemented, not verified
- line 79 (F078): selected but partial, not verified
- line 82 (F081): selected but partial, not verified
- line 84 (F083): selected but partial, not verified
```

## Leftover names sweep (`sweep.py`, `replica/identity.json`)
0 hits in Leaf's code, resources, tests or UI text. 21 hits remain on purpose in planning notes that name the apps Leaf replaces (`CLAUDE.md`, `HANDOFF.md`, `PROMPT-claude-design.md`, `PROMPT-new-session.md`) and in one spike under `spikes/` (not shipped). No package ids, domains or brand colours from the originals.

## Behaviour differences
Walking each flow in the originals is the user's part (clean room: Leaf's side never opens them). Known, chosen differences: one Leaf window with tabs (second launches hand over), no accounts or online features, the plain-language finish messages, and copy-limited files needing the owner password in every tool that copies.

## Full report (parity.py)
```
Parity: 83.2 / 100

features 83.2  (61 counted, must-haves 18 of 23 done)

Not shippable yet: 5 must-have features are not done.

By area, weakest first
- batch                         50.0  (2 features)
- compare                       50.0  (1 features)
- sign                          50.0  (3 features)
- edit                          70.0  (10 features)
- forms                         71.4  (4 features)
- app-ux                        80.0  (2 features)
- convert                       80.0  (5 features)
- view                          87.0  (10 features)
- annotate                      91.2  (7 features)
- merge                         93.8  (4 features)
- compress                     100.0  (1 features)
- ocr                          100.0  (1 features)
- organise                     100.0  (5 features)
- protect                      100.0  (3 features)
- split                        100.0  (3 features)

Missing, in build order
- [must] F068 batch: Batch queue with progress, results, open folder, partial
- [must] F020 edit: Add text and images; move, resize, crop, rotate objects, partial  (Slices 2026-10-27/28: pictures (Add picture from a file: place, move, resize, turn left/right, crop by trimming each edge, delete) and text boxes that are already on the page (drag to move, drag a corner to resize, size and colour in the Notes panel, click to change the words; text boxes are made under Add notes). One undo step each. Not yet: free rotation by angle, rotating text boxes, crop by dragging handles, moving or restyling pictures and text that were already part of the page content (that is also what Edit text F019 starts to cover), JPEG phone-photo orientation tag. 2026-11-20: turn a picture by any angle (tiltPicture; PictureTiltTest; driver T-F020-10) and arrow keys move a picked picture or text box (NudgeTest; driver T-F020-11). Still not: crop by dragging handles, rotating text boxes.)
- [must] F019 edit: Edit existing text in place (font, size, colour, alignment) without breaking the layout, partial  (Top risk. Theme T1 confirmed by user. Review: 'PDF Gear messes my text up every time.' | build 2026-10-27 (first slice): click one line of text, type new words, Leaf changes it in the PDF's own font when that font has every letter, otherwise (with the user pressing a button that names the stand-in font) draws the whole line again in a Windows font and removes the old text. One line at a time; the page shows the new words as they are typed (a live preview, kept or cancelled); first click edits on the page in a small box under the line, second click shows the panel with the explanations; keeps centred and right-aligned lines lined up (a guess from the other lines on the page); horizontal text only; no multi-line reflow; no font/size/colour change yet. Only tried on Leaf's own generated test PDFs; not on Word/LibreOffice/InDesign files.)
- [must] F033 sign: Simple signature (draw, type, upload) placed on the page, partial  (Review: 'Decent for one simple signature, don't complete a full form' (Trustpilot). | Draw, type, place, save, undo pass in the driver (pass4). Upload a signature picture not driven yet, so stays partial.)
- [must] F010 view: Print with page range, copies, saved presets, partial  (Print screen states, copies, ranges, presets pass in the driver (pass4). Never sent to a real printer, so stays partial.)
- [should] F018 annotate: Flatten annotations, with a plain explanation, partial  (Design principle: say what will happen.)
- [should] F083 app-ux: Register as the default PDF app on Windows, partial  (Pretend-registry flow passes in the driver (pass4, 24 checks). Single instance (2026-11-22): a second launch hands its files to the running Leaf through the data folder (no network) and ends; checked with the packaged exe, two real processes (f083_single.py T-F083-10..13). Installer (2026-11-22): Leaf-0.1.0.msi registers .pdf -> Leaf (Open "%1", icon) for this Windows user; checked by reading the MSI tables and running an administrative extract, never installed here. Stays partial until the user installs it and picks Leaf in Windows' default apps.)
- [should] F069 batch: Batch actions: watermark, header, Bates, password, OCR, compress, convert, partial
- [should] F056 convert: Office, HTML and text to PDF, partial
- [should] F057 convert: Scan to PDF (scanner), clipboard to PDF, blank PDF, partial
- [should] F022 edit: Erase text or whiteout, partial  (Review asked for 'better erase functions' (Trustpilot 4-star 2026-07-01). Theme T8.)
- [should] F021 edit: Replace, extract, delete an image; OCR inside an image, partial
- [should] F030 forms: Create and edit form fields (text, check, radio, combo, list, tab order), partial  (U08 asks whether 2.1.12 can create fields.)
- [should] F034 sign: Certificate digital signature, signature fields, timestamp, partial
- [should] F035 sign: Validate signatures and detect changes after signing, partial  (Enhanced has a Signatures panel; validation not confirmed.)
- [could] F016 annotate: Attach files and manage attachments, partial
- [could] F067 compare: Compare two PDFs (text differences, side by side), partial
- [could] F025 edit: Bates numbering, partial  (Legal niche.)
- [could] F026 edit: Spell check while editing, partial
- [could] F031 forms: Auto-detect form fields on a flat PDF, partial
- [could] F032 forms: Import or export form data, partial
- [could] F047 merge: Insert one file into another at a page or every N pages, partial
- [could] F009 view: Open ePub, CBZ/CBR, XPS, DjVu, partial  (Not a PDF-editor core; low priority.)
- [could] F007 view: Read aloud with offline Windows voices, partial
- [could] F008 view: Snapshot, magnifier, measure distance and area, partial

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
- Animated splash with a reduce-motion static version; Windows app icon
- Fully offline, no account, no ads, no telemetry, no paywall of any kind: User rule: no paywall at all (theme T4 confirmed). Hard constraint, not a feature to trade. | Driver pass3 (no sign-in/upgrade/trial wording) + OfflineTest + 0-connection idle check of the exe (build-log).
- Translate PDF text: Needs an online translation service. Excluded by user 2026-10-19.
```
