package leaf.phone

import android.content.Context
import leaf.ui.theme.ThemeChoice
import org.json.JSONArray
import org.json.JSONObject

/** A file in the recent list: Android's address for it ([uri]), the name to show, when it was last opened and on which page (zero-based). */
data class RecentFile(val uri: String, val name: String, val openedAt: Long, val page: Int, val pages: Int)

/** Leaf's settings and recent files, kept on the phone only (never sent anywhere). */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("leaf", Context.MODE_PRIVATE)

    /** System (follow the phone) unless the person picked Light or Dark: the user's choice of default, 2026-12-17. */
    var theme: ThemeChoice
        get() = runCatching { ThemeChoice.valueOf(p.getString("theme", null) ?: "System") }.getOrDefault(ThemeChoice.System)
        set(v) { p.edit().putString("theme", v.name).apply() }

    /** How the reader lays pages out (F002), and whether the first page stands alone when two show side by side. */
    var pageLayout: leaf.pdf.PageLayout
        get() = leaf.pdf.PageLayout.entries.firstOrNull { it.name == p.getString("pageLayout", null) } ?: leaf.pdf.PageLayout.Continuous
        set(v) { p.edit().putString("pageLayout", v.name).apply() }
    var coverAlone: Boolean
        get() = p.getBoolean("coverAlone", true)
        set(v) { p.edit().putBoolean("coverAlone", v).apply() }

    /** Show pages light on dark while reading (F006). Only how they look here: the file keeps its colours. */
    var darkPages: Boolean
        get() = p.getBoolean("darkPages", false)
        set(v) { p.edit().putBoolean("darkPages", v).apply() }

    /** The voice that reads aloud (Android's name for it; null: the best one for the phone's language) and how fast, 1 being normal (F007). */
    var voice: String?
        get() = p.getString("voice", null)
        set(v) { p.edit().putString("voice", v).apply() }
    var voiceSpeed: Float
        get() = p.getFloat("voiceSpeed", 1f)
        set(v) { p.edit().putFloat("voiceSpeed", v).apply() }

    /** The language Read words in an area reads pictures in. */
    var ocrLanguage: String
        get() = p.getString("ocrLanguage", null) ?: "eng"
        set(v) { p.edit().putString("ocrLanguage", v).apply() }

    fun recents(): List<RecentFile> = runCatching {
        val a = JSONArray(p.getString("recents", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { o -> RecentFile(o.getString("uri"), o.getString("name"), o.getLong("at"), o.optInt("page"), o.optInt("pages")) } }
    }.getOrDefault(emptyList())

    private fun save(list: List<RecentFile>) {
        val a = JSONArray()
        list.forEach { r -> a.put(JSONObject().put("uri", r.uri).put("name", r.name).put("at", r.openedAt).put("page", r.page).put("pages", r.pages)) }
        p.edit().putString("recents", a.toString()).apply()
    }

    /** Puts [r] at the top (once), keeping at most [MAX_RECENTS]. */
    fun remember(r: RecentFile): List<RecentFile> = (listOf(r) + recents().filter { it.uri != r.uri }).take(MAX_RECENTS).also { save(it) }

    fun updatePage(uri: String, page: Int): List<RecentFile> = recents().map { if (it.uri == uri) it.copy(page = page) else it }.also { save(it) }

    fun forget(uri: String): List<RecentFile> = recents().filter { it.uri != uri }.also { save(it) }

    fun clear() { p.edit().clear().apply() }

    companion object { const val MAX_RECENTS = 20 }
}
