package leaf.app

import leaf.ui.theme.ThemeChoice
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** What the user chose in Settings. Defaults are used for anything missing or unreadable. */
data class LeafSettings(
    val theme: ThemeChoice = ThemeChoice.System,
    val reduceMotion: Boolean = false,
    /** Zoom a file opens at: 1 = the page fills the window width. */
    val defaultZoom: Float = DEFAULT_ZOOM,
    /** How pages are laid out when a file opens (see [PageLayout]) and whether two-page views show the first page alone. */
    val pageLayout: PageLayout = PageLayout.Continuous,
    val coverAlone: Boolean = true,
    /** The Pages / Contents list on the left is folded away to a slim strip. */
    val pagesPanelHidden: Boolean = false,
)

/** The size a file opens at unless Settings says otherwise: the page at 68% of the window width, with room around it (the user's choice, 2026-11-22). */
const val DEFAULT_ZOOM = 0.68f

/** How wide pages are when a file opens, shown in Settings. */
val DEFAULT_ZOOMS = listOf(DEFAULT_ZOOM to "Comfortable (68%)", 1f to "Fit the width", 1.25f to "125%", 1.5f to "150%")

/** Settings files from before version 2 kept "fit the width" as the opening size without anyone choosing it; they move to [DEFAULT_ZOOM] once. */
private const val SETTINGS_VERSION = 2

/**
 * Settings kept on this PC only: one small text file ([dir]/settings.properties), written beside and swapped in so a crash cannot
 * leave half a file. A broken file or a value it does not understand just means the default.
 */
class SettingsStore(private val dir: File) {
    private val file get() = File(dir, "settings.properties")

    @Synchronized fun load(): LeafSettings {
        if (!file.isFile) return LeafSettings()
        return runCatching {
            val p = Properties().also { pr -> file.inputStream().use { pr.load(it) } }
            LeafSettings(
                theme = ThemeChoice.entries.firstOrNull { it.name == p.getProperty("theme") } ?: ThemeChoice.System,
                reduceMotion = p.getProperty("reduceMotion") == "true",
                defaultZoom = if ((p.getProperty("version")?.toIntOrNull() ?: 1) < SETTINGS_VERSION) DEFAULT_ZOOM
                    else p.getProperty("defaultZoom")?.toFloatOrNull()?.takeIf { z -> DEFAULT_ZOOMS.any { it.first == z } } ?: DEFAULT_ZOOM,
                pageLayout = PageLayout.entries.firstOrNull { it.name == p.getProperty("pageLayout") } ?: PageLayout.Continuous,
                coverAlone = p.getProperty("coverAlone") != "false",
                pagesPanelHidden = p.getProperty("pagesPanelHidden") == "true",
            )
        }.getOrDefault(LeafSettings())
    }

    @Synchronized fun save(s: LeafSettings) {
        runCatching {
            dir.mkdirs()
            val p = Properties().apply { setProperty("version", SETTINGS_VERSION.toString()); setProperty("theme", s.theme.name); setProperty("reduceMotion", s.reduceMotion.toString()); setProperty("defaultZoom", s.defaultZoom.toString()); setProperty("pageLayout", s.pageLayout.name); setProperty("coverAlone", s.coverAlone.toString()); setProperty("pagesPanelHidden", s.pagesPanelHidden.toString()) }
            val tmp = File(dir, "settings.properties.tmp")
            tmp.outputStream().use { p.store(it, "Leaf settings") }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    val folder: File get() = dir

    companion object {
        /** The same folder as the recent-files list (LEAF_DATA_DIR overrides it, which the checks use). */
        fun default(): SettingsStore = SettingsStore(RecentFiles.defaultDir())
    }
}
