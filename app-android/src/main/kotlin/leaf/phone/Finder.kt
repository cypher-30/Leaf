package leaf.phone

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import leaf.pdf.bestMatches
import leaf.pdf.toolScore
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf

/*
 * Search for a tool (F074): type what you want to do ("join", "shrink", "signature") on the Tools tab or in an open file's More sheet. The
 * matching is the one Windows' Ctrl+K uses. Things that work inside a file are found on the Tools tab too: Leaf then asks for the PDF first.
 */

/** Something Leaf can do inside an open file: its [label] in the reader, what it does, and the other words people use for it. */
class FileThing(val label: String, val icon: ImageVector, val does: String, val words: List<String>)

private fun t(label: String, icon: ImageVector, does: String, words: String) = FileThing(label, icon, does, words.split(", "))

/** Everything inside a file that a search can find. The reader has an action for each [FileThing.label] (a test checks that). */
val fileThings: List<FileThing> = listOf(
    t("Find words in this file", LeafIcons.Search, "Search the pages for a word.", "search, look for, text"),
    t("Contents, pages and notes", LeafIcons.MenuBook, "The contents list, small pictures of the pages, and your notes.", "bookmarks, outline, chapters, thumbnails, comments, list of notes, summary"),
    t("Go to a page", LeafIcons.MenuBook, "Jump to a page by its number.", "jump, number"),
    t("Open files", LeafIcons.FolderOpen, "Go to another open file, or open one more.", "switch, tabs, several files, another file, multiple, close"),
    t("How pages are shown", LeafIcons.PageLayout, "One under another, one at a time, two side by side, dark pages or the size on paper.", "dark page, night, invert, actual size, fit page, zoom, layout, view, single page, two pages, book, facing, scroll, swipe, continuous"),
    t("Full screen", LeafIcons.Fullscreen, "Only the pages, without any bars.", "fullscreen, reading mode, presentation, hide bars"),
    t("Voice and speed", LeafIcons.VolumeUp, "Which voice reads aloud, and how fast.", "read aloud, speech, faster, slower, language"),
    t("Read aloud from this page", LeafIcons.VolumeUp, "The phone's voice reads the words out.", "speak, voice, listen, text to speech, narrate"),
    t("Read words in an area", LeafIcons.Subject, "Copy words off a scan or a picture, or a part of the page.", "ocr, scan, copy text, snapshot, picture, extract, grab, select"),
    t("Measure distance and area", LeafIcons.LineShape, "Drag across the page to measure it.", "ruler, length, size, scale"),
    t("Print", LeafIcons.Print, "Print with Android's own print screen.", "printer, paper"),
    t("Share this file", LeafIcons.Share, "Send the file with another app.", "send, email, whatsapp, mail"),
    t("Highlight", LeafIcons.Highlighter, "Drag across words to colour them.", "marker, mark up, annotate, note"),
    t("Underline", LeafIcons.FormatUnderlined, "Drag across words to underline them.", "mark up, annotate"),
    t("Strike out", LeafIcons.Strikethrough, "Drag across words to cross them out.", "strikethrough, cross out, mark up"),
    t("Draw", LeafIcons.Draw, "Draw on the page with a finger.", "pen, ink, scribble, handwriting, freehand, annotate"),
    t("Shapes", LeafIcons.Shapes, "Draw a line, an arrow, a box or an oval.", "arrow, rectangle, circle, line, square, ellipse"),
    t("Comment", LeafIcons.ChatBubble, "Put a note on the page.", "sticky note, remark, annotate"),
    t("Text box", LeafIcons.TextBox, "Type words anywhere on the page.", "typewriter, write, add text, fill in"),
    t("Stamp", LeafIcons.Stamp, "Approved, Draft, Paid, or a stamp of your own.", "approved, draft, confidential, paid, date"),
    t("Sign", LeafIcons.Signature, "Draw, type or photograph your signature.", "signature, autograph, initials, esign"),
    t("Picture", LeafIcons.Image, "Put a picture on the page.", "add image, photo, logo, insert"),
    t("Link", LeafIcons.Link, "Make words open a web page or another page.", "hyperlink, web address, url"),
    t("Edit text", LeafIcons.Title, "Change the page's own words.", "correct, typo, fix, rewrite, change words, replace"),
    t("Erase", LeafIcons.Eraser, "Take words out, or cover a part of the page.", "delete text, whiteout, rub out, remove, cover"),
    t("Black out", LeafIcons.Redact, "Remove private parts for good, in a new copy.", "redact, censor, hide, private, blackout"),
    t("Organise pages", LeafIcons.GridView, "Move, turn, copy, delete or add pages.", "reorder, rearrange, rotate, delete pages, insert, extract, duplicate, thumbnails, organize, crop, replace"),
    t("Split this file", LeafIcons.CallSplit, "Make several smaller PDFs from it.", "divide, separate, cut"),
    t("Pages per sheet and booklets", LeafIcons.PageLayout, "Several pages on one sheet, or a booklet to fold.", "n-up, two pages, imposition, brochure"),
    t("Pictures on this page", LeafIcons.Image, "Save, swap or take off the page's pictures.", "extract image, save image, replace image, copy words from a picture"),
    t("Document details", LeafIcons.InfoOutline, "Title, author, keywords, sizes and dates.", "properties, metadata, info, author, title"),
    t("Edit the contents list", LeafIcons.Subject, "Add, rename and move the file's bookmarks.", "bookmarks, outline, chapters"),
    t("Links in this file", LeafIcons.Link, "See, change or remove the links.", "hyperlinks, urls, web addresses"),
    t("Watermark, header and page numbers", LeafIcons.Title, "Put the same words or numbers on many pages.", "footer, number pages, bates, draft, confidential"),
    t("Change colours", LeafIcons.DarkMode, "Grey, dark pages or other colours in the file.", "greyscale, black and white, grayscale, invert, colors"),
    t("Put another PDF on the pages", LeafIcons.UploadFile, "Such as a letterhead under your pages.", "overlay, letterhead, background, underlay"),
    t("Files inside this PDF", LeafIcons.FolderOpen, "See, save, add or remove attached files.", "attachments, attach, embedded, paperclip"),
    t("Form fields", LeafIcons.Edit, "Add or move boxes for others to fill in.", "make a form, radio button, list, move a field, checkbox, tick box, text field, build"),
    t("Form answers", LeafIcons.Download, "Save the answers of a form, or put them in.", "import, export, fdf, xfdf, form data, clear form"),
    t("Sign with a certificate", LeafIcons.Signature, "Prove who signed and that nothing changed.", "digital signature, pfx, p12, certify"),
    t("Check signatures", LeafIcons.Check, "Who signed the file, and whether it changed since.", "validate, verify, certificate, genuine, digital signature"),
    t("Make notes part of the page", LeafIcons.Stamp, "So nobody can move or remove them.", "flatten, permanent, lock"),
    t("Remove hidden details", LeafIcons.Lock, "Take out the author, scripts and hidden parts.", "metadata, privacy, clean, sanitise, sanitize, anonymous"),
    t("Accessibility check", LeafIcons.InfoOutline, "What people who use a screen reader need.", "pdf/ua, talkback, screen reader, language, tags"),
    t("Save a copy", LeafIcons.Download, "Write the file to a new place.", "export, save as, duplicate"),
)

/** The other words people use for the whole-file tools. */
private val toolWords: Map<Screen, List<String>> = mapOf(
    Screen.Scan to "camera, photo, photograph, document scanner, receipt",
    Screen.Merge to "combine, join, append, together, unite, mix",
    Screen.Split to "divide, separate, extract, cut, break",
    Screen.Compress to "compress, shrink, reduce, size, optimise, optimize, email",
    Screen.Ocr to "ocr, scanned, recognise, recognize, searchable, read words",
    Screen.Convert to "export, image, images, jpg, png, word, markdown, html, txt, pictures, cbz, comic, web page, text file",
    Screen.Protect to "lock, unlock, encrypt, private, secure, protect, remove password",
    Screen.Compare to "difference, differences, changes, versions",
    Screen.Repair to "fix, broken, corrupt, recover, will not open, rebuild",
    Screen.Batch to "many files, workflow, several, bulk, all at once",
).mapValues { it.value.split(", ") }

/** One thing found: what it is called, what it does, and what a tap does. */
class Found(val title: String, val does: String, val icon: ImageVector, val words: List<String>, val run: () -> Unit)

/** The whole-file tools and the look settings: found from anywhere. */
fun everywhere(app: PhoneApp): List<Found> = phoneTools.map { t -> Found(t.title, t.does, t.icon, toolWords[t.screen].orEmpty()) { app.openTool(t.screen) } } + listOf(
    Found("Dark look", "Leaf is always dark.", LeafIcons.DarkMode, listOf("theme", "night", "black", "settings", "colours")) { app.chooseTheme(leaf.ui.theme.ThemeChoice.Dark) },
    Found("Light look", "Leaf is always light.", LeafIcons.LightMode, listOf("theme", "day", "white", "bright", "settings", "colours")) { app.chooseTheme(leaf.ui.theme.ThemeChoice.Light) },
    Found("Look like the phone", "Light or dark, as your phone is set.", LeafIcons.Settings, listOf("theme", "system", "automatic", "settings")) { app.chooseTheme(leaf.ui.theme.ThemeChoice.System) },
)

fun search(all: List<Found>, query: String): List<Found> = bestMatches(all) { toolScore(it.title, it.words, it.does, query) }

/** The search box with a button to empty it. */
@Composable
fun ToolSearchBox(query: String, onQuery: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Field(query, onQuery, "What do you want to do?", Modifier.weight(1f), leading = LeafIcons.Search)
        if (query.isNotEmpty()) IconBtn(LeafIcons.Close, "Empty the search", { onQuery("") })
    }
}

/** What was found for [query], best first, or what to try when nothing was. */
@Composable
fun SearchResults(found: List<Found>, query: String, onPick: (Found) -> Unit) {
    if (found.isEmpty()) Txt("Leaf has nothing called “${query.trim()}”. Try another word for it, such as join, shrink or signature.", Leaf.type.body, Leaf.colors.textMuted, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    else ListGroup(found) { f -> ListRow(f.title, f.does.ifEmpty { null }, icon = f.icon, onClick = { onPick(f) }) }
}
