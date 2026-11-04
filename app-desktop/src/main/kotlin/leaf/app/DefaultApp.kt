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

object RealRegistry : RegistryRunner {
    override fun run(args: List<String>): Pair<Int, String> = try {
        val p = ProcessBuilder(listOf("reg") + args).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        p.waitFor() to out
    } catch (e: Exception) { -1 to (e.message ?: "") }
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
) {
    companion object {
        const val PROG_ID = "Leaf.PDF"
        private const val CLASSES = "HKCU\\Software\\Classes"
        private const val CAPS = "HKCU\\Software\\Leaf\\Capabilities"
        private const val REGISTERED = "HKCU\\Software\\RegisteredApplications"
        private const val USER_CHOICE = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts\\.pdf\\UserChoice"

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
        listOf("add", "$CAPS\\FileAssociations", "/v", ".pdf", "/d", PROG_ID, "/f"),
        listOf("add", REGISTERED, "/v", "Leaf", "/d", "Software\\Leaf\\Capabilities", "/f"),
    )

    /** What is true now. Reads the registry; blocks for a moment, so call off the UI thread. */
    fun status(): DefaultPdfStatus {
        val path = exe()
        if (!windows || path == null) return DefaultPdfStatus.CannotHere
        val (listed, _) = registry.run(listOf("query", REGISTERED, "/v", "Leaf"))
        if (listed != 0) return DefaultPdfStatus.NotListed
        val (c, cmd) = registry.run(listOf("query", "$CLASSES\\$PROG_ID\\shell\\open\\command", "/ve"))
        if (c != 0 || !cmd.contains(path.path, ignoreCase = true)) return DefaultPdfStatus.ListedElsewhere
        val (u, choice) = registry.run(listOf("query", USER_CHOICE, "/v", "ProgId"))
        return if (u == 0 && choice.contains(PROG_ID)) DefaultPdfStatus.Default else DefaultPdfStatus.Listed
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
    }

    /** Takes Leaf out of the list again. Anything already gone is fine. Windows keeps its own record of a past default choice; that fades once Leaf is not listed. */
    fun unregister() {
        check(windows) { "This only works on Windows." }
        for (d in listOf(
            listOf("delete", "$CLASSES\\$PROG_ID", "/f"),
            listOf("delete", "$CLASSES\\.pdf\\OpenWithProgids", "/v", PROG_ID, "/f"),
            listOf("delete", "HKCU\\Software\\Leaf", "/f"),
            listOf("delete", REGISTERED, "/v", "Leaf", "/f"),
        )) registry.run(d)
    }

    /** Opens Windows' own default-apps page, where "Set default" is pressed. */
    fun openWindowsPage(general: Boolean = false) { check(windows) { "This only works on Windows." }; launch(if (general) SETTINGS_LIST else SETTINGS_PAGE) }
}
