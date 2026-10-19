package leaf.app

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import leaf.ui.Catalogue
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Leaf components", state = WindowState(width = 1100.dp, height = 900.dp)) {
        LeafTheme(ThemeChoice.System) { Catalogue() }
    }
}
