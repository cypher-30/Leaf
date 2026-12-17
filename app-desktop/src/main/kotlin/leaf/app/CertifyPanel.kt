package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import leaf.pdf.SignatureCheck
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** One signature in plain words: what Leaf could confirm and what it could not. */
private fun saysAbout(c: SignatureCheck): List<Pair<Boolean, String>> {
    val out = ArrayList<Pair<Boolean, String>>()
    if (c.problem != null) out += false to c.problem!!
    else out += true to "The signature is genuine and the part it covers has not been changed."
    if (c.problem == null) out.add((c.coversWholeFile) to (if (c.coversWholeFile) "Nothing was added to the file after it was signed." else "The file was changed after it was signed (${c.laterBytes} more bytes follow the signature). The signed part is untouched, but check what was added."))
    out += c.issuerKnown to (if (c.issuerKnown) "Windows knows who issued this certificate." else "Leaf could not confirm who issued this certificate, so it cannot say the signer is who they claim to be.")
    return out
}

/** The right-hand "Sign with a certificate" panel: first the signatures the file already has, then signing. */
@Composable
fun CertifyPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val busy = state.busy != null
    val pickers = LocalPickers.current
    ToolPanelFrame(LeafIcons.Lock, "Sign with a certificate", "Close signing", { state.closeCert() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            tab.certNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            tab.certError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }

            Txt("Signatures in this file", Leaf.type.label)
            val checks = tab.certChecks
            when {
                tab.certCheckError != null -> Txt(tab.certCheckError!!, Leaf.type.body, c.textMuted)
                checks == null -> Txt("Looking at the signatures...", Leaf.type.body, c.textMuted)
                checks.isEmpty() -> Txt("This file has no certificate signatures yet.", Leaf.type.body, c.textMuted)
                else -> for (s in checks) SignatureCard(s)
            }
            if (!checks.isNullOrEmpty()) Txt("Leaf works offline, so it cannot find out whether a certificate was withdrawn since it was used.", Leaf.type.caption, c.textMuted)
            if (!checks.isNullOrEmpty()) Txt("Leaf will not save over a signed file, because that would break its signatures. Your changes stay unsaved until you use Save a copy, which makes a new file and leaves the signed original as it is.", Leaf.type.caption, c.textMuted)

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("Sign this file", Leaf.type.label)
            Txt("A certificate signature shows who signed and proves nothing changed afterwards. Leaf writes a new file and leaves the original alone. Anything you changed but did not save is included in the signed copy.", Leaf.type.caption, c.textMuted)

            Txt("Your certificate file (.pfx or .p12)", Leaf.type.caption, c.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
                LeafButton("Choose certificate...", { pickers?.file("Choose your certificate file", save = false)?.let { state.chooseCertFile(it) } }, kind = ButtonKind.Secondary, enabled = !busy && pickers != null)
                Txt(tab.certPfx?.name ?: "None chosen", Leaf.type.body, c.textMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (tab.certPfx != null) {
                Txt("Its password", Leaf.type.caption, c.textMuted)
                LeafTextInput(tab.certPassword, { tab.certPassword = it; tab.certOwner = null; tab.certError = null }, Modifier.fillMaxWidth(), placeholder = "Certificate password", enabled = !busy, masked = true)
                if (tab.certOwner == null) LeafButton("Check the password", { state.readCertOwner() }, kind = ButtonKind.Secondary, enabled = !busy && tab.certPassword.isNotEmpty())
                else Txt("This certificate is for ${tab.certOwner}.", Leaf.type.body, c.accent)
            }

            Txt("Where the signature shows", Leaf.type.caption, c.textMuted)
            val empty = tab.signatureBoxes.orEmpty().filter { it.values.isEmpty() }
            val places = if (empty.isEmpty() && tab.certWhere != 2) listOf("Hidden", "On the page") else listOf("Hidden", "On the page", "In a box")
            LeafSegmented(places, tab.certWhere, { tab.certWhere = it; tab.certError = null; if (it == 2 && tab.certField == null) tab.certField = empty.singleOrNull()?.name })
            if (tab.certWhere == 1) {
                val b = tab.certBox
                Txt(if (b == null) "Drag a box on the page where the signature should go." else "The signature will show on page ${tab.certBoxPage + 1}. Drag again to move it.", Leaf.type.body, if (b == null) c.accent else c.text)
            }
            if (tab.certWhere == 2) {
                if (empty.isEmpty()) Txt("This file has no empty signature boxes. Choose \"On the page\" instead, or make a box with Build a form.", Leaf.type.body, c.textMuted)
                else {
                    Txt("The form's author left ${if (empty.size == 1) "a box" else "${empty.size} boxes"} for signing. Choose the one to sign:", Leaf.type.caption, c.textMuted)
                    for (f in empty) SignatureBoxRow(f, tab.certField == f.name) { tab.certField = f.name; tab.certError = null; state.goToSpot(f.spots.first()) }
                }
            }
            Txt("Why you are signing (optional)", Leaf.type.caption, c.textMuted)
            LeafTextInput(tab.certReason, { tab.certReason = it }, Modifier.fillMaxWidth(), placeholder = "For example: I approve this", enabled = !busy)
            Txt("Place (optional)", Leaf.type.caption, c.textMuted)
            LeafTextInput(tab.certPlace, { tab.certPlace = it }, Modifier.fillMaxWidth(), placeholder = "For example: Nairobi", enabled = !busy)
            LeafButton("Sign and save a copy", { state.signWithCert() }, kind = ButtonKind.Primary, icon = LeafIcons.Lock, enabled = !busy && tab.certOwner != null)
            Txt(if (tab.certOwner == null) "Choose your certificate and check its password first." else "The copy is saved next to the original as \"${state.certTarget(tab).name}\". No time stamp is added, because that needs the internet.", Leaf.type.caption, c.textMuted)
            tab.certDone?.let { f ->
                LeafBanner("Signed", "Saved \"${f.name}\".", BannerKind.Info, Modifier.fillMaxWidth())
                LeafButton("Open the signed copy", { state.openSigned() }, kind = ButtonKind.Secondary, enabled = !busy)
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("No certificate yet?", Leaf.type.label)
            Txt("Leaf can make one for you. Other people's readers will not know who made it, so they will show the signer as unknown. For work that needs proof of who you are, get a certificate from a certificate provider.", Leaf.type.caption, c.textMuted)
            LeafTextInput(tab.certMakeName, { tab.certMakeName = it; tab.certError = null }, Modifier.fillMaxWidth(), placeholder = "Your name", enabled = !busy)
            LeafTextInput(tab.certMakePassword, { tab.certMakePassword = it; tab.certError = null }, Modifier.fillMaxWidth(), placeholder = "A password (at least 4 characters)", enabled = !busy, masked = true)
            LeafButton("Make a certificate", { state.makeCert() }, kind = ButtonKind.Secondary, enabled = !busy && tab.certMakeName.isNotBlank() && tab.certMakePassword.isNotEmpty())
        }
    }
}

/** One empty signature box in the list: its name and page; the chosen one is marked. */
@Composable
private fun SignatureBoxRow(f: leaf.pdf.FormField, chosen: Boolean, onChoose: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(1.dp, if (chosen) c.accent else c.border, shape)
            .clickable(onClickLabel = "Choose ${f.label}") { onChoose() }.padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
    ) {
        androidx.compose.foundation.Image(LeafIcons.Signature, null, Modifier.size(16.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (chosen) c.accent else c.textMuted))
        Column(Modifier.weight(1f)) {
            Txt(f.label, Leaf.type.body, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Txt("Page ${f.spots.first().page + 1}${if (f.required) ", must be signed" else ""}", Leaf.type.caption, c.textMuted)
        }
        if (chosen) Txt("Chosen", Leaf.type.caption, c.accent)
    }
}

@Composable
private fun SignatureCard(s: SignatureCheck) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val good = s.valid && s.coversWholeFile
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, if (good) c.accent else c.border, shape).padding(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt("${if (s.valid) "Signed by" else "Signature by"} ${s.signer}", Leaf.type.body)
        listOfNotNull(s.signedAt?.let { "On $it" }, s.reason.takeIf { it.isNotBlank() }?.let { "Reason: $it" }, s.location.takeIf { it.isNotBlank() }?.let { "Place: $it" }).forEach { Txt(it, Leaf.type.caption, c.textMuted) }
        for ((ok, text) in saysAbout(s)) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.Top) {
            androidx.compose.foundation.Image(if (ok) LeafIcons.Check else LeafIcons.WarningAmber, null, Modifier.size(16.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (ok) c.accent else c.warning))
            Txt(text, Leaf.type.caption, modifier = Modifier.weight(1f))
        }
    }
}

/** Over each page while the visible signature box is being chosen: drag to make it, and the chosen one is outlined. */
@Composable
fun CertifyLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    val c = Leaf.colors
    if (tab.certOpen && tab.certWhere == 2 && !tab.panelHidden) {
        // the box chosen to sign in, outlined on its page (nothing to drag here)
        val spot = tab.signatureBoxes?.firstOrNull { it.name == tab.certField }?.spots?.firstOrNull()?.takeIf { it.page == index } ?: return
        Canvas(Modifier.fillMaxSize()) {
            val r = spot.bounds
            val tl = Offset(r.left * size.width, r.top * size.height); val sz = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height)
            drawRect(c.accent.copy(alpha = 0.18f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
        }
        return
    }
    if (!state.certPlacing) return
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val chosen = tab.certBox?.takeIf { tab.certBoxPage == index }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position; var end = start
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position; live = start to end; p.consume()
                }
                live = null
                if (kotlin.math.hypot(end.x - start.x, end.y - start.y) >= 8f) {
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    state.placeCertBox(index, minOf(start.x, end.x) / w, minOf(start.y, end.y) / h, maxOf(start.x, end.x) / w, maxOf(start.y, end.y) / h)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            chosen?.let { r ->
                val tl = Offset(r.left * size.width, r.top * size.height); val sz = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height)
                drawRect(c.accent.copy(alpha = 0.18f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
            }
            live?.let { (a, z) ->
                val tl = Offset(minOf(a.x, z.x), minOf(a.y, z.y)); val sz = Size(kotlin.math.abs(z.x - a.x), kotlin.math.abs(z.y - a.y))
                drawRect(c.accent.copy(alpha = 0.25f), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
            }
        }
    }
}
