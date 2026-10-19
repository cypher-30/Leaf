# Leaf feature menu

Generated from `features.csv` (87 rows). **Scope chosen by the user on 2026-10-19: every must, should and could feature (81 selected) except the exclusions (F036, F055, F084, F085, F086, F087).** Evidence for every row is official documentation or product pages, so each row is `inferred`, not `seen`; the user's captures (`unknowns.md`) upgrade them. *Suggested* is only my original priority and no longer decides scope.

**To change scope:** edit the `selected` column in `features.csv` (yes/no) and set status `excluded` plus a reason for anything ruled out, then regenerate this file.

**Columns.** *Has in PDFgear*: yes / newer (only in 2.1.13 or later, so not in your installed 2.1.12) / no / unverified. *Has in PDFsam Enhanced*: yes means the user guide lists it. *Field*: other tools that have it. *Paid tier*: where the feature costs money in the sources read. *Effort*: S, M or L. *Licence*: engine or licence implication; AGPL or commercial needs your approval first.

**Paid tiers in PDFsam Enhanced.** Everything except View and Create needs at least Standard ($69 per user per year). The product page puts Annotate, Forms and Secure/Sign behind Pro ($89) and OCR behind Pro+OCR ($129), but the prices page lists the same features for all tiers. They disagree, so U12 asks which tier you have. In Leaf nothing is paid (your rule).

**Counts.** Must 32, should 29, could 26 (all rows, including excluded). Origin: 65 in PDFgear 2.1.12 or PDFsam Enhanced 7, 22 only in the field or Leaf's own.


## View and read

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F001 | Open and read PDFs with smooth scroll and zoom (fit page, fit width, actual size) | in | must | yes (2.1.12 reader) | yes (View, free with registration) |  | free in both | M | PDFium BSD/Apache |
| F002 | Page layouts: single, continuous, facing, facing-continuous, fullscreen | in | must | unverified (reading modes claimed) | yes |  | free in both | S |  |
| F003 | Thumbnails and bookmarks panels; zoom stays put on bookmark jump | in | must | yes | yes |  | free in both | S |  |
| F004 | Tabs for many open files, plus side-by-side or split view | in | should | no in 2.1.12; yes in 3.0.0 (tabs) | yes (side-by-side view) | PDF-XChange (tab groups, split view) | free in PDF-XChange | M |  |
| F005 | Search text, with search-and-replace inside the edit task | in | must | unverified | yes (Search, Search and Replace) |  | Replace likely Standard+ | S |  |
| F006 | Dark mode for the app and an optional dark page | in | must | yes (2.1.4) | unverified |  | free | S |  |
| F007 | Read aloud with offline Windows voices | in | could | yes (2.1.8) | no | Edge | free | M | Windows speech API |
| F008 | Snapshot, magnifier, measure distance and area | in | could | no | yes (snapshot, helpers and measurements) | PDF-XChange (measure, CSV export), Okular (magnifier), Preview (loupe) | Enhanced: Standard+ | M |  |
| F009 | Open ePub, CBZ/CBR, XPS, DjVu | in | could | no | yes (ePub, CBR, CBZ) | SumatraPDF (adds MOBI, DjVu, XPS, CHM) | free | M-L | engine dependent |
| F010 | Print with page range, copies, saved presets | in | must | yes (2.1.8 saved print settings) | yes |  | free in PDFgear | M |  |

## Annotate

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F011 | Highlight, underline, strikethrough | in | must | yes | yes (Pro per product page) |  | free in PDFgear | M | PDFBox annotations |
| F012 | Sticky notes and pop-up comments; notes list with filter and copy | in | must | yes (2.1.8 comment filtering) | yes |  | free in PDFgear | M |  |
| F013 | Draw (pencil) and shapes; Shift keeps aspect ratio | in | must | yes (shapes; pencil unverified) | yes | Preview (sketch with shape recognition) | free in PDFgear | M |  |
| F014 | Text box / typewriter | in | must | yes | yes (text edit) |  | free in PDFgear | S |  |
| F015 | Stamps: built-in, custom stamp manager, dynamic date stamp | in | should | yes (redesigned in 2.1.13) | yes | PDF-XChange (dynamic stamps need Plus) | free in PDFgear | M |  |
| F016 | Attach files and manage attachments | in | could | newer (2.1.13) | yes (Attachments) | Stirling (Manage Attachments) | free in newer PDFgear | S |  |
| F017 | Comment summary and export | in | could | no | unverified | PDF-XChange | unclear (XChange free/licensed per row not published) | S |  |
| F018 | Flatten annotations, with a plain explanation | in | should | yes (UI updated 2.1.13) | unverified | Smallpdf, Preview (print to PDF flattens) | free in PDFgear | S |  |

## Edit text and images

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F019 | Edit existing text in place (font, size, colour, alignment) without breaking the layout | in | must | yes (reviews say it reflows text) | yes (Standard+) | Acrobat, Foxit, PDF-XChange | Enhanced: Standard | L | ENGINE SPIKE REQUIRED |
| F020 | Add text and images; move, resize, crop, rotate objects | in | must | yes | yes |  | free in PDFgear | M |  |
| F021 | Replace, extract, delete an image; OCR inside an image | in | should | yes (2.1.4) | yes (image tools) |  | free in PDFgear | M |  |
| F022 | Erase text or whiteout | in | should | newer (2.1.13 Erase text) | yes (Whiteout) |  | free in newer PDFgear | M |  |
| F023 | Add or edit links | in | should | yes (Edit PDF page lists links) | yes |  | free in PDFgear | S |  |
| F024 | Watermark, header and footer, page numbers (add or remove) | in | should | unverified | yes (Standard+) | iLovePDF, Smallpdf | Enhanced: Standard | M |  |
| F025 | Bates numbering | in | could | no | yes | PDF-XChange | unclear in PDF-XChange; Enhanced: Standard+ (batch) | S |  |
| F026 | Spell check while editing | in | could | no | yes |  | paid-only in sources read | M | Hunspell (LGPL/MPL) to be checked |
| F027 | Edit table of contents (bookmarks): add, rename, reorder | in | should | yes (2.1.8 drag-reorder) | unverified | Stirling (Edit Table of Contents) | free in PDFgear | M |  |
| F028 | Document properties and metadata | in | should | yes (2.1.5) | yes |  | free in PDFgear | S |  |

## Forms

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F029 | Fill forms, with field highlighting | in | must | yes | yes |  | free in PDFgear | M | PDFBox AcroForm |
| F030 | Create and edit form fields (text, check, radio, combo, list, tab order) | in | should | unverified | yes (Pro per product page) | PDF-XChange Editor Plus | Enhanced: Pro; XChange: Plus | L |  |
| F031 | Auto-detect form fields on a flat PDF | in | could | no | yes (Quick Start) | Acrobat, Stirling (Auto Form Detection) | free in Stirling | L |  |
| F032 | Import or export form data | in | could | no | yes |  | paid-only in sources read | M |  |

## Sign

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F033 | Simple signature (draw, type, upload) placed on the page | in | must | yes | yes | Preview | free in PDFgear | M |  |
| F034 | Certificate digital signature, signature fields, timestamp | in | should | newer (2.1.13) | yes (Pro per product page) | Stirling | free in newer PDFgear | M-L | PDFBox + BouncyCastle (MIT) |
| F035 | Validate signatures and detect changes after signing | in | should | unverified | unverified | Okular, Stirling | free elsewhere | M |  |
| F036 | Request signatures from others (eSign service) | OUT | could | newer (2.1.16 to 2.1.20) | no |  | online service | L | needs a server |

## Organise pages

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F037 | Thumbnail grid: reorder, rotate, delete, extract, insert, duplicate | in | must | yes | yes |  | free in PDFgear and Basic | M | PDFBox |
| F038 | Replace pages; reverse page order | in | should | unverified | yes |  | paid-only in sources read (Stirling reorder not checked) | S |  |
| F039 | Crop with page preview (multi-page); resize pages; margins | in | should | yes (crop); newer (resize, multi-page crop) | yes |  | free in PDFgear | M |  |
| F040 | Insert blank page; page background | in | should | yes (2.1.8 blank PDF) | yes |  | free in PDFgear | S |  |
| F041 | Right-click menu on pages and thumbnails | in | must | yes (2.1.10) | unverified |  | free | S |  |
| F042 | Remove blank pages; auto-rotate | in | could | no | no | Stirling | free | M |  |
| F043 | N-up layout, booklet imposition, one large page | in | could | no | no | Stirling | free | M |  |

## Merge

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F044 | Merge files with drag to reorder and page ranges per file | in | must | yes | yes |  | free in PDFgear and Basic | M |  |
| F045 | Merge options: table of contents, normalise page size, footer, flatten forms | in | should | no | no (Basic only) | PDFsam Basic | free (Basic) | M |  |
| F046 | Mix / alternate pages from two files (double-sided scans) | in | should | no | no (Basic only) | PDFsam Basic | free (Basic) | S |  |
| F047 | Insert one file into another at a page or every N pages | in | could | unverified | yes | PDFsam Basic (insert multiple times) | free (Basic) | S |  |
| F048 | Overlay one PDF on another | in | could | no | no | Stirling | free | M |  |

## Split

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F049 | Split by range, every N pages, every page, even/odd, after given pages | in | must | yes (custom and fixed range) | unverified | PDFsam Basic | free in PDFgear and Basic | S |  |
| F050 | Split by bookmark level (with regex) and by size | in | should | no | no (Basic) | PDFsam Basic, Sejda | free (Basic) | M |  |
| F051 | Split by text found on the page | in | could | no | no | Sejda | free tier limited (3 tasks/day) | M |  |
| F052 | Output file-name templates | in | should | no | no (Basic and Visual) | PDFsam Basic | free (Basic) | S |  |

## Convert

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F053 | PDF to images (PNG, JPG) and images to PDF | in | must | yes (redesigned 2.1.13) | yes |  | free in PDFgear | S |  |
| F054 | PDF to TXT, Markdown, HTML, RTF | in | should | yes (RTF, HTML, XML, TXT) | yes | iLovePDF (Markdown) | free in PDFgear | M |  |
| F055 | PDF to Word, Excel, PowerPoint with good fidelity | OUT | should | yes | yes (Standard+) |  | free in PDFgear | L | fidelity needs a heavy engine; licence check |
| F056 | Office, HTML and text to PDF | in | should | yes (creator) | yes (Create, free) | Smallpdf, iLovePDF | free in both | M | LibreOffice headless (MPL) as optional external tool |
| F057 | Scan to PDF (scanner), clipboard to PDF, blank PDF | in | should | yes (scanner improved 2.1.13) | yes |  | free in both | M | Windows WIA |
| F058 | PDF to PDF/A (archive) | in | could | no | yes | iLovePDF, PDF-XChange (PDF/A, PDF/X) | Enhanced: Standard | M-L | Ghostscript is AGPL; PDFBox validates only |

## Compress

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F059 | Compress with presets, fully offline | in | must | yes (Hyper Compressor, batch) | yes | Sejda, iLovePDF | free in PDFgear | M | own code or Ghostscript (AGPL) |
| F060 | Repair a broken PDF; linearise (fast web view) | in | could | no | unverified (Save Optimized) | Stirling, iLovePDF | free | S | qpdf Apache-2.0 |
| F061 | Grayscale; adjust or invert colours | in | could | no | no | Sejda, Stirling | free | M |  |

## OCR

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F062 | OCR a scan into a searchable PDF (local, many languages) | in | should | newer (2.1.13); image text earlier | yes (Pro+OCR $129) | PDF-XChange, Sejda | Enhanced: Pro+OCR | M-L | Tesseract Apache-2.0 |
| F063 | OCR a selected region; copy text from an image | in | could | yes (image OCR) | yes (External Image) | PDF-XChange | unclear | M |  |

## Protect, redact, clean

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F064 | Password to open, permissions; remove password (known password) | in | must | unverified (web tools list Protect) | yes (Pro per product page) | all field tools | Enhanced: Pro | S | PDFBox |
| F065 | True redaction (text, area, search-and-redact) | in | should | newer (2.1.13) | yes (Pro) | Preview, Acrobat, Foxit | free in newer PDFgear | L | content-stream removal; verify text is gone |
| F066 | Sanitise: remove metadata, JavaScript, hidden layers, with plain explanation | in | should | no | yes | Stirling | free in Stirling | M |  |

## Compare

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F067 | Compare two PDFs (text differences, side by side) | in | could | no | yes (Pro) | PDF-XChange Plus, iLovePDF, Stirling | free in Stirling | L |  |

## Batch and automation

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F068 | Batch queue with progress, results, open folder | in | must | yes (batch compress, convert) | yes (Batch feature) |  | free in PDFgear | M |  |
| F069 | Batch actions: watermark, header, Bates, password, OCR, compress, convert | in | should | unverified | yes |  | Enhanced: tier unclear | M |  |
| F070 | Saved workflows (chain tools, run on a folder) | in | could | no | no | iLovePDF, Stirling, Acrobat Action Wizard | iLovePDF: Premium; Stirling free | M |  |

## Accessibility

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F071 | App accessibility: keyboard everywhere, focus rings, screen-reader labels, 150% scale | in | must | n/a | n/a |  | free | M |  |
| F072 | PDF accessibility checker and tagging (PDF/UA) | in | could | no | no | Acrobat, Nitro | paid-only in sources read | L |  |

## App-wide experience (Leaf's own)

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F073 | Task-first Home with recent files and drag-and-drop | in | must | n/a | n/a |  | free | M |  |
| F074 | Command palette (Ctrl+K) for tools, recent files, pages, settings | in | must | no | no | SumatraPDF (Ctrl+K, prefix modes) | free | M |  |
| F075 | One adaptive right-hand panel per task | in | must | n/a | n/a |  | free | M |  |
| F076 | Undo and redo everywhere | in | must | unverified | unverified |  | free | M-L |  |
| F077 | Explicit Save vs Save as a copy, with a summary of changes | in | must | n/a | n/a | Preview (export keeps vs print flattens) | free | M |  |
| F078 | Autosave and crash recovery so work is never lost | in | must | partial (file recovery fix 2.1.4) | unverified |  | free | M |  |
| F079 | Plain names plus one-line explanations and jargon tooltips | in | must | partial (tool tips 2.1.10) | unverified |  | free | S |  |
| F080 | Settings: theme System/Light/Dark, language, defaults, keyboard shortcuts list | in | must | yes (File menu and settings 2.1.13) | yes (Options, hot keys) |  | free | S |  |
| F081 | Animated splash with a reduce-motion static version; Windows app icon | in | should | n/a | n/a |  | free | S | Claude Design assets |
| F082 | Fully offline, no account, no ads, no telemetry, no paywall of any kind | in | must | partial (processed locally; AI online) | no (account and tiers) |  | free | S |  |
| F083 | Register as the default PDF app on Windows | in | should | unverified | yes (Change Default Association) |  | free | S |  |
| F087 | Accounts, sign-in and registration | OUT | could | no | yes (Create Account / Sign In) |  | n/a | S |  |

## AI and translation (excluded)

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F084 | AI chat, summaries and rewrite of PDF content | OUT | could | yes (Copilot, online GPT) | no | Foxit, PDF-XChange (own key), Smallpdf, Xodo | online, costs money | L |  |
| F085 | Translate PDF text | OUT | could | newer (2.1.13) | no | iLovePDF, Smallpdf | online service | L |  |

## Cloud connectors (excluded)

| id | feature | scope | suggested | has in PDFgear | has in PDFsam Enhanced | field | paid tier | effort | licence / note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F086 | Cloud connectors (Evernote, SharePoint) | OUT | could | no | yes (Connect feature) |  | accounts needed | M |  |

## Excluded by the user (2026-10-19)

- F084 AI chat, summaries and rewrite; F085 translate (online, costs money, reviewers distrust it).
- F086 cloud connectors; F087 accounts and sign-in.
- F036 request signatures from others (needs a server).
- F055 high-fidelity PDF to Word/Excel/PowerPoint. This conflicts with confirmed theme T6 (bad conversion) and with the design, which shows Convert to Word; see `design-gap.md`.
- Mobile scanner and other phone-only features: phone phase.
