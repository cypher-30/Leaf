import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * F082: Leaf works fully offline, with no account, ads or tracking. These checks read the source and the build files, so adding a
 * network library or a call that talks to the internet fails here and has to be a deliberate decision, not an accident.
 * They cannot prove what a running Leaf does on the wire; the build log says how that was looked at.
 */
class OfflineTest {
    private val modules = listOf("app-desktop", "ui-core", "pdf-core", "pdf-engine-jvm")
    private fun root() = File("..").canonicalFile

    private fun kotlinFiles(dirName: String): List<File> =
        modules.map { File(root(), "$it/src/$dirName") }.filter { it.exists() }.flatMap { d -> d.walkTopDown().filter { it.extension == "kt" }.toList() }

    /** Source lines with comments and string-free noise left in; a line comment is dropped so notes about the rules do not trip them. */
    private fun codeLines(f: File): List<Pair<Int, String>> =
        f.readLines().mapIndexed { i, l -> (i + 1) to l.substringBefore("//") }.filter { it.second.isNotBlank() }

    @Test fun noNetworkCodeInTheAppOrTheEngine() {
        val banned = listOf("java.net.http", "HttpURLConnection", "HttpsURLConnection", "HttpClient", "URLConnection", "java.net.URL", "URL(", "Socket", "InetAddress", "okhttp", "ktor", "retrofit")
        val hits = kotlinFiles("main").flatMap { f -> codeLines(f).filter { (_, l) -> banned.any { l.contains(it) } }.map { (n, l) -> "${f.name}:$n: ${l.trim()}" } }
        assertTrue(hits.isEmpty(), "network code found (this is a decision for the user, see F082):\n" + hits.joinToString("\n"))
    }

    @Test fun theOnlyWayOutIsAWebOrMailLinkTheUserConfirmed() {
        // Desktop.browse and Desktop.mail hand a link to the user's own browser or mail program. Only the link opener may do that.
        val users = kotlinFiles("main").filter { f -> codeLines(f).any { (_, l) -> l.contains(".browse(") || l.contains(".mail(") } }.map { it.name }
        assertEquals(listOf("AppState.kt"), users, "only the confirmed-link opener in AppState may call browse or mail")
        val src = File(root(), "app-desktop/src/main/kotlin/leaf/app/AppState.kt").readText()
        assertTrue(src.contains("askOpenLink = uri"), "a link is asked about before it is opened")
        // followLink may only set askOpenLink; openLinkInBrowser is what the confirm button calls.
        val callers = kotlinFiles("main").filter { f -> codeLines(f).any { (_, l) -> l.contains("openLinkInBrowser(") && !l.contains("fun openLinkInBrowser") } }.map { it.name }
        assertEquals(listOf("Main.kt"), callers, "only the confirm window calls openLinkInBrowser")
    }

    @Test fun noAccountAdsOrTrackingLibrariesAreDeclared() {
        val banned = listOf("okhttp", "ktor", "retrofit", "httpclient", "firebase", "crashlytics", "sentry", "analytics", "mixpanel", "amplitude", "appcenter", "bugsnag", "datadog", "segment", "admob", "applovin")
        val files = modules.map { File(root(), "$it/build.gradle.kts") } + File(root(), "build.gradle.kts") + File(root(), "settings.gradle.kts")
        val hits = files.filter { it.exists() }.flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (banned.any { b -> l.lowercase().contains(b) }) "${f.name}:${i + 1}: ${l.trim()}" else null } }
        assertTrue(hits.isEmpty(), "networking, analytics or ad library declared:\n" + hits.joinToString("\n"))
    }

    @Test fun noLockedToolsOrPaywallWordsInTheUi() {
        // F082 also says no paywall of any kind: no tiers, trials, upsell or sign-in words in what the user reads.
        val words = listOf("upgrade", "premium", "subscribe", "subscription", "free trial", "pro plan", "sign in", "log in", "create an account", "unlock pro")
        val hits = kotlinFiles("main").flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                val strings = Regex("\"([^\"\\\\]|\\\\.)*\"").findAll(l.substringBefore("//")).map { it.value.lowercase() }
                if (strings.any { s -> words.any { w -> s.contains(w) } }) "${f.name}:${i + 1}: ${l.trim()}" else null
            }
        }
        assertTrue(hits.isEmpty(), "paywall or account wording in the UI:\n" + hits.joinToString("\n"))
    }
}
