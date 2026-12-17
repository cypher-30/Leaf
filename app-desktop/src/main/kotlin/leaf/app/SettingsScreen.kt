package leaf.app

import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.ThemeChoice

/** Every keyboard shortcut Leaf has today, for the list in Settings. Changing them is not built yet. */
val SHORTCUTS = listOf(
    "Open a PDF" to "Ctrl+O",
    "Save" to "Ctrl+S",
    "Save a copy" to "Ctrl+Shift+S",
    "Undo" to "Ctrl+Z",
    "Redo" to "Ctrl+Y or Ctrl+Shift+Z",
    "Find in this document" to "Ctrl+F",
    "Next / previous match (in Find)" to "Enter / Shift+Enter",
    "Find a tool or file" to "Ctrl+K",
    "Settings" to "Ctrl+,",
    "Go to a page: type its number in the toolbar's page box" to "Ctrl+G, then the number and Enter",
    "Zoom the page" to "Ctrl+scroll",
    "Reading view: only the pages, in a bigger view" to "Ctrl+Shift+R",
    "Full screen" to "F11",
    "Close find, the command window or Settings, or leave reading view" to "Esc",
)

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt(title, Leaf.type.title)
        LeafSurfaceCard(Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) { content() } }
    }
}

/** A setting: what it is and what it does on the left (in plain words), the control on the right. */
@Composable
private fun SettingRow(title: String, description: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Txt(title, Leaf.type.heading)
            Txt(description, Leaf.type.body, Leaf.colors.textMuted)
        }
        control()
    }
}

/** The Settings page. It covers the window; Back (or Esc) returns to whatever was open. */
@Composable
fun SettingsScreen(state: AppState, onShowFolder: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    Column(
        modifier.fillMaxSize().background(c.bg), // Esc is handled by the window (Main), because the keyboard focus is outside this page
    ) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            LeafButton("Back", { state.settingsOpen = false }, kind = ButtonKind.Quiet, icon = LeafIcons.ArrowBack)
            Txt("Settings", Leaf.type.heading)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = (maxWidth - LeafSpace.s8.dp * 2).coerceIn(280.dp, 720.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(vertical = LeafSpace.s8.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s8.dp)) {
                    Section("Looks") {
                        SettingRow("Colours", "Light, dark, or follow the setting of Windows.") {
                            LeafSegmented(listOf("Windows", "Light", "Dark"), state.themeChoice.ordinal, { state.themeChoice = ThemeChoice.entries[it] })
                        }
                        SettingRow("Reduce motion", "Turns off animation: the start-up logo stays still and controls change instantly.") {
                            LeafToggle(state.reduceMotion, { state.reduceMotion = it }, if (state.reduceMotion) "On" else "Off")
                        }
                    }
                    Section("Reading") {
                        SettingRow("Page size when a file opens", "How wide pages are at first. You can still zoom any time.") {
                            LeafSegmented(DEFAULT_ZOOMS.map { it.second }, DEFAULT_ZOOMS.indexOfFirst { it.first == state.defaultZoom }.coerceAtLeast(0), { state.defaultZoom = DEFAULT_ZOOMS[it].first })
                        }
                        SettingRow("Language", "Leaf is in English for now. Other languages are not built yet.") { Txt("English", Leaf.type.label, c.textMuted) }
                    }
                    Section("Open PDFs with Leaf") {
                        androidx.compose.runtime.LaunchedEffect(Unit) { state.loadPdfAppStatus() }
                        val status = state.pdfAppStatus
                        Txt(
                            when (status) {
                                DefaultPdfStatus.Default -> "Windows opens PDF files with Leaf: double-click a PDF anywhere and it opens here."
                                DefaultPdfStatus.Listed -> "Leaf is one of the programs Windows offers for PDFs, but another program opens them when you double-click. Press the button, then \"Set default\" on the Windows page."
                                DefaultPdfStatus.ListedElsewhere -> "Windows has Leaf listed for a different copy of Leaf.exe (it was moved or rebuilt). Press the button to point it at this copy."
                                DefaultPdfStatus.NotListed -> "Windows does not know about Leaf yet. Press the button to add it; Windows then needs one click from you to make it the default, because only you can make that choice."
                                DefaultPdfStatus.CannotHere -> "This only works from the installed Leaf program (the Leaf shortcut), not while Leaf runs from its build tools."
                                null -> "Checking what Windows does with PDF files..."
                            },
                            Leaf.type.body,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            LeafButton("Make Leaf open PDFs", { state.makePdfApp() }, kind = ButtonKind.Primary, enabled = status != null && status != DefaultPdfStatus.CannotHere && status != DefaultPdfStatus.Default && state.busy == null)
                            LeafButton("Open Windows' default apps", { state.openWindowsDefaultApps() }, kind = ButtonKind.Secondary, enabled = status != DefaultPdfStatus.CannotHere)
                            LeafButton("Take Leaf off the list", { state.forgetPdfApp() }, kind = ButtonKind.Quiet, enabled = (status == DefaultPdfStatus.Default || status == DefaultPdfStatus.Listed || status == DefaultPdfStatus.ListedElsewhere) && state.busy == null)
                        }
                        state.pdfAppNote?.let { Txt(it, Leaf.type.label, c.accent) }
                        Txt("This adds a few entries under your own Windows user (no administrator needed) and nothing else on the PC. \"Take Leaf off the list\" removes them again. Nothing is sent anywhere.", Leaf.type.caption, c.textMuted)
                    }
                    Section("Keyboard shortcuts") {
                        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            for ((what, keys) in SHORTCUTS) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp)) {
                                    Txt(what, Leaf.type.body, modifier = Modifier.weight(1f))
                                    Box(Modifier.clip(RoundedCornerShape(LeafRadius.xs.dp)).border(1.dp, c.border, RoundedCornerShape(LeafRadius.xs.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s1.dp)) {
                                        Txt(keys, Leaf.type.mono, c.textMuted)
                                    }
                                }
                            }
                            Txt("Changing shortcuts is not in Leaf yet.", Leaf.type.caption, c.textMuted)
                        }
                    }
                    Section("Privacy") {
                        Txt(
                            "Leaf works fully offline. It has no account, no ads and no tracking, and it sends nothing anywhere. " +
                                "The one thing that can leave your PC is a web or email link inside a PDF, and only after you click it and agree; your own browser or mail program then opens it. " +
                                "Your PDFs stay where they are; Leaf only changes them when you choose Save or Save a copy.",
                            Leaf.type.body,
                        )
                        val folder = state.dataFolder
                        Txt(
                            if (folder != null) "Leaf keeps two small things on this PC: the list of recent files (with a small picture of each first page) and these settings. They are in:\n${folder.path}"
                            else "Leaf is not saving a recent-files list or settings in this session.",
                            Leaf.type.body, c.textMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            LeafButton("Clear recent files", { state.clearRecent() }, kind = ButtonKind.Secondary, enabled = state.recentList.isNotEmpty())
                            LeafButton("Show this folder", onShowFolder, kind = ButtonKind.Secondary, enabled = folder != null)
                        }
                        if (state.recentList.isEmpty()) Txt("The recent list is empty.", Leaf.type.caption, c.textMuted)
                        else Txt("${state.recentList.size} recent file${if (state.recentList.size == 1) "" else "s"}. Clearing removes the list and the pictures, not the files.", Leaf.type.caption, c.textMuted)
                    }
                    Section("About Leaf") {
                        Txt("Leaf is a free PDF reader and editor. It is free software under the GNU General Public License, version 3: you may use, share and change it, and anyone you give it to gets the same freedoms. It has no accounts, no adverts and sends nothing anywhere.", Leaf.type.body)
                        Txt("It is built on free parts: PDFium (drawing pages), Apache PDFBox (changing PDFs), Tesseract (reading scans), the Atkinson Hyperlegible typeface, and helper programs such as Ghostscript and qpdf. Each keeps its own licence.", Leaf.type.body, c.textMuted)
                        var showLegal by remember { mutableStateOf(0) }
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                            LeafButton("Third-party licences", { showLegal = if (showLegal == 1) 0 else 1 }, kind = ButtonKind.Secondary)
                            LeafButton("Leaf's licence (GPL 3.0)", { showLegal = if (showLegal == 2) 0 else 2 }, kind = ButtonKind.Quiet)
                        }
                        if (showLegal != 0) {
                            val text = remember(showLegal) { legalText(if (showLegal == 1) "THIRD-PARTY-NOTICES.txt" else "LICENSE") }
                            Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s3.dp)) {
                                Txt(text, Leaf.type.caption, c.text)
                            }
                        }
                    }
                    Spacer(Modifier.padding(bottom = LeafSpace.s8.dp))
                }
            }
        }
    }
}

/** The licence or the third-party notices, as shipped inside the app (copied from the project root at build time). */
internal fun legalText(name: String): String =
    Thread.currentThread().contextClassLoader?.getResourceAsStream("legal/$name")?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?: "The file $name is missing from this build."
