# Design gap list: what Leaf Design does not show yet

Checked 2026-10-19 against the Claude Design project "Leaf Design" (https://claude.ai/design/p/5024848f-94ba-44df-aa93-6ee649c9db81): `Leaf Screens.dc.html` (14 screens, light and dark), `Leaf Components.dc.html`, `Leaf Brand.dc.html`, `assets/tokens.json` and 11 SVG assets. Scope: the 81 selected features in `features.csv` (every must, should and could except the exclusions).

**Result: 18 covered, 20 partly covered, 43 missing** (of 81). Among the 32 must-haves: 17 covered, 9 partly, 6 missing.

What the design already does well: task-first Home, one adaptive right panel, explicit Save vs Save as a copy with a change summary, undo with named actions, a command palette with synonyms, live previews for Merge and Split, honest empty / error / first-run states, and contrast-checked light and dark palettes. Everything below is about **what is not drawn yet**, not about what is wrong.

## 1. Conflict to resolve first

- **Convert to Word is drawn, but F055 is excluded.** The Home card says "Turn a PDF into Word, images or text, and back." and screen 10 shows a batch job "Convert to Word · 5 files". Either bring F055 back (needs a heavy or paid engine, and it fixes confirmed theme T6), or change that copy to "images and text" and drop the Word job. Decide before the Convert screen is designed.

## 2. Must-haves still missing or partial in the design

| id | feature | status | add to the design |
| --- | --- | --- | --- |
| F002 | Page layouts: single, continuous, facing, facing-continuous, fullscreen | missing | Page layout switch: single, continuous, facing, fullscreen. Add to Reader top bar or a View menu. |
| F010 | Print with page range, copies, saved presets | missing | Print dialog: printer, page range, copies, scale, saved presets, preview. |
| F041 | Right-click menu on pages and thumbnails | missing | Context menus: right-click on a page, a thumbnail, selected text and an object, with shortcuts shown. |
| F053 | PDF to images (PNG, JPG) and images to PDF | missing | Convert screen: PDF to images, images to PDF (page size, quality, order). Only a task card exists. |
| F059 | Compress with presets, fully offline | missing | Compress screen: size presets (small, balanced, best quality), estimated size before and after, before/after preview. Only a card and a batch job row exist. |
| F078 | Autosave and crash recovery so work is never lost | missing | Recovery: 'Leaf closed unexpectedly, recover your changes?' dialog and a 'recovered' badge; autosave indicator. |
| F005 | Search text, with search-and-replace inside the edit task | partly | Search-and-replace field in the Edit text panel. |
| F006 | Dark mode for the app and an optional dark page | partly | Optional dark page (invert/tint the paper) toggle in the Reader. |
| F011 | Highlight, underline, strikethrough | partly | Strikethrough tool (and the shortcut letter). |
| F012 | Sticky notes and pop-up comments; notes list with filter and copy | partly | Filter notes by type, copy a note's text, reply / edit comment popup, delete note. |
| F019 | Edit existing text in place (font, size, colour, alignment) without breaking the layout | partly | Edge states: font not available (substitute shown), long paragraph reflow warning, text box overflow, mixed fonts in a selection, Cyrillic / non-Latin text. |
| F020 | Add text and images; move, resize, crop, rotate objects | partly | On-canvas handles for resize, crop, rotate, delete and duplicate of text boxes and images; layering (forward/back); alignment guides. |
| F064 | Password to open, permissions; remove password (known password) | partly | Remove or change a password; owner vs open password wording. |
| F071 | App accessibility: keyboard everywhere, focus rings, screen-reader labels, 150% scale | partly | Screen-reader labels, a mockup at 150% display scale, high-contrast / forced-colours check, reduced-motion states for every animation. |
| F080 | Settings: theme System/Light/Dark, language, defaults, keyboard shortcuts list | partly | Pages not drawn: Signatures, Keyboard shortcuts (searchable list, rebind), Privacy, About, Language, default folders, default zoom. |

## 3. New screens to design (grouped so one screen covers several features)

| screen | covers | what it needs |
| --- | --- | --- |
| Convert | F053 F054 F056 F058 (F061) | From-PDF and to-PDF tabs, format picker with a one-line description each, page range, quality, output folder, before/after summary. |
| Compress | F059 F061 F060 | Three plain presets, estimated size, before/after preview, 'keep original' note, batch entry. |
| Scan to text (OCR) | F062 F063 | Language picker, pages, result preview, progress, 'searchable' confirmation. |
| Print | F010 | Windows-style print dialog in Leaf's design language with preview. |
| Add to every page | F024 F025 | Watermark, header, footer, page numbers, Bates; live preview; remove. |
| Page tools | F038 F039 F040 F042 F043 | Crop / resize / margins, background, replace and reverse, tidy up (blank pages, auto-rotate), layout (N-up, booklet). |
| Mix and overlay | F046 F047 F048 | Two-file interleave with a drawn result order; insert-at-page; overlay. |
| Form builder and form data | F030 F031 F032 | Field palette, field properties, tab order, find-fields review, import/export. |
| Certificate signing and checking | F034 F035 | Certificate picker, appearance, timestamp, validity panel and page badge. |
| Document info and contents editor | F027 F028 | Properties form; draggable Contents tree. |
| Compare | F067 | Two-pane diff with change list. |
| Batch builder and workflows | F069 F070 | Action, files/folder, options, output, save as workflow, run. |
| Accessibility check | F072 | Findings list with fixes. |
| Redact and clean, extended | F065 F066 | Search-and-redact by pattern, matches list, hidden-data report. |
| Read aloud, snapshot, measure, attachments | F007 F008 F016 F017 | Small panels or toolbars inside the Reader. |
| Recovery and default-app prompts | F078 F083 | Crash recovery dialog; 'make Leaf your PDF app' prompt. |
| Settings, remaining pages | F080 (F082) | Signatures, Keyboard shortcuts (search and rebind), Privacy, About, Language, defaults. |
| Tabs and context menus | F004 F041 F002 | Document tab strip and split view; right-click menus for page, thumbnail, text, object; page-layout switch. |

## 4. Components the sheet does not have yet

Present: buttons (primary, secondary, quiet, danger, every state), text input, task card, tabs, segmented control, checkbox / radio / toggle, tooltip, toast (success, error), page thumbnail, progress bar, side panel, save-summary dialog.

Missing: **context menu**, **drop-down / select**, **slider** (zoom, quality), **document tab strip**, **list row** (files, notes, matches), **inline banner** (warning / info), **badge / chip** (signed, recovered, locked), **stepper** (scan, builder), **tree** (contents editor), **number stepper**, **colour picker** (ink, text), **table** (properties, findings), **scrollbar** style, **search field with results**. Also the **drag-and-drop overlay** for the whole window and a **loading / large-file** state for the Reader.

## 5. Token gaps (for the Compose theme)

`assets/tokens.json` defines the ten required roles plus type, space, radius, shadow, motion and focus, and **all 13 colour pairs pass WCAG AA in both light and dark** (checked here with `contrast.py`). But the pages use colours that are not in `tokens.json`: disabled, disabled background, accent hover, accent pressed, accent soft (tint), hover, pressed, danger soft, canvas, leaf (symbol light green), page, page text, page muted, search highlight, selection and scrim. They are in `replica/design/tokens.json` under `extra`, copied from the page code. **Ask Claude Design to add them to `tokens.json` as named roles, light and dark.** The file also needs a document-page rule: document text is Georgia on a white page in both themes.

## 6. Per-feature coverage (all 81 selected features)

C = covered, P = partly, M = missing.


### View and read

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F001 | Open and read PDFs with smooth scroll and zoom (fit page, fit width, actual size) | must | C | 02 Reader: zoom in/out, Fit width, page x of 12. |  |
| F002 | Page layouts: single, continuous, facing, facing-continuous, fullscreen | must | M |  | Page layout switch: single, continuous, facing, fullscreen. Add to Reader top bar or a View menu. |
| F003 | Thumbnails and bookmarks panels; zoom stays put on bookmark jump | must | C | 02 Reader: thumbnails left, Contents panel right. |  |
| F004 | Tabs for many open files, plus side-by-side or split view | should | M |  | Tab strip for several open files, plus a split / side-by-side view. |
| F005 | Search text, with search-and-replace inside the edit task | must | P | 02 Reader: 'Find in this document' with hits list. | Search-and-replace field in the Edit text panel. |
| F006 | Dark mode for the app and an optional dark page | must | P | Every screen is shown in light and dark; 12 Settings has the theme picker. | Optional dark page (invert/tint the paper) toggle in the Reader. |
| F007 | Read aloud with offline Windows voices | could | M |  | Read aloud: play/pause, voice, speed, highlight of the spoken line. |
| F008 | Snapshot, magnifier, measure distance and area | could | M |  | Snapshot (copy area as image), magnifier, and a measure tool (distance, area) with a result readout. |
| F009 | Open ePub, CBZ/CBR, XPS, DjVu | could | M |  | Opening ePub / CBZ / XPS / DjVu: file-type note on Home drop zone and a reader state for books. Low priority ('could'). |
| F010 | Print with page range, copies, saved presets | must | M |  | Print dialog: printer, page range, copies, scale, saved presets, preview. |

### Annotate

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F011 | Highlight, underline, strikethrough | must | P | 04 Add notes: Highlight and Underline. | Strikethrough tool (and the shortcut letter). |
| F012 | Sticky notes and pop-up comments; notes list with filter and copy | must | P | 04 Add notes: Comment tool; 'Notes in this document' list, click to jump. | Filter notes by type, copy a note's text, reply / edit comment popup, delete note. |
| F013 | Draw (pencil) and shapes; Shift keeps aspect ratio | must | C | 04 Add notes: Draw, Shapes, six ink colours. | (Optional: line thickness and shape picker states.) |
| F014 | Text box / typewriter | must | C | 03 Edit text and images: Add text. |  |
| F015 | Stamps: built-in, custom stamp manager, dynamic date stamp | should | P | 04 Add notes: Stamp tool; 'Reviewed' stamp in list. | Stamp picker, custom stamp manager (create, rename, delete), dynamic date stamp. |
| F016 | Attach files and manage attachments | could | M |  | Attach a file; list of attachments with open / save / remove (a panel tab in the Reader). |
| F017 | Comment summary and export | could | M |  | Comment summary and export (list all notes, export to file). |
| F018 | Flatten annotations, with a plain explanation | should | P | 11 Command palette: 'Merge notes into the page' command. | A visible place: option on Save / Export dialog 'Make notes permanent' with a plain explanation. |

### Edit text and images

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F019 | Edit existing text in place (font, size, colour, alignment) without breaking the layout | must | P | 03 Edit text and images: font, size, colour, bold/italic/underline, align, 'Matched to the font already in this PDF', Undo text change. | Edge states: font not available (substitute shown), long paragraph reflow warning, text box overflow, mixed fonts in a selection, Cyrillic / non-Latin text. |
| F020 | Add text and images; move, resize, crop, rotate objects | must | P | 03 Edit text and images: Add image, image moved. | On-canvas handles for resize, crop, rotate, delete and duplicate of text boxes and images; layering (forward/back); alignment guides. |
| F021 | Replace, extract, delete an image; OCR inside an image | should | M |  | Image object menu: replace, extract, delete, 'read the text in this image' (OCR). |
| F022 | Erase text or whiteout | should | M |  | Erase / whiteout tool with a clear 'covers, does not delete' note (contrast with Black out in Protect). |
| F023 | Add or edit links | should | M |  | Add or edit a link: page link, web link, link to a page in this file. |
| F024 | Watermark, header and footer, page numbers (add or remove) | should | M |  | 'Add to every page' panel: watermark, header, footer, page numbers, with a live preview and a remove option. |
| F025 | Bates numbering | could | M |  | Bates numbering inside the 'Add to every page' panel (prefix, start, digits). |
| F026 | Spell check while editing | could | M |  | Spell check while editing: underline, suggestion popup, language. |
| F027 | Edit table of contents (bookmarks): add, rename, reorder | should | M |  | Edit the Contents (bookmarks): add, rename, drag to reorder, nest, delete. Today Contents is read-only. |
| F028 | Document properties and metadata | should | M |  | Document properties: title, author, subject, keywords, size, creation date; edit and save. |

### Forms

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F029 | Fill forms, with field highlighting | must | C | 08 Fill and sign: tinted fields, '5 of 7 filled', Tab to next field. |  |
| F030 | Create and edit form fields (text, check, radio, combo, list, tab order) | should | M |  | Form builder: add text, check, radio, drop-down, list, button; field properties; tab order. |
| F031 | Auto-detect form fields on a flat PDF | could | M |  | 'Find the fields for me' on a flat form, with a review step before accepting. |
| F032 | Import or export form data | could | M |  | Import / export form data (values to a file and back). |

### Sign

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F033 | Simple signature (draw, type, upload) placed on the page | must | C | 08 Fill and sign: signature dialog with draw / type / upload, remembered on this PC. |  |
| F034 | Certificate digital signature, signature fields, timestamp | should | M |  | Certificate signature: choose a certificate, reason, location, appearance, optional timestamp; signature field placement. |
| F035 | Validate signatures and detect changes after signing | should | M |  | Signature validity: badge on the page and a panel saying signed by, when, and 'changed after signing'. |

### Organise pages

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F037 | Thumbnail grid: reorder, rotate, delete, extract, insert, duplicate | must | C | 05 Organise pages: grid, drag reorder, 'N pages selected' bar, rotate, extract, duplicate, delete, change list. |  |
| F038 | Replace pages; reverse page order | should | M |  | Replace pages with pages from another file; reverse order. |
| F039 | Crop with page preview (multi-page); resize pages; margins | should | M |  | Crop (with preview, multi-page), resize page, margins. |
| F040 | Insert blank page; page background | should | P | 05 Organise pages: Insert pages (blank or from another PDF) described. | Insert dialog itself; page background colour / image. |
| F041 | Right-click menu on pages and thumbnails | must | M |  | Context menus: right-click on a page, a thumbnail, selected text and an object, with shortcuts shown. |
| F042 | Remove blank pages; auto-rotate | could | M |  | Remove blank pages and auto-rotate (a 'Tidy up' action with a found-pages preview). |
| F043 | N-up layout, booklet imposition, one large page | could | M |  | N-up layout, booklet, one large page (a 'Layout' tool with preview). |

### Merge

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F044 | Merge files with drag to reorder and page ranges per file | must | C | 06 Merge: file list, drag order, per-file page range, summary, one primary button. |  |
| F045 | Merge options: table of contents, normalise page size, footer, flatten forms | should | P | 06 Merge: 'Add a bookmark for each file'; Advanced: keep form fields, page labels. | Options still missing: table of contents page, same page size for all, footer, flatten forms. |
| F046 | Mix / alternate pages from two files (double-sided scans) | should | M |  | Mix / alternate pages from two files (for double-sided scans), with a clear picture of the result order. |
| F047 | Insert one file into another at a page or every N pages | could | P | 05 Organise pages: Insert pages from another PDF mentioned. | Insert-file-at-page dialog; insert every N pages. |
| F048 | Overlay one PDF on another | could | M |  | Overlay one PDF on another (letterhead / template) with a preview. |

### Split

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F049 | Split by range, every N pages, every page, even/odd, after given pages | must | C | 07 Split: every N pages, by page ranges; live file preview. | (Minor: every page, even/odd, after given pages as presets.) |
| F050 | Split by bookmark level (with regex) and by size | should | P | 07 Split: by bookmarks, by file size modes exist. | Controls for those modes: bookmark level and name filter, size unit; only 'Every few pages' is drawn in detail. |
| F051 | Split by text found on the page | could | M |  | Split where a given text appears (e.g. 'Invoice no.') with matched pages listed. |
| F052 | Output file-name templates | should | M |  | Output name template with tokens and example result; save-in folder. |

### Convert

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F053 | PDF to images (PNG, JPG) and images to PDF | must | M |  | Convert screen: PDF to images, images to PDF (page size, quality, order). Only a task card exists. |
| F054 | PDF to TXT, Markdown, HTML, RTF | should | M |  | Convert to text, Markdown, HTML, RTF (same Convert screen). |
| F056 | Office, HTML and text to PDF | should | M |  | Office / HTML / text to PDF (same Convert screen, other direction). |
| F057 | Scan to PDF (scanner), clipboard to PDF, blank PDF | should | P | 13 Empty state: 'Scan with camera or scanner' button. | Scan flow: choose scanner, colour/DPI, add pages, done; clipboard to PDF; new blank PDF. |
| F058 | PDF to PDF/A (archive) | could | M |  | Archive format (PDF/A) option with a plain explanation, in Convert or Save as. |

### Compress

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F059 | Compress with presets, fully offline | must | M |  | Compress screen: size presets (small, balanced, best quality), estimated size before and after, before/after preview. Only a card and a batch job row exist. |
| F060 | Repair a broken PDF; linearise (fast web view) | could | P | 13 Error state: 'This file is damaged' with Try repair. | 'Make it open faster on the web' (linearise) as an option. |
| F061 | Grayscale; adjust or invert colours | could | M |  | Black-and-white / grayscale and colour adjust options (in Compress or Convert). |

### OCR

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F062 | OCR a scan into a searchable PDF (local, many languages) | should | M |  | Scan to text screen: languages, pages, 'searchable' result, progress. Only a card and a batch job row exist. |
| F063 | OCR a selected region; copy text from an image | could | M |  | Read the text in a selected area / copy text from an image. |

### Protect, redact, clean

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F064 | Password to open, permissions; remove password (known password) | must | P | 09 Protect: password to open (strength note), permissions in plain sentences, 'Enter password' for opening. | Remove or change a password; owner vs open password wording. |
| F065 | True redaction (text, area, search-and-redact) | should | P | 09 Protect: 'Black out private details', select text or drag a box, 'deleted, not covered'. | Search-and-redact by pattern (emails, numbers, a word list), list of matches, apply-all, review before applying. |
| F066 | Sanitise: remove metadata, JavaScript, hidden layers, with plain explanation | should | P | 09 Protect: 'Also remove hidden data' checkbox. | A report of what was found and removed (metadata, comments, hidden text, JavaScript) before applying. |

### Compare

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F067 | Compare two PDFs (text differences, side by side) | could | M |  | Compare two PDFs: pick files, side-by-side with differences marked, list of changes. |

### Batch

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F068 | Batch queue with progress, results, open folder | must | C | 10 Batch and progress: queue, progress, time left, Cancel, Open folder, failure reason. |  |
| F069 | Batch actions: watermark, header, Bates, password, OCR, compress, convert | should | P | 10 Batch: 'New batch job' button. | The builder: choose the action, add files / a folder, options, output folder, start. |
| F070 | Saved workflows (chain tools, run on a folder) | could | M |  | Saved workflows: chain tools, name, run on a folder, edit and delete. |

### Accessibility

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F071 | App accessibility: keyboard everywhere, focus rings, screen-reader labels, 150% scale | must | P | Components page: 2 px focus ring, keyboard hints, shortcuts in tooltips. | Screen-reader labels, a mockup at 150% display scale, high-contrast / forced-colours check, reduced-motion states for every animation. |
| F072 | PDF accessibility checker and tagging (PDF/UA) | could | M |  | PDF accessibility check: findings list (missing tags, alt text, reading order) with 'fix' actions. |

### App-wide

| id | feature | pri | design | where it is shown | what to add |
| --- | --- | --- | --- | --- | --- |
| F073 | Task-first Home with recent files and drag-and-drop | must | C | 01 Home: 11 plain-verb task cards, drop zone, recent files with thumbnails. |  |
| F074 | Command palette (Ctrl+K) for tools, recent files, pages, settings | must | C | 11 Command palette (Ctrl K) with synonyms, shortcuts and help entries. |  |
| F075 | One adaptive right-hand panel per task | must | C | Every task screen uses the single right-hand adaptive panel. |  |
| F076 | Undo and redo everywhere | must | C | Undo / redo with named last action on 03 and 04. |  |
| F077 | Explicit Save vs Save as a copy, with a summary of changes | must | C | Components: 'Save your changes?' summary dialog; 12 Settings 'When I press Save'. |  |
| F078 | Autosave and crash recovery so work is never lost | must | M |  | Recovery: 'Leaf closed unexpectedly, recover your changes?' dialog and a 'recovered' badge; autosave indicator. |
| F079 | Plain names plus one-line explanations and jargon tooltips | must | C | Plain labels with one-line descriptions on cards and tools; hover explanations in the palette. |  |
| F080 | Settings: theme System/Light/Dark, language, defaults, keyboard shortcuts list | must | P | 12 Settings: nav lists Appearance, Saving, Signatures, Keyboard shortcuts, Privacy, About; Appearance and Saving are drawn. | Pages not drawn: Signatures, Keyboard shortcuts (searchable list, rebind), Privacy, About, Language, default folders, default zoom. |
| F081 | Animated splash with a reduce-motion static version; Windows app icon | should | C | Brand page: splash storyboard, timing table, reduced-motion version, icon sizes. |  |
| F082 | Fully offline, no account, no ads, no telemetry, no paywall of any kind | must | C | 'Kept on this PC only', 'Stored only on this PC'; no account, ad or upsell anywhere. | (A Privacy page would state it once: see F080.) |
| F083 | Register as the default PDF app on Windows | should | M |  | Setting / first-run prompt 'Make Leaf your PDF app' with a plain explanation. |

## 7. Excluded features: nothing to design

F036 request signatures, F055 high-fidelity Word/Excel/PowerPoint conversion (see section 1), F084 AI chat, F085 translate, F086 cloud connectors, F087 accounts. Make sure none of them appears in the design (the Convert-to-Word copy above is the only conflict found).

