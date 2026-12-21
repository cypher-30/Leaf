package leaf.phone

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.isLeafDark
import java.io.File

class MainActivity : ComponentActivity() {
    lateinit var app: PhoneApp
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        leaf.pdf.jvm.LeafEngine.init(applicationContext) // PDFBox's fonts and tables, before any file is opened
        app = PhoneApp(applicationContext)
        debugExtras(intent)
        setContent { Root(app) }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugExtras(intent)
        handle(intent)
    }

    override fun onStop() {
        super.onStop()
        app.rememberPlace()
    }

    /** "Open with Leaf" and "Share to Leaf". */
    private fun handle(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        }
        if (uri != null) app.open(uri)
    }

    /**
     * Test builds only (never in an installed release): `--es theme light|dark` picks the look for this run without saving it,
     * `--es open <file in Leaf's own folder>` opens that file and `--es tool Merge` (any tool screen) opens a tool, so the light and dark
     * screenshots can be taken over USB.
     */
    private fun debugExtras(intent: Intent?) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 || intent == null) return
        intent.getStringExtra("theme")?.let { t -> leaf.ui.theme.ThemeChoice.entries.firstOrNull { it.name.equals(t, true) }?.let { app.theme = it } }
        intent.getStringExtra("open")?.let { name -> File(filesDir, name).takeIf { it.isFile }?.let { app.open(Uri.fromFile(it)) } }
        if (intent.getBooleanExtra("home", false)) app.closeToHome()
        if (intent.getBooleanExtra("settings", false)) app.openSettings()
        intent.getStringExtra("tool")?.let { t -> Screen.entries.firstOrNull { it.name.equals(t, true) }?.let { app.openTool(it) } }
    }
}

@Composable
private fun Root(app: PhoneApp) {
    val activity = androidx.compose.ui.platform.LocalContext.current as ComponentActivity
    val dark = isLeafDark(app.theme)
    // Global Android rule: bars follow the APP's own light/dark choice, re-applied whenever it changes, over transparent bars
    DisposableEffect(dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
        )
        onDispose { }
    }
    val reduceMotion = Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) app.open(uri) }
    var splash by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    LeafTheme(app.theme, reduceMotion) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        // going deeper slides in from the side, coming back slides the other way, tabs fade (Material's shared-axis pattern)
        androidx.compose.animation.AnimatedContent(app.screen, transitionSpec = { screenChange(depth(initialState, app), depth(targetState, app), reduceMotion, tabOf(app, initialState)?.ordinal, tabOf(app, targetState)?.ordinal) }, label = "screen") { screen ->
        when (screen) {
            Screen.Home -> HomeScreen(app, onOpenPicker = { picker.launch(arrayOf("application/pdf")) })
            Screen.Reader -> {
                val f = app.file
                if (f != null) ReaderScreen(app, f) else androidx.compose.runtime.LaunchedEffect(Unit) { if (app.screen == Screen.Reader) app.screen = Screen.Home } // only when shown, not while sliding out
            }
            Screen.Tools -> ToolsScreen(app)
            Screen.Merge -> MergeScreen(app)
            Screen.Split -> SplitScreen(app)
            Screen.Organise -> {
                val f = app.file
                if (f != null) OrganiseScreen(app, f) else androidx.compose.runtime.LaunchedEffect(Unit) { if (app.screen == Screen.Organise) app.screen = Screen.Home }
            }
            Screen.Compress -> CompressScreen(app)
            Screen.Protect -> ProtectScreen(app)
            Screen.Ocr -> OcrScreen(app)
            Screen.Convert -> ConvertScreen(app)
            Screen.Batch -> BatchScreen(app)
            Screen.Scan -> ConvertScreen(app, ConvertWay.FromPictures)
            Screen.Compare -> CompareScreen(app)
            Screen.Settings -> {
                val back = { app.screen = if (app.settingsFrom == Screen.Reader && app.file != null) Screen.Reader else Screen.Home }
                val fromReader = app.settingsFrom == Screen.Reader && app.file != null
                if (fromReader) BackHandler(onBack = back)
                SettingsScreen(app, onBack = back, asTab = !fromReader)
            }
        }
        }
        // one tab bar for Files, Tools and Settings, so its pill can travel between them; it slides away under a document or a tool
        val tab = tabOf(app, app.screen)
        var lastTab by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(tab ?: Tab.Files) }
        if (tab != null) lastTab = tab
        androidx.compose.animation.AnimatedVisibility(
            tab != null, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(leaf.ui.theme.LeafMotion.slow, easing = leaf.ui.theme.LeafMotion.decelerateEasing)) { it },
            exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(leaf.ui.theme.LeafMotion.base, easing = leaf.ui.theme.LeafMotion.accelerateEasing)) { it },
            label = "tab bar",
        ) { TabBar(app, lastTab) }
        if (splash) PhoneSplash(reduceMotion) { splash = false }
        app.askPassword?.let { PasswordDialog(app, it) }
        AppDialogs(app)
    } }
}

/** How far in a screen is: Home and the tabs 0, the reader 1, a tool or Organise 2 (Settings opened from the reader counts as a tool). */
private fun depth(s: Screen, app: PhoneApp): Int = when (s) {
    Screen.Home, Screen.Tools -> 0
    Screen.Settings -> if (app.settingsFrom == Screen.Reader && app.file != null) 2 else 0
    Screen.Reader -> 1
    else -> 2
}

private fun screenChange(from: Int, to: Int, reduce: Boolean, fromTab: Int? = null, toTab: Int? = null): androidx.compose.animation.ContentTransform {
    val a = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(leaf.ui.theme.LeafMotion.slow, easing = leaf.ui.theme.LeafMotion.standardEasing)
    val fadeIn = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(leaf.ui.theme.LeafMotion.base, delayMillis = leaf.ui.theme.LeafMotion.fast / 2, easing = leaf.ui.theme.LeafMotion.decelerateEasing))
    val fadeOut = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(leaf.ui.theme.LeafMotion.fast, easing = leaf.ui.theme.LeafMotion.accelerateEasing))
    return when {
        reduce -> androidx.compose.animation.ContentTransform(androidx.compose.animation.EnterTransition.None, androidx.compose.animation.ExitTransition.None, sizeTransform = null)
        // tabs: the pages slide a little the way the pill travels (Files > Tools > Settings), fading through
        to == from && fromTab != null && toTab != null && fromTab != toTab -> {
            val dir = if (toTab > fromTab) 1 else -1
            androidx.compose.animation.ContentTransform(
                androidx.compose.animation.slideInHorizontally(a) { w -> dir * w / 8 } + fadeIn,
                androidx.compose.animation.slideOutHorizontally(a) { w -> -dir * w / 8 } + fadeOut,
                sizeTransform = null,
            )
        }
        to == from -> androidx.compose.animation.ContentTransform(fadeIn, fadeOut, sizeTransform = null)
        else -> {
            val dir = if (to > from) 1 else -1 // deeper: the new screen comes from the right
            androidx.compose.animation.ContentTransform(
                androidx.compose.animation.slideInHorizontally(a) { w -> dir * w / 5 } + fadeIn,
                androidx.compose.animation.slideOutHorizontally(a) { w -> -dir * w / 5 } + fadeOut,
                targetContentZIndex = if (dir > 0) 1f else 0f, sizeTransform = null,
            )
        }
    }
}
