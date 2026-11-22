package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import leaf.pdf.TextEditKind
import leaf.ui.components.BannerKind
import leaf.ui.components.ButtonKind
import leaf.ui.components.LeafBanner
import leaf.ui.components.LeafButton
import leaf.ui.components.LeafTextInput
import leaf.ui.components.Txt
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.shadow

/** The right-hand "Edit text" panel (F019): pick a line on the page, type the new words, and say how Leaf may make the change. */
@Composable
fun EditTextPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val run = tab.pickedRun
    val check = tab.editCheck
    val focus = remember { FocusRequester() }
    LaunchedEffect(tab.editFocusTick) { if (tab.editFocusTick > 0) runCatching { focus.requestFocus() } }
    ToolPanelFrame(LeafIcons.Title, "Edit text", "Close edit text", { state.closeEditText() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Change the words in a line of text. Click a line on the page and type: the page shows your words as you type. Choose the button to keep the change, or Cancel to go back. Everything else on the page stays as it is.", Leaf.type.caption, c.textMuted)

            tab.editNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }

            if (run == null) {
                val here = tab.textRuns[state.currentPage]
                Txt(
                    if (here != null && here.isEmpty()) "This page has no text Leaf can change. A scanned page is only a picture; use Scan to text on the Home screen first."
                    else "Click a line of text on the page. Lines you can change have a green outline.",
                    Leaf.type.body, c.textMuted,
                )
            } else {
                Txt("This line", Leaf.type.label)
                Txt("${run.fontName}, ${"%.1f".format(run.fontSize).removeSuffix(".0")} pt" + when (run.align) { leaf.pdf.TextAlign.Centre -> ", centred"; leaf.pdf.TextAlign.Right -> ", lined up on the right"; leaf.pdf.TextAlign.Left -> "" }, Leaf.type.caption, c.textMuted)
                if (!run.editable) {
                    LeafBanner("Leaf cannot change this line", run.why ?: "Leaf cannot change it.", BannerKind.Warning, Modifier.fillMaxWidth())
                    LeafButton("Pick another line", { state.pickRun(null) }, kind = ButtonKind.Quiet)
                } else {
                    LeafTextInput(
                        tab.editedText, { state.typeEditedText(it) },
                        Modifier.fillMaxWidth().onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && state.canApplyTextEdit) { state.applyTextEdit(); true } else false },
                        placeholder = "Type the new words", focusRequester = focus,
                    )
                    SpellLine(state, tab.editedText, full = true)
                    when {
                        tab.editedText == run.text -> Txt("Change the words above. Leaf will say how it can make the change.", Leaf.type.caption, c.textMuted)
                        check == null -> Txt("Checking...", Leaf.type.caption, c.textMuted)
                        tab.editCheckFor != tab.editedText -> Txt("Updating the page...", Leaf.type.caption, c.textMuted)
                        check.kind == TextEditKind.SameFont -> Txt(check.message, Leaf.type.body, c.success)
                        check.kind == TextEditKind.Redraw -> LeafBanner("Leaf has to draw this line again", check.message, BannerKind.Warning, Modifier.fillMaxWidth())
                        else -> LeafBanner("Leaf cannot make this change", check.message, BannerKind.Danger, Modifier.fillMaxWidth())
                    }
                    if (check != null && check.tooWide && check.kind != TextEditKind.Impossible) {
                        Txt("The new words are wider than the space this line had, so they may touch the text next to them.", Leaf.type.caption, c.warning)
                    }
                    val redraw = check?.kind == TextEditKind.Redraw
                    LeafButton(
                        if (redraw) "Draw the line again in ${check?.replacementFont}" else "Change the line",
                        { state.applyTextEdit() }, kind = ButtonKind.Primary, icon = LeafIcons.Edit, enabled = state.canApplyTextEdit,
                    )
                    LeafButton("Cancel", { state.pickRun(null) }, kind = ButtonKind.Quiet)
                }
            }
            Txt("The new words keep the line lined up the way it was: left, centred or on the right. You can undo any change.", Leaf.type.caption, c.textMuted)
        }
    }
}

/** Width of the small editing box that opens under a line when Edit text works on the page itself. */
const val ON_PAGE_EDITOR_DP = 340

/**
 * Edit text "on the page": no side panel, the words are changed in a small box under (or, near the bottom of the page, above) the picked
 * line. The page shows each change as it is typed. The status line says in a few words whether the change can be made; Details brings
 * the side panel with the full explanation.
 */
@Composable
private fun OnPageEditor(state: AppState, tab: DocTab, run: leaf.pdf.TextRun, pageW: androidx.compose.ui.unit.Dp, pageH: androidx.compose.ui.unit.Dp) {
    val c = Leaf.colors
    val check = tab.editCheck
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    val focus = remember { FocusRequester() }
    LaunchedEffect(tab.editFocusTick) { if (tab.editFocusTick > 0) runCatching { focus.requestFocus() } }
    val boxW = ON_PAGE_EDITOR_DP.dp
    val x = (pageW * ((run.rect.left + run.rect.right) / 2f) - boxW / 2).coerceIn(LeafSpace.s3.dp, (pageW - boxW - LeafSpace.s3.dp).coerceAtLeast(LeafSpace.s3.dp))
    val below = run.rect.bottom <= 0.7f
    val y = if (below) pageH * run.rect.bottom + LeafSpace.s3.dp else (pageH * run.rect.top - ON_PAGE_EDITOR_HEIGHT_DP.dp - LeafSpace.s3.dp).coerceAtLeast(LeafSpace.s3.dp)
    androidx.compose.foundation.layout.Column(
        Modifier.offset(x, y).width(boxW)
            .shadow(if (c.isDark) 0.dp else 8.dp, shape).background(c.surface, shape).border(1.dp, c.border, shape).padding(LeafSpace.s4.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        if (!run.editable) {
            Txt("Leaf cannot change this line", Leaf.type.label)
            Txt(run.why ?: "Leaf cannot change it.", Leaf.type.caption, c.textMuted)
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                LeafButton("Pick another line", { state.pickRun(null) }, kind = ButtonKind.Secondary)
            }
            return@Column
        }
        LeafTextInput(
            tab.editedText, { state.typeEditedText(it) },
            Modifier.fillMaxWidth().onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && state.canApplyTextEdit) { state.applyTextEdit(); true } else false },
            placeholder = "Type the new words", focusRequester = focus,
        )
        SpellLine(state, tab.editedText, full = false)
        val redraw = check?.kind == TextEditKind.Redraw
        when {
            tab.editedText == run.text -> Txt("Type to change this line. The page changes as you type.", Leaf.type.caption, c.textMuted)
            check == null -> Txt("Checking...", Leaf.type.caption, c.textMuted)
            tab.editCheckFor != tab.editedText -> Txt("Updating the page...", Leaf.type.caption, c.textMuted)
            check.kind == TextEditKind.SameFont -> Txt(check.message, Leaf.type.caption, c.success)
            check.kind == TextEditKind.Redraw -> Txt("This needs the line drawn again in ${check.replacementFont}, and the old text is removed. Choose the button if that is fine.", Leaf.type.caption, c.warning)
            else -> Txt(check.message, Leaf.type.caption, c.danger)
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafButton(if (redraw) "Draw it again" else "Keep the change", { state.applyTextEdit() }, kind = ButtonKind.Primary, icon = LeafIcons.Edit, enabled = state.canApplyTextEdit)
            LeafButton("Cancel", { state.pickRun(null) }, kind = ButtonKind.Quiet)
            LeafButton("Details", { state.showPanelAgain() }, kind = ButtonKind.Quiet)
        }
    }
}

/** About how tall [OnPageEditor] is, to place it above a line near the bottom of the page. */
private const val ON_PAGE_EDITOR_HEIGHT_DP = 170

/** Over each page while the Edit text panel is open: an outline round every line Leaf found, and a click picks one. */
@Composable
fun TextEditLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!tab.editTextOpen) return
    val revision = state.revision
    LaunchedEffect(tab, revision, index) { state.loadRuns(tab, index) }
    val c = Leaf.colors
    val runs = tab.textRuns[index] ?: return
    if (tab.runsRevision != revision) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        val shape = RoundedCornerShape(LeafRadius.xs.dp)
        val pr = tab.pickedRun
        // While the page shows a live preview the line numbering is the preview's, so the picked line is outlined where it was picked
        // and the preview's own copy of it is left out.
        val preview = tab.draftOn && pr != null
        if (preview && pr != null) androidx.compose.foundation.layout.Box(
            Modifier.offset(w * pr.rect.left, h * pr.rect.top).size(w * (pr.rect.right - pr.rect.left), h * (pr.rect.bottom - pr.rect.top)).border(2.dp, c.accent, shape),
        )
        for (r in runs) {
            if (preview && pr != null && r.page == pr.page && r.rect.top < pr.rect.bottom && r.rect.bottom > pr.rect.top && r.rect.left < pr.rect.right && r.rect.right > pr.rect.left) continue
            val picked = !preview && tab.pickedRun?.id == r.id
            val line = if (picked) c.accent else if (r.editable) c.accent.copy(alpha = 0.35f) else c.textMuted.copy(alpha = 0.3f)
            androidx.compose.foundation.layout.Box(
                Modifier.offset(w * r.rect.left, h * r.rect.top).size(w * (r.rect.right - r.rect.left), h * (r.rect.bottom - r.rect.top))
                    .border(if (picked) 2.dp else 1.dp, line, shape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(r.id) { detectTapGestures { state.pickRun(r) } },
            )
        }
        // last, so it sits on top of the outlines
        if (tab.panelHidden && pr != null && pr.page == index) OnPageEditor(state, tab, pr, w, h)
        // On the page there is no panel to say what to do or what happened, so a small note at the top of the page does.
        if (tab.panelHidden && pr == null && index == state.currentPage) {
            val note = tab.editNote ?: if (runs.isEmpty()) "This page has no text Leaf can change. A scanned page is only a picture; use Scan to text on the Home screen first." else "Click a line of text to change it. Lines you can change have a green outline. To stop, click T again or press Esc."
            val noteShape = RoundedCornerShape(LeafRadius.lg.dp)
            androidx.compose.foundation.layout.Box(
                Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = LeafSpace.s4.dp).widthIn(max = ON_PAGE_EDITOR_DP.dp)
                    .shadow(if (c.isDark) 0.dp else 8.dp, noteShape).background(c.surface, noteShape).border(1.dp, c.border, noteShape).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s3.dp),
            ) { Txt(note, Leaf.type.caption, if (tab.editNote != null) c.success else c.textMuted) }
        }
    }
}


/** Under a text box while editing: words the dictionary does not know. [full] also shows the on/off box and the language choice. */
@Composable
fun SpellLine(state: AppState, text: String, full: Boolean) {
    val c = Leaf.colors
    val langs = state.spellLanguages
    if (langs.isNullOrEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
        if (state.spellOn && state.spellFor == text && state.spellWords.isNotEmpty())
            Txt("Check the spelling of: " + state.spellWords.take(8).joinToString(", ") + if (state.spellWords.size > 8) " and ${state.spellWords.size - 8} more" else "", Leaf.type.caption, c.warning)
        state.spellError?.let { Txt(it, Leaf.type.caption, c.textMuted) }
        if (full) {
            leaf.ui.components.LeafCheckbox(state.spellOn, { state.toggleSpell(it) }, "Check spelling as I type")
            if (state.spellOn && langs.size > 1) leaf.ui.components.LeafSegmented(langs.map { it.name }, langs.indexOfFirst { it.code == state.spellLanguage }.coerceAtLeast(0), { state.chooseSpellLanguage(langs[it].code) })
            if (state.spellOn) Txt("Leaf only points out words; it never changes your text. Names and unusual words may be flagged too.", Leaf.type.caption, c.textMuted)
        }
    }
}
