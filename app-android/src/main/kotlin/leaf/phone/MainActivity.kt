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
    private lateinit var launch: LaunchScreen

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launch = LaunchScreen(this)
        window.setBackgroundDrawableResource(R.color.leaf_window) // Android 8 to 11: the launch picture is only for the launch
        leaf.pdf.jvm.LeafEngine.init(applicationContext) // PDFBox's fonts and tables, before any file is opened
        app = PhoneApp(applicationContext)
        app.tellAndroidTheTheme()
        debugExtras(intent)
        // the splash is for starting Leaf; a file opened or shared into Leaf goes straight to its pages
        val splash = !skipSplash && savedInstanceState == null && intent?.action != Intent.ACTION_VIEW && intent?.action != Intent.ACTION_SEND
        setContent { Root(app, launch, splash) }
        if (savedInstanceState == null) handle(intent)
        else savedInstanceState.getString(CHANGING)?.let { app.carryOn(it) } // Android closed Leaf in the background
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        app.file?.takeIf { !it.locked }?.let { outState.putString(CHANGING, it.id) }
    }

    companion object {
        /** Set by the screen tests that are not about the splash, so each does not sit through it. */
        internal var skipSplash = false
        /** In the state Android keeps: the safety copy of the file that was open. */
        private const val CHANGING = "leaf.changing"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugExtras(intent)
        handle(intent)
    }

    override fun onStop() {
        super.onStop()
        app.goingAway()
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
private fun Root(app: PhoneApp, launch: LaunchScreen, splashFirst: Boolean) {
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
    var splash by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(splashFirst) }
    LeafTheme(app.theme, reduceMotion) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        // nothing slides: tabs switch at once, everything else fades in over the screen before it (see screenChange)
        val order = androidx.compose.runtime.remember { floatArrayOf(0f) }
        androidx.compose.animation.AnimatedContent(app.screen, transitionSpec = { order[0] += 1f; screenChange(betweenTabs = tabOf(app, initialState) != null && tabOf(app, targetState) != null, reduceMotion, order[0]) }, label = "screen") { screen ->
        when (screen) {
            Screen.Home -> HomeScreen(app, onOpenPicker = { picker.launch(arrayOf("application/pdf")) })
            Screen.Reader -> {
                val f = app.file
                if (f != null) androidx.compose.runtime.key(f) { ReaderScreen(app, f) } else androidx.compose.runtime.LaunchedEffect(Unit) { if (app.screen == Screen.Reader) app.screen = Screen.Home } // only when shown, not while sliding out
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
            Screen.Repair -> RepairScreen(app)
            Screen.Settings -> {
                val back = { app.screen = if (app.settingsFrom == Screen.Reader && app.file != null) Screen.Reader else Screen.Home }
                val fromReader = app.settingsFrom == Screen.Reader && app.file != null
                if (fromReader) BackHandler(onBack = back)
                SettingsScreen(app, onBack = back, asTab = !fromReader)
            }
        }
        }
        // one tab bar for Files, Tools and Settings, so its pill can travel between them; it fades with the screen under a document or a tool
        val tab = tabOf(app, app.screen)
        var lastTab by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(tab ?: Tab.Files) }
        if (tab != null) lastTab = tab
        androidx.compose.animation.AnimatedVisibility(
            tab != null, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn(screenFade()),
            exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut(screenFade()),
            label = "tab bar",
        ) { TabBar(app, lastTab) }
        if (splash) PhoneSplash(launch, reduceMotion) { splash = false }
        app.askPassword?.let { PasswordDialog(app, it) }
        AppDialogs(app)
    } }
}

private fun screenFade() = androidx.compose.animation.core.tween<Float>(leaf.ui.theme.LeafPhoneMotion.screen, easing = leaf.ui.theme.LeafMotion.standardEasing)

/**
 * One screen to the next. The user found slides and cross-fades flashing (2026-12-23): when both screens are half see-through the plain
 * window shows between them. So nothing moves and nothing dips: the three tabs switch at once (the pill does the moving), and any other
 * screen fades in quickly on top ([order]) of the old one, which stays solid until it is covered.
 */
private fun screenChange(betweenTabs: Boolean, reduce: Boolean, order: Float): androidx.compose.animation.ContentTransform =
    if (reduce || betweenTabs) androidx.compose.animation.ContentTransform(androidx.compose.animation.EnterTransition.None, androidx.compose.animation.ExitTransition.None, targetContentZIndex = order, sizeTransform = null)
    else androidx.compose.animation.ContentTransform(
        androidx.compose.animation.fadeIn(screenFade()),
        androidx.compose.animation.fadeOut(androidx.compose.animation.core.snap(delayMillis = leaf.ui.theme.LeafPhoneMotion.screen)),
        targetContentZIndex = order, sizeTransform = null,
    )
