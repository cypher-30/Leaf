package leaf.app

import java.io.File

/** Where Leaf stands as the program Windows opens PDFs with. */
enum class DefaultPdfStatus {
    /** Not Windows, or not running as the packaged Leaf.exe: there is no program file to register. */
    CannotHere,
    /** Windows does not know Leaf yet. */
    NotListed,
    /** Leaf is listed, but for another copy of Leaf.exe (it was moved or rebuilt). */
    ListedElsewhere,
    /** Leaf is in Windows' list of programs that can open PDFs, but another program is the default. */
    Listed,
    /** Windows opens PDFs with Leaf. */
    Default,
}

/** Runs the Windows `reg` tool. A seam so tests can watch exactly what would be written. Returns the exit code and what it printed. */
fun interface RegistryRunner { fun run(args: List<String>): Pair<Int, String> }

/**
 * The real registry. Reading and deleting run the `reg` tool; adding a value goes straight to Windows (RegSetKeyValueW), because the values hold
 * quote marks (`"C:\...\Leaf.exe" "%1"`) and Java's process start on Windows does not pass quote marks inside an argument through to `reg`
 * intact (found 2026-11-22: the writes stopped at the first quoted value, so Leaf was never listed). Only HKCU keys are written.
 */
object RealRegistry : RegistryRunner {
    override fun run(args: List<String>): Pair<Int, String> = try {
        if (args.firstOrNull() == "add") add(args) else {
            val p = ProcessBuilder(listOf("reg") + args).redirectErrorStream(true).start()
            val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
            p.waitFor() to out
        }
    } catch (e: Exception) { -1 to (e.message ?: "") }

    /** `add <HKCU\key> (/ve | /v <name>) [/t REG_SZ|REG_NONE] [/d <data>] /f`, written with RegSetKeyValueW. */
    private fun add(args: List<String>): Pair<Int, String> {
        val key = args.getOrNull(1) ?: return 87 to "No key named."
        if (!key.startsWith("HKCU\\")) return 5 to "Leaf only writes under HKEY_CURRENT_USER."
        fun after(flag: String) = args.indexOf(flag).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        val name = if ("/ve" in args) null else after("/v")
        val none = after("/t") == "REG_NONE"
        val data = after("/d") ?: ""
        val hkcu = com.sun.jna.Pointer.createConstant(0x80000001.toInt().toLong())
        val fn = com.sun.jna.Function.getFunction("advapi32", "RegSetKeyValueW")
        val code = if (none) fn.invokeInt(arrayOf(hkcu, com.sun.jna.WString(key.removePrefix("HKCU\\")), name?.let { com.sun.jna.WString(it) }, 0, null, 0))
        else {
            val mem = com.sun.jna.Memory((data.length + 1L) * 2).also { it.setWideString(0, data) }
            fn.invokeInt(arrayOf(hkcu, com.sun.jna.WString(key.removePrefix("HKCU\\")), name?.let { com.sun.jna.WString(it) }, 1 /* REG_SZ */, mem, ((data.length + 1) * 2)))
        }
        return code to (if (code == 0) "" else "Windows error $code")
    }
}

/**
 * Makes Leaf one of the programs Windows offers for PDFs, and finds out whether it is the default.
 *
 * Windows does not let a program make itself the default (it protects that choice so that no program can take it quietly), so Leaf does what is allowed:
 * it adds itself to the list of programs that can open PDFs, then opens Windows' own page where the person presses "Set default". Everything is written
 * under the current user's own keys (HKEY_CURRENT_USER), needs no administrator, and [unregister] removes every trace.
 */
class DefaultPdfApp(
    private val registry: RegistryRunner = RealRegistry,
    private val exe: () -> File? = { packagedExe() },
    private val windows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true),
    private val launch: (List<String>) -> Unit = { cmd -> ProcessBuilder(cmd).start() },
    /** Tells Explorer that file types changed, so its lists show Leaf at once. A seam so tests do not touch the real shell. */
    private val notifyShell: () -> Unit = { shellAssociationsChanged() },
) {
    companion object {
        const val PROG_ID = "Leaf.PDF"
        private const val CLASSES = "HKCU\\Software\\Classes"
        private const val CAPS = "HKCU\\Software\\Leaf\\Capabilities"
        private const val REGISTERED = "HKCU\\Software\\RegisteredApplications"
        private const val USER_CHOICE = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts\\.pdf\\UserChoice"
        /** Newer Windows 11 keeps the person's choice here (and the older key may still hold an earlier one), so this is read first. */
        private const val USER_CHOICE_LATEST = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts\\.pdf\\UserChoiceLatest\\ProgId"
        /** Windows' "Open with" entry for a program file named Leaf.exe: it must point at this copy, not an old one. */
        private const val APP_KEY = "$CLASSES\\Applications\\Leaf.exe"

        /**
         * Set by main to a file in Leaf's data folder: it exists while the person has taken Leaf off the list, so starting Leaf does not
         * add it back. Null in tests and the test driver.
         */
        @Volatile var offMarker: File? = null

        /** True for the installed Leaf.exe, false for the copy the build tools make (checks run that one, and it must never be listed). */
        fun isInstalledCopy(f: File): Boolean = !f.absolutePath.replace('/', '\\').contains("\\build\\compose\\", ignoreCase = true)

        /** SHChangeNotify(SHCNE_ASSOCCHANGED): Explorer reads the file types again. Harmless if it fails. */
        fun shellAssociationsChanged() {
            runCatching { com.sun.jna.Function.getFunction("shell32", "SHChangeNotify").invokeVoid(arrayOf(0x08000000, 0, null, null)) }
        }

        /** The Leaf.exe that is running (jpackage tells the program where it was started from), or null when Leaf runs from the build tools. */
        fun packagedExe(): File? = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile && it.name.equals("Leaf.exe", ignoreCase = true) }

        /** The Windows page for Leaf's own default-app choices; the second one is the general list if that page does not open. */
        val SETTINGS_PAGE = listOf("cmd", "/c", "start", "", "ms-settings:defaultapps?registeredAppUser=Leaf")
        val SETTINGS_LIST = listOf("cmd", "/c", "start", "", "ms-settings:defaultapps")
    }

    /** Every key and value this class writes, for [register]; each begins with HKCU\Software. Public so a test can prove nothing else is touched. */
    fun writes(exePath: String): List<List<String>> = listOf(
        listOf("add", "$CLASSES\\$PROG_ID", "/ve", "/d", "PDF document", "/f"),
        listOf("add", "$CLASSES\\$PROG_ID", "/v", "FriendlyTypeName", "/d", "PDF document (Leaf)", "/f"),
        listOf("add", "$CLASSES\\$PROG_ID\\DefaultIcon", "/ve", "/d", "\"$exePath\",0", "/f"),
        listOf("add", "$CLASSES\\$PROG_ID\\shell\\open\\command", "/ve", "/d", "\"$exePath\" \"%1\"", "/f"),
        listOf("add", "$CLASSES\\.pdf\\OpenWithProgids", "/v", PROG_ID, "/t", "REG_NONE", "/f"),
        listOf("add", CAPS, "/v", "ApplicationName", "/d", "Leaf", "/f"),
        listOf("add", CAPS, "/v", "ApplicationDescription", "/d", "Read and edit PDF files", "/f"),
        listOf("add", CAPS, "/v", "ApplicationIcon", "/d", "\"$exePath\",0", "/f"),
        listOf("add", "$CAPS\\FileAssociations", "/v", ".pdf", "/d", PROG_ID, "/f"),
        listOf("add", REGISTERED, "/v", "Leaf", "/d", "Software\\Leaf\\Capabilities", "/f"),
        // "Open with" finds programs by file name: point Leaf.exe at this copy (an old entry may name a deleted test build) and say it opens PDFs
        listOf("add", APP_KEY, "/v", "FriendlyAppName", "/d", "Leaf", "/f"),
        listOf("add", "$APP_KEY\\SupportedTypes", "/v", ".pdf", "/d", "", "/f"),
        listOf("add", "$APP_KEY\\DefaultIcon", "/ve", "/d", "\"$exePath\",0", "/f"),
        listOf("add", "$APP_KEY\\shell\\open\\command", "/ve", "/d", "\"$exePath\" \"%1\"", "/f"),
    )

    /** What is true now. Reads the registry; blocks for a moment, so call off the UI thread. */
    fun status(): DefaultPdfStatus {
        val path = exe()
        if (!windows || path == null) return DefaultPdfStatus.CannotHere
        val (listed, _) = registry.run(listOf("query", REGISTERED, "/v", "Leaf"))
        if (listed != 0) return DefaultPdfStatus.NotListed
        val (c, cmd) = registry.run(listOf("query", "$CLASSES\\$PROG_ID\\shell\\open\\command", "/ve"))
        if (c != 0 || !cmd.contains(path.path, ignoreCase = true)) return DefaultPdfStatus.ListedElsewhere
        val (a, appCmd) = registry.run(listOf("query", "$APP_KEY\\shell\\open\\command", "/ve"))
        if (a != 0 || !appCmd.contains(path.path, ignoreCase = true)) return DefaultPdfStatus.ListedElsewhere
        val (l, latest) = registry.run(listOf("query", USER_CHOICE_LATEST, "/v", "ProgId"))
        val (u, choice) = if (l == 0) l to latest else registry.run(listOf("query", USER_CHOICE, "/v", "ProgId"))
        return if (u == 0 && Regex("""ProgId\s+REG_SZ\s+${Regex.escape(PROG_ID)}\s*$""", RegexOption.MULTILINE).containsMatchIn(choice)) DefaultPdfStatus.Default else DefaultPdfStatus.Listed
    }

    /** Lists Leaf with Windows as a program for PDFs. Throws a plain sentence if it cannot. */
    fun register() {
        val path = exe()
        check(windows) { "This only works on Windows." }
        checkNotNull(path) { "Leaf is running from its build tools, not as the installed Leaf.exe, so there is no program file to list. Open Leaf from its shortcut and try again." }
        for (w in writes(path.path)) {
            val (code, out) = registry.run(w)
            check(code == 0) { "Windows would not let Leaf add itself to the list (${out.trim().ifEmpty { "error $code" }})." }
        }
        offMarker?.delete()
        notifyShell()
    }

    /**
     * At start, from the installed Leaf.exe only: lists Leaf with Windows (as an installer would) when it is not listed, or is listed for
     * another copy, unless the person took it off the list. Never touches the default choice itself. Returns true when it wrote anything.
     * Reads the registry, so call it off the UI thread.
     */
    fun registerIfNeeded(): Boolean {
        val path = exe() ?: return false
        if (!windows || !isInstalledCopy(path) || offMarker?.exists() == true) return false
        val now = status()
        if (now != DefaultPdfStatus.NotListed && now != DefaultPdfStatus.ListedElsewhere) return false
        register()
        return true
    }

    /** Takes Leaf out of the list again. Anything already gone is fine. Windows keeps its own record of a past default choice; that fades once Leaf is not listed. */
    fun unregister() {
        check(windows) { "This only works on Windows." }
        for (d in listOf(
            listOf("delete", "$CLASSES\\$PROG_ID", "/f"),
            listOf("delete", "$CLASSES\\.pdf\\OpenWithProgids", "/v", PROG_ID, "/f"),
            listOf("delete", "HKCU\\Software\\Leaf", "/f"),
            listOf("delete", REGISTERED, "/v", "Leaf", "/f"),
            listOf("delete", APP_KEY, "/f"),
        )) registry.run(d)
        offMarker?.let { m -> runCatching { m.parentFile?.mkdirs(); m.writeText("Leaf was taken off Windows' list of PDF programs in Settings; starting Leaf leaves it off.\n") } }
        notifyShell()
    }

    /** Opens Windows' own default-apps page, where "Set default" is pressed. */
    fun openWindowsPage(general: Boolean = false) { check(windows) { "This only works on Windows." }; launch(if (general) SETTINGS_LIST else SETTINGS_PAGE) }
}
