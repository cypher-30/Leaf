import leaf.app.AppState
import leaf.app.DEFAULT_ZOOM
import leaf.app.LeafSettings
import leaf.app.RecentFiles
import leaf.app.SettingsStore
import leaf.ui.theme.ThemeChoice
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Settings are remembered between runs, survive damage, and never leak into checks that use no store. */
class SettingsTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir() = Files.createTempDirectory("leaf-settings").toFile()

    @Test fun savedSettingsComeBack() {
        val d = dir(); val store = SettingsStore(d)
        store.save(LeafSettings(ThemeChoice.Dark, true, 1.25f))
        assertEquals(LeafSettings(ThemeChoice.Dark, true, 1.25f), SettingsStore(d).load())
    }

    @Test fun missingOrBrokenOrUnknownValuesGiveDefaults() {
        val d = dir()
        assertEquals(LeafSettings(), SettingsStore(d).load(), "no file yet")
        File(d, "settings.properties").writeText("theme=Purple\nreduceMotion=maybe\ndefaultZoom=17\n")
        assertEquals(LeafSettings(), SettingsStore(d).load())
        File(d, "settings.properties").writeBytes(byteArrayOf(0, 1, 2, -1, -2, 92, 117)) // ends in a half-written \u escape
        assertEquals(LeafSettings(), SettingsStore(d).load())
    }

    @Test fun changesInTheAppAreRememberedByTheNextRun() {
        val d = dir()
        val a = AppState(settings = SettingsStore(d))
        a.themeChoice = ThemeChoice.Light; a.reduceMotion = true; a.defaultZoom = 1.5f
        val b = AppState(settings = SettingsStore(d))
        assertEquals(ThemeChoice.Light, b.themeChoice); assertTrue(b.reduceMotion); assertEquals(1.5f, b.defaultZoom); assertEquals(1.5f, b.zoom)
    }

    @Test fun filesOpenAt68PercentAndOldSettingsMoveToItOnce() {
        val d = dir()
        assertEquals(DEFAULT_ZOOM, AppState(settings = SettingsStore(d)).defaultZoom, "a new PC")
        File(d, "settings.properties").writeText("theme=Dark\ndefaultZoom=1.0\n") // written by an older Leaf, nobody chose it
        val old = SettingsStore(d).load(); assertEquals(DEFAULT_ZOOM, old.defaultZoom); assertEquals(ThemeChoice.Dark, old.theme, "the rest is kept")
        val s = AppState(settings = SettingsStore(d)); s.defaultZoom = 1f
        assertEquals(1f, SettingsStore(d).load().defaultZoom, "a size chosen in Settings now stays")
    }

    @Test fun theDefaultZoomIsUsedWhenAFileOpens() {
        val s = AppState(settings = SettingsStore(dir()))
        s.defaultZoom = 1.25f
        s.open(report, wait = true); assertEquals(1.25f, s.zoom)
        s.zoom = 2f; s.open(File("../testdata/leaf-test-2-form.pdf"), wait = true); assertEquals(1.25f, s.zoom, "a new file starts at the default again")
        s.show(s.tabs[0]); assertEquals(2f, s.zoom, "and the first file kept its own zoom")
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun withoutAStoreNothingIsWritten() {
        val d = dir()
        val s = AppState(); s.themeChoice = ThemeChoice.Dark
        assertEquals(0, d.listFiles()!!.size); assertEquals(ThemeChoice.Dark, s.themeChoice)
    }

    @Test fun clearingRecentFilesRemovesTheListAndPicturesButNotTheFiles() {
        val d = dir(); val r = RecentFiles(d)
        r.record(report, 11)
        val pic = r.thumbnailFile(report).also { it.parentFile.mkdirs(); it.writeText("x") }
        val s = AppState(r, SettingsStore(d))
        assertEquals(1, s.recentList.size)
        s.clearRecent()
        assertEquals(0, s.recentList.size); assertEquals(0, r.list().size); assertFalse(pic.exists()); assertTrue(report.exists())
    }
}
