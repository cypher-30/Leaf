package leaf.phone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import leaf.ui.theme.Leaf

/** A locked file: ask for the password to open it. The password is only used to open the file and is never kept. */
@Composable
fun PasswordDialog(app: PhoneApp, ask: PasswordAsk) {
    var text by remember(ask) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(ask) { focus.requestFocus() }
    val go = { if (text.isNotEmpty() && app.opening == null) app.open(ask.uri, text) }
    LeafDialog("This PDF needs a password", app::cancelPassword, content = {
        Txt("${ask.name} is locked. Type the password its maker gave you to open it.", Leaf.type.body)
        Field(text, { text = it }, "Password", password = true, error = ask.wrong, onDone = go, focus = focus)
        if (ask.wrong) Txt("That password does not open this file. Check it and try again.", Leaf.type.caption, Leaf.colors.danger, Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
        if (app.opening != null) Txt("Opening…", Leaf.type.caption, Leaf.colors.textMuted)
    }) {
        LeafButton("Cancel", app::cancelPassword)
        LeafButton("Open", go, primary = true, enabled = text.isNotEmpty() && app.opening == null)
    }
}
