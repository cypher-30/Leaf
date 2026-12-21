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
    LeafTheme(app.theme, reduceMotion) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        when (app.screen) {
            Screen.Home -> HomeScreen(app, onOpenPicker = { picker.launch(arrayOf("application/pdf")) })
            Screen.Reader -> {
                val f = app.file
                if (f != null) ReaderScreen(app, f) else androidx.compose.runtime.LaunchedEffect(Unit) { app.screen = Screen.Home }
            }
            Screen.Tools -> ToolsScreen(app)
            Screen.Merge -> MergeScreen(app)
            Screen.Split -> SplitScreen(app)
            Screen.Organise -> {
                val f = app.file
                if (f != null) OrganiseScreen(app, f) else androidx.compose.runtime.LaunchedEffect(Unit) { app.screen = Screen.Home }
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
        app.askPassword?.let { PasswordDialog(app, it) }
        AppDialogs(app)
    } }
}
