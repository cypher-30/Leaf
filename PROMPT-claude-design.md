# Prompt for Claude Design

Create a new Claude Design project called **Leaf Brand** and paste everything below the line. Do the brand first (Part 1), then the mockups (Part 2). Export the files listed at the end and keep them: the build session reads the tokens and assets.

---

I am designing **Leaf**, my own PDF editor for Windows (a phone version follows later). It replaces two apps I use today and find confusing and dated. My goal is an app that looks calm and modern and that anyone understands in seconds without a manual. Please design the brand and the screens.

## About the product
Leaf opens, reads, annotates, edits text and images in, fills, signs, protects, merges, splits, reorders, converts, compresses and OCRs PDFs. It is a full-featured editor, so the design problem is making many tools feel simple. Personal use, one person, offline-first, no accounts, no ads, no upsell screens.

## What I dislike about the apps I use now (design against this)
- A jungle of tools: ribbons and menus with dozens of unlabelled icons, so I cannot find anything.
- Unclear names (jargon like "flatten", "linearize", "sanitize") with no explanation.
- Different tools behave differently for the same job (merge, split and organise look unrelated).
- It is unclear whether Save changes the original or makes a copy.
- Dated, cluttered, grey-on-grey look.

## Understandability principles (these matter more than decoration)
1. **Task first.** The home screen asks "What do you want to do?" and shows plain-verb tasks (Read, Edit text, Add notes, Fill and sign, Organise pages, Merge, Split, Convert, Compress, Protect, Scan to text). Tools appear only once a task is chosen.
2. **One panel that adapts.** A single right-hand panel changes to the chosen task; the page stays centre stage. No floating toolbars everywhere.
3. **Plain labels plus a one-line description** for every tool, with a small before/after preview where it helps. Jargon gets a hover explanation.
4. **Always say what will happen**: "Save" vs "Save as a copy" is explicit, with a visible summary of changes ("3 pages rotated, 1 signature added") before anything is written.
5. **Undo everywhere**, visible progress for long jobs, and friendly empty and error states that say what to do next.
6. **A command palette** (Ctrl+K) to find any tool by typing, with its keyboard shortcut shown.
7. Progressive disclosure: simple by default, an "Advanced" fold for rare options.

## Part 1: brand
- **Name:** Leaf. Concept to explore: a leaf that is also a folded page corner (a "dog-ear"), suggesting a sheet of paper and something light and fresh. Give me 3 distinct logo directions, then develop my pick. Original shapes only.
- **Do not resemble** Adobe Acrobat's red, PDFgear, or PDFsam (I have the latter two installed, so I will compare). No gears, no red-and-white page-with-ribbon clichés.
- **Mood:** calm, trustworthy, quick, quietly friendly. Not corporate, not playful-childish.
- **Colour:** I want a fresh leaf-derived accent on warm, paper-like neutrals, plus a dark theme. Propose the palette; every text and UI pair must meet WCAG AA (4.5:1 body, 3:1 large text and UI borders) in both light and dark.
- **Type:** pick a free, openly licensed font pair (Google Fonts) with a clear scale for a dense desktop app. Tell me the licence.
- **Logo deliverables:** symbol, wordmark, horizontal and stacked lockups, one-colour and on-dark versions, as SVG. A **Windows app icon** that stays legible at 16, 24, 32, 48, 64, 128 and 256 px (simplify the detail at small sizes and show me those sizes side by side). Also a simple **adaptive-icon foreground** (kept inside the central 66 of 108 units) for the future phone app.
- **Animated splash:** about 1.2 to 1.8 seconds. Storyboard it frame by frame with timings and easing: for example the page draws in, the corner folds into a leaf, the stem grows, the wordmark fades up, then it hands off to the Home screen. It must also have a calm static version for people who turn animation off (reduce motion). Describe each element as simple vector shapes and motion curves so it can be rebuilt in Jetpack Compose, not as video.
- **Design tokens** as a table I can paste into JSON, with these role names for light and dark: `bg`, `surface`, `border`, `border-input`, `text`, `text-muted`, `accent`, `on-accent`, `danger`, `success`; then type scale (size, line height, weight), spacing scale, corner radii, shadows, and motion (durations and easing).

## Part 2: mockups (Windows, 1440 x 900, light and dark)
Make these screens, all using the same design language:
1. **Home** ("What do you want to do?"): task cards, drag-and-drop area, recent files with thumbnails.
2. **Reader**: page thumbnails on the left, the page centre, an adaptive right panel, minimal top bar, zoom, search, page number.
3. **Edit text and images** on the page, with on-canvas handles and the right panel showing font, size and colour.
4. **Add notes**: highlight, underline, comment, draw, shapes, stamps; notes list in the panel.
5. **Organise pages**: a thumbnail grid with drag to reorder, rotate, delete, extract, insert; a clear "N pages selected" bar.
6. **Merge**: file list with drag to reorder, per-file page ranges, output summary, one clear primary button.
7. **Split**: choose how (every N pages, by ranges, by bookmarks, by size) with a live preview of the resulting files.
8. **Fill and sign**: highlighted form fields, and a signature dialog (draw, type, upload).
9. **Protect**: password, permissions, redact, with plain-language explanations.
10. **Batch and progress**: queue of jobs with progress, results and "open folder".
11. **Command palette** over the app.
12. **Settings** with Theme: System / Light / Dark.
13. **Empty, error and first-run** states (including a short skippable tour).
14. Three **phone-sized** frames (Home, Reader, Organise) as a future direction only; do not over-invest.

For each screen, annotate in a few words how it applies the understandability principles above.

## Constraints
- Everything original: no copying of any existing PDF app's layout, icons, wording or colours.
- Icons from an openly licensed set (for example Material Symbols or Lucide) or drawn fresh; state which.
- Desktop density: comfortable at 100% scale on a 14-inch laptop, usable at 150% scale, keyboard-friendly, visible focus rings.
- Write all interface text in plain, friendly English, verbs on buttons.

## Export checklist (so I can hand it to the build)
Logo and icon SVGs; the icon-size sheet; the splash storyboard with a timing table; the token table (light and dark); the type scale; a component sheet (buttons, inputs, cards, tabs, side panel, dialog, toast, thumbnail grid, progress bar, tooltip) with every state; and the 14 mockups.
