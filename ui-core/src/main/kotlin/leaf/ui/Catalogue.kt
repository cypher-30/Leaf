package leaf.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
        Txt(title, Leaf.type.heading)
        content()
    }
}

/** Debug catalogue: every component in every state. Not part of the shipped navigation. */
@Composable
fun Catalogue() {
    val c = Leaf.colors
    var seg by remember { mutableStateOf(0) }
    var tab by remember { mutableStateOf(0) }
    var text by remember { mutableStateOf("") }
    var check by remember { mutableStateOf(true) }
    var tog by remember { mutableStateOf(true) }
    Column(
        Modifier.fillMaxSize().background(c.bg).padding(LeafSpace.s7.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s7.dp),
    ) {
        Txt("Leaf components", Leaf.type.display)
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s8.dp)) {
            Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                Section("Buttons: rest, hover, pressed, focus, disabled") {
                    for (k in ButtonKind.entries) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        LeafButton(k.name, {}, kind = k, icon = LeafIcons.Add)
                        LeafButton("Hover", {}, kind = k, forceState = "hover")
                        LeafButton("Pressed", {}, kind = k, forceState = "pressed")
                        LeafButton("Focus", {}, kind = k, forceState = "focus")
                        LeafButton("Off", {}, kind = k, enabled = false)
                    }
                }
                Section("Text input: empty, filled, focus, error, disabled") {
                    LeafTextInput("", {}, placeholder = "Search in this PDF")
                    LeafTextInput("Quarterly report.pdf", {})
                    LeafTextInput(text, { text = it }, placeholder = "Type here (focused)", forceFocus = true)
                    LeafTextInput("1234", {}, error = "That password did not open the file.")
                    LeafTextInput("Not editable", {}, enabled = false)
                }
                Section("Checkbox and toggle") {
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                        LeafCheckbox(check, { check = it }, "Keep bookmarks")
                        LeafCheckbox(false, {}, "Unchecked")
                        LeafCheckbox(true, {}, "Focus", forceFocus = true)
                        LeafCheckbox(true, {}, "Off", enabled = false)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                        LeafToggle(tog, { tog = it }, "Dark pages")
                        LeafToggle(false, {}, "Off state")
                        LeafToggle(true, {}, "Focus", forceFocus = true)
                        LeafToggle(false, {}, "Disabled", enabled = false)
                    }
                }
                Section("Segmented control, tabs, badges") {
                    LeafSegmented(listOf("System", "Light", "Dark"), seg, { seg = it })
                    Row { listOf("Pages", "Contents", "Notes").forEachIndexed { i, t -> LeafTab(t, i == tab) { tab = i } } }
                    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        LeafBadge("Draft"); LeafBadge("Saved", BadgeKind.Accent)
                        LeafBadge("Needs fix", BadgeKind.Danger); LeafBadge("Font missing", BadgeKind.Warning)
                    }
                }
            }
            Column(Modifier.width(440.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s6.dp)) {
                Section("Task cards") {
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                        LeafTaskCard("Read", "Open a PDF and move through it.", LeafIcons.MenuBook, {}, Modifier.fillMaxWidth())
                        LeafTaskCard("Merge", "Join several PDFs into one file.", LeafIcons.CallMerge, {}, Modifier.fillMaxWidth(), forceHover = true)
                        LeafTaskCard("Split", "Break one PDF into smaller files.", LeafIcons.CallSplit, {}, Modifier.fillMaxWidth(), enabled = false, note = "Not in Leaf yet.")
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                            listOf(LeafIcons.Edit, LeafIcons.Title, LeafIcons.ChatBubble, LeafIcons.GridView, LeafIcons.SwapHoriz, LeafIcons.Lock, LeafIcons.Subject, LeafIcons.UploadFile, LeafIcons.ArrowBack)
                                .forEach { androidx.compose.material.Icon(it, null, Modifier.size(28.dp), tint = Leaf.colors.accent) }
                        }
                    }
                }
                Section("Banners") {
                    LeafBanner("Heads up", "Fonts in this file are not on this PC.", BannerKind.Info)
                    LeafBanner("Check before you save", "Some text will use a similar font.", BannerKind.Warning)
                    LeafBanner("Could not open", "The file is damaged. Leaf can try to repair it.", BannerKind.Danger)
                }
                Section("Progress") {
                    LeafProgress(0.0f); LeafProgress(0.45f); LeafProgress(1f)
                }
                Section("Card on canvas") {
                    LeafSurfaceCard(Modifier.width(300.dp)) { Txt("Surface card with border and soft shadow.") }
                }
            }
        }
    }
}
