import leaf.app.AppState
import leaf.app.DefaultPdfApp
import leaf.app.DefaultPdfStatus
import leaf.app.RegistryRunner
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Making Leaf a PDF program (F083). A pretend registry records every command, so nothing on this PC is read or written: the tests prove which
 * keys would be touched, in what order, and how the status is worked out. The real registry is never used here.
 */
class DefaultAppTest {
    private val exe = File.createTempFile("Leaf", ".exe").also { it.deleteOnExit() }
    private val exeName = exe.path

    /** A pretend registry: keeps what was added, answers queries from it, and can be told to fail. */
    private class Fake(var failOn: String? = null, var choice: String? = null) : RegistryRunner {
        val log = ArrayList<List<String>>()
        val keys = HashMap<String, String>()
        override fun run(args: List<String>): Pair<Int, String> {
            log += args
            val text = args.joinToString(" ")
            failOn?.let { if (it in text) return 5 to "Access is denied." }
            return when (args[0]) {
                "add" -> { keys[args[1] + "|" + (args.getOrNull(2) ?: "") + (args.getOrNull(3)?.takeIf { args[2] == "/v" } ?: "")] = args.getOrNull(args.indexOf("/d") + 1) ?: ""; 0 to "" }
                "delete" -> { val any = keys.keys.removeAll { it.startsWith(args[1]) && (args.size < 4 || args[2] != "/v" || it.endsWith(args[3])) }; (if (any) 0 else 1) to "" }
                "query" -> when {
                    args[1].contains("UserChoice") -> if (choice != null) 0 to "ProgId    REG_SZ    $choice" else 1 to ""
                    else -> { val hit = keys.entries.firstOrNull { it.key.startsWith(args[1]) && (args.getOrNull(2) != "/v" || it.key.endsWith(args[3])) }; if (hit != null) 0 to "    (Default)    REG_SZ    ${hit.value}" else 1 to "" }
                }
                else -> 1 to ""
            }
        }
    }

    private fun app(f: Fake, path: File? = exe, windows: Boolean = true, launched: MutableList<List<String>> = ArrayList()) = DefaultPdfApp(f, { path }, windows, { launched += it }, notifyShell = {})

    @Test fun everyWriteStaysUnderTheCurrentUsersOwnSoftwareKey() {
        val writes = app(Fake()).writes(exeName)
        assertTrue(writes.size >= 8)
        for (w in writes) { assertEquals("add", w[0]); assertTrue(w[1].startsWith("HKCU\\Software\\"), "touches ${w[1]}") }
        assertTrue(writes.none { w -> w.any { it.startsWith("HKLM") || it.contains("UserChoice") } }, "never the machine-wide keys, never the protected default choice")
        assertTrue(writes.any { it.contains("\"$exeName\" \"%1\"") }, "the open command passes the file Windows hands over")
    }

    @Test fun notListedThenListedThenDefaultAsWindowsAnswers() {
        val f = Fake(); val a = app(f)
        assertEquals(DefaultPdfStatus.NotListed, a.status())
        a.register()
        assertEquals(DefaultPdfStatus.Listed, a.status(), "listed but Windows has not been told by the person")
        f.choice = "Leaf.PDF"; assertEquals(DefaultPdfStatus.Default, a.status())
        f.choice = "AcroExch.Document.DC"; assertEquals(DefaultPdfStatus.Listed, a.status(), "another program is the default")
    }

    @Test fun aMovedOrRebuiltExeIsNoticed() {
        val f = Fake(); app(f).register()
        val other = File.createTempFile("Leaf2", ".exe").also { it.deleteOnExit() }
        assertEquals(DefaultPdfStatus.ListedElsewhere, app(f, other).status())
        app(f, other).register(); assertEquals(DefaultPdfStatus.Listed, app(f, other).status(), "registering again points it at this copy")
    }

    @Test fun unregisteringRemovesWhatWasAddedAndToleratesNothingThere() {
        val f = Fake(); val a = app(f)
        a.unregister() // nothing there: no error
        a.register(); assertEquals(DefaultPdfStatus.Listed, a.status())
        a.unregister(); assertEquals(DefaultPdfStatus.NotListed, a.status())
        val deletes = f.log.filter { it[0] == "delete" }
        assertTrue(deletes.all { it[1].startsWith("HKCU\\Software\\") }, "$deletes")
    }

    @Test fun whenWindowsRefusesTheWriteTheMessageSaysSo() {
        val f = Fake(failOn = "RegisteredApplications")
        val e = assertFailsWith<IllegalStateException> { app(f).register() }
        assertTrue(e.message!!.contains("Access is denied"), e.message)
    }

    @Test fun outsideTheInstalledProgramOrWindowsNothingIsTouched() {
        val f = Fake()
        assertEquals(DefaultPdfStatus.CannotHere, app(f, path = null).status())
        assertEquals(DefaultPdfStatus.CannotHere, app(f, windows = false).status())
        val e = assertFailsWith<IllegalStateException> { app(f, path = null).register() }
        assertTrue(e.message!!.contains("build tools"), e.message)
        assertFailsWith<IllegalStateException> { app(f, windows = false).register() }
        assertTrue(f.log.isEmpty(), "no registry command was run: ${f.log}")
    }

    @Test fun theWindowsPageOpensWithoutChangingAnything() {
        val launched = ArrayList<List<String>>(); val f = Fake()
        app(f, launched = launched).openWindowsPage()
        assertTrue(launched.single().last().startsWith("ms-settings:defaultapps"), "$launched")
        assertTrue(f.log.isEmpty())
    }

    @Test fun theStateButtonsRunTheWholeFlowAndExplainTheLastClick() {
        val f = Fake(); val launched = ArrayList<List<String>>()
        val s = AppState(pdfApp = app(f, launched = launched))
        kotlinx.coroutines.runBlocking { s.loadPdfAppStatus() }; assertEquals(DefaultPdfStatus.NotListed, s.pdfAppStatus)
        s.makePdfApp(wait = true); assertEquals(DefaultPdfStatus.Listed, s.pdfAppStatus)
        assertTrue(s.pdfAppNote!!.contains("Set default"), s.pdfAppNote); assertEquals(1, launched.size)
        f.choice = "Leaf.PDF"; s.makePdfApp(wait = true); assertEquals(DefaultPdfStatus.Default, s.pdfAppStatus)
        assertTrue(s.pdfAppNote!!.startsWith("Windows already opens"), s.pdfAppNote); assertEquals(1, launched.size, "no page is opened when it is already the default")
        s.forgetPdfApp(wait = true); assertTrue(s.pdfAppNote!!.contains("no longer listed")); assertFalse(s.pdfAppStatus == DefaultPdfStatus.Listed)
    }

    @Test fun openWithPointsAtThisCopyAndAStaleEntryCountsAsElsewhere() {
        val f = Fake(); val a = app(f)
        val writes = a.writes(exeName)
        assertTrue(writes.any { it[1].endsWith("Applications\\Leaf.exe\\shell\\open\\command") && it.contains("\"$exeName\" \"%1\"") }, "Open with runs this copy")
        assertTrue(writes.any { it[1].endsWith("Applications\\Leaf.exe\\SupportedTypes") && it.contains(".pdf") })
        a.register()
        f.keys.keys.filter { it.contains("Applications\\Leaf.exe\\shell") }.forEach { f.keys[it] = "\"D:\\old build\\Leaf.exe\" \"%1\"" }
        assertEquals(DefaultPdfStatus.ListedElsewhere, a.status(), "an Open with entry for an old copy is noticed")
    }

    @Test fun theNewerWindowsChoiceKeyIsReadFirst() {
        val f = object : RegistryRunner {
            val inner = Fake()
            override fun run(args: List<String>) = when {
                args.getOrNull(1)?.endsWith("UserChoiceLatest\\ProgId") == true -> 0 to "    ProgId    REG_SZ    Leaf.PDF"
                args.getOrNull(1)?.endsWith("\\UserChoice") == true -> 0 to "    ProgId    REG_SZ    PdfGear.App.1"
                else -> inner.run(args)
            }
        }
        val a = DefaultPdfApp(f, { exe }, true, {}, notifyShell = {})
        a.register()
        assertEquals(DefaultPdfStatus.Default, a.status())
    }

    @Test fun atStartOnlyTheInstalledCopyListsItselfAndOnlyWhenNeededAndNotAfterBeingTakenOff() {
        val marker = File(kotlin.io.path.createTempDirectory("leaf-pdfapp").toFile(), "pdf-app-off")
        val old = DefaultPdfApp.offMarker
        try {
            DefaultPdfApp.offMarker = marker
            assertFalse(DefaultPdfApp.isInstalledCopy(File("C:\\Users\\x\\DEV\\Leaf\\app-desktop\\build\\compose\\binaries\\main\\app\\Leaf\\Leaf.exe")))
            assertTrue(DefaultPdfApp.isInstalledCopy(File("C:\\Users\\x\\AppData\\Local\\Leaf\\Leaf.exe")))
            val built = Fake()
            assertFalse(app(built, path = File("C:\\DEV\\Leaf\\app-desktop\\build\\compose\\binaries\\main\\app\\Leaf\\Leaf.exe")).registerIfNeeded())
            assertTrue(built.log.isEmpty(), "the build-folder copy never reads or writes the registry: ${built.log}")
            val f = Fake(); val a = app(f)
            assertTrue(a.registerIfNeeded(), "not listed: lists itself"); assertEquals(DefaultPdfStatus.Listed, a.status())
            val writesSoFar = f.log.count { it[0] == "add" }
            assertFalse(a.registerIfNeeded(), "already listed: nothing written"); assertEquals(writesSoFar, f.log.count { it[0] == "add" })
            assertTrue(f.log.none { w -> w.any { it.contains("UserChoice") } && w[0] != "query" }, "the default choice is only ever read")
            a.unregister(); assertTrue(marker.exists(), "taking it off is remembered")
            assertFalse(a.registerIfNeeded(), "and starting Leaf leaves it off"); assertEquals(DefaultPdfStatus.NotListed, a.status())
            a.register(); assertFalse(marker.exists(), "the Settings button puts it back on and forgets the choice")
        } finally { DefaultPdfApp.offMarker = old }
    }

    @Test fun aRefusalShowsInTheSettingsNoteNotAPopUp() {
        val s = AppState(pdfApp = app(Fake(failOn = "Capabilities")))
        s.makePdfApp(wait = true)
        assertTrue(s.pdfAppNote!!.contains("Access is denied"), s.pdfAppNote); assertEquals(null, s.message)
    }
}
