# Leaf on Windows: design guide (2026-11-22)

The desktop counterpart of Apple's Human Interface Guidelines or Google's Material: what Microsoft asks of a Windows 11 app, what two apps people find pleasant (Chrome reading a PDF, Word) do, and what that means for Leaf. Sources are linked; anything not from a source is marked as Leaf's own decision or observation.

## 1. Windows 11 principles (Microsoft)
- **Effortless and calm.** "Windows 11 is faster and more intuitive. It's easy to do what I want, with focus and precision." Calm means less on screen at once, soft contrast, content first. ([Design principles](https://learn.microsoft.com/en-gb/windows/apps/design/signature-experiences/design-principles))
- **Coherent geometry.** Rounded corners make the whole system feel like one piece. ([Geometry](https://learn.microsoft.com/en-us/windows/apps/design/signature-experiences/geometry))

## 2. The concrete rules
| Topic | Rule | Source |
| --- | --- | --- |
| Spacing | Every size, margin and position a multiple of **4 epx** (effective pixels, i.e. dp). Gutters **12 epx** under 640 epx wide, **24 epx** above. | [Spacing](https://learn.microsoft.com/en-us/windows/apps/design/style/spacing) |
| Corners | **8 px** for windows, flyouts, dialogs (OverlayCornerRadius); **4 px** for buttons, inputs, lists, scroll bars, tooltips (ControlCornerRadius). Scales with display (8 px is 12 px at 150%). | [Geometry](https://learn.microsoft.com/en-us/windows/apps/design/signature-experiences/geometry), [Rounded corner](https://learn.microsoft.com/en-us/windows/apps/design/style/rounded-corner) |
| Type | Segoe UI Variable; ramp includes Small 12/16 and Text 14/20 epx (body), up to Display. Use the ramp as is; **Semibold, not Bold or Italic,** for emphasis. | [Typography](https://learn.microsoft.com/windows/apps/design/signature-experiences/typography) |
| Title bar | Standard height **32 px**; window icon with 8 px top and bottom margin; title 16 px from the icon; title truncates with an ellipsis. With full customisation the app supplies the content and its own drag areas; there must always be a place to grab the window; caption buttons (minimise, maximise, close) always fully visible and anchored right; **if tabs are the main element, put them in the title bar.** Caption buttons have rest, hover, pressed, active and inactive states, Segoe icons E921/E922/E923/E8BB. | [Title bar design](https://learn.microsoft.com/windows/apps/design/basics/titlebar-design), [Title bar (develop)](https://learn.microsoft.com/en-us/windows/apps/develop/title-bar), [Title bar control](https://learn.microsoft.com/windows/apps/design/controls/title-bar) |
| Snap Layouts | A custom maximise button only gets the Windows 11 snap menu if the window answers `WM_NCHITTEST` with `HTMAXBUTTON` over it. | [Snap layout menu](https://learn.microsoft.com/windows/apps/desktop/modernize/apply-snap-layout-menu), [Custom frame with DWM](https://learn.microsoft.com/windows/win32/dwm/customframe) |
| Commands | A command bar shows the main commands; the rest go in an overflow ("See more") menu, and commands move into it when the window narrows. About four primary commands fit at the smallest width. | [Command bar](https://learn.microsoft.com/en-us/windows/apps/design/controls/command-bar) |
| Window size | Support a narrow minimum width so the app works in snap layouts (500 epx or less). | [Make apps great for Windows 11](https://learn.microsoft.com/windows/apps/get-started/make-apps-great-for-windows) |

## 3. Reference apps (what makes them feel good)
**Chrome reading a PDF.** Chrome's viewer is built on **PDFium, the same engine Leaf uses**, so the sharp pages come from how the picture is drawn, not from a better engine. Coverage of the current viewer describes one always-visible top bar: sidebar button, file name, page numbers, zoom, fit to page, rotate, download, print, and a menu at the end for the rest; the sidebar switches between thumbnails and the contents list. ([Chrome Unboxed](https://chromeunboxed.com/chrome-pdf-viewer-ui-update-chromebooks/), [MakeUseOf](https://www.makeuseof.com/tag/how-chromes-built-in-pdf-viewer-lets-you-do-more-than-just-read-pdfs/), [gHacks](https://www.ghacks.net/2020/12/24/how-to-enable-the-better-pdf-viewer-in-google-chrome/)) Chrome's tabs sit in the window's title bar, with the window buttons at the right of the same row.
**Word.** One title row holding the file name, a search box and the window buttons; the commands sit below it in groups; a status bar at the bottom carries page count and zoom. (Observation of the public app; no source quoted.)
**What they share:** no wasted bands at the top, a few always-visible actions, everything else one click away in a menu, the page as the brightest thing on screen.

## 4. What this means for Leaf
Leaf's current top, before this round: the plain Windows title bar (white even in dark mode), then a separate tab row, then a toolbar of about 25 controls that wraps onto a second line at 1280 px just for the Windows/Light/Dark switch. That is three to four bands where Chrome has two.
1. **One title row.** Leaf logo, Home, file tabs and +, empty drag space, then minimise, maximise/restore, close, all in one row, as Chrome does and as Microsoft recommends for tab-first apps. Built with the window's own hit-testing so dragging, double-click, Win+Arrow, edge resize and Snap Layouts keep working. Fallback if that cannot be made right: the native title bar coloured to match Leaf (dark in dark mode).
2. **One calm toolbar (Chrome-viewer style).** Left: page list toggle, file name, page n of N. Middle: zoom out, zoom %, zoom in, Fit, turn page. Right: the handful of tools people use most (Find, Add notes, Sign, Edit text, Print, Save) and a **More** menu for the rest (Fill in form, Add picture, Redact, Organise, Delete page, Page layout, Reading view, Save a copy, Settings). Theme choice lives in Settings and the palette only. Ctrl+K reaches every command.
3. **Sharp pages.** Draw each page picture at exactly the screen's pixels (rounded, not cut), on whole-pixel positions, with no smoothing when sizes match, so text looks like Chrome's at 100%, 125%, 150% and 200%.
4. **Smooth scrolling.** Make each page picture cheaply (one memory copy, no per-pixel loops), never copy it again when drawing, and do not build tool layers on pages when no tool is on.
5. **Keep Leaf's own rules.** Tokens only (4 dp grid already in `LeafSpace`; radii 4/8 in `LeafRadius`), plain words, every state in light and dark, reduce motion.

## 5. Honest limits
- **Mica and Acrylic** (Windows 11 materials) are XAML/Windows App SDK features; Compose Desktop on the Microsoft JDK 17 cannot use them. Leaf uses flat token colours instead.
- **Segoe Fluent Icons** is a Windows font, not licensed for bundling; Leaf keeps its Material path icons (`LeafIcons.kt`). The caption buttons can be drawn as simple lines in the same style.
- **Chrome's animated wheel scrolling** is a browser feature; Compose scrolls in steps. Not promised here.
- Everything about the real window (dragging, Snap Layouts, wheel feel, sharpness on the user's screen) can only be judged in the real window, by the user.
