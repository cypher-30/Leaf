package leaf.phone

import androidx.compose.foundation.background
import leaf.ui.theme.LeafTouch
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.ThemeChoice

@Composable
fun SettingsScreen(app: PhoneApp, onBack: () -> Unit, asTab: Boolean) {
    val c = Leaf.colors
    val version = LocalContext.current.let { ctx -> runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    val body: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            SectionTitle("Look")
            Segmented(listOf(ThemeChoice.System to "System", ThemeChoice.Light to "Light", ThemeChoice.Dark to "Dark"), app.theme, app::chooseTheme)
            Hint(
                when (app.theme) {
                    ThemeChoice.System -> "Follows your phone's own light or dark setting."
                    ThemeChoice.Light -> "Always light, whatever your phone is set to."
                    ThemeChoice.Dark -> "Always dark, whatever your phone is set to. For dark pages too, open a file and choose More > How pages are shown."
                },
            )
            SectionTitle("About Leaf")
            ListGroup(listOf(
                "Leaf $version" to "Works fully offline. No account, no ads, no tracking and nothing to pay. Your files never leave this phone.",
                "Made with" to "Leaf is free software (GPL-3.0). Pages are drawn by PDFium (BSD and Apache 2.0) through pdfiumandroid (Apache 2.0). Fonts: Atkinson Hyperlegible (SIL Open Font License). Icons: Material Design (Apache 2.0).",
            )) { (t, d) -> ListRow(t, d, detailLines = Int.MAX_VALUE) }
        }
    }
    if (asTab) TabPage(app, Tab.Settings) { body() }
    else Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(LeafIcons.ArrowBack, "Back", onBack)
            Txt("Settings", Leaf.type.title, modifier = Modifier.padding(start = LeafSpace.s2.dp).semantics { heading() })
        }
        body()
    }
}
