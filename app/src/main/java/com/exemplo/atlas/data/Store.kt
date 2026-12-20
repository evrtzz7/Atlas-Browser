package com.exemplo.atlas.data

import android.content.Context
import android.content.SharedPreferences
import com.exemplo.atlas.core.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SavedItem(
    val title: String,
    val url: String,
    val time: Long = System.currentTimeMillis(),
    val folder: String = ""
)

data class ShortcutItem(
    val label: String,
    val url: String,
    val iconText: String = label.take(1).uppercase(Locale.ROOT)
)

data class ClosedTab(
    val title: String,
    val url: String,
    val closedAt: Long = System.currentTimeMillis(),
    val isPrivate: Boolean = false
)

object Store {
    private const val PREF = "atlas_store"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val KEY_HISTORY = "history"
    private const val KEY_SHORTCUTS = "shortcuts"
    private const val KEY_SHORTCUTS_SEEDED = "shortcuts_seeded"
    private const val KEY_CLOSED_TABS = "closed_tabs"

    private const val MAX_HISTORY = 500
    private const val MAX_SHORTCUTS = 24
    private const val MAX_CLOSED_TABS = 15

    private val DEFAULT_SHORTCUTS = listOf(
        ShortcutItem("Google", "https://www.google.com", "G"),
        ShortcutItem("DuckDuckGo", "https://duckduckgo.com", "D"),
        ShortcutItem("YouTube", "https://m.youtube.com", "Y"),
        ShortcutItem("GitHub", "https://github.com", "GH"),
        ShortcutItem("Wikipedia", "https://pt.m.wikipedia.org", "W"),
        ShortcutItem("Reddit", "https://www.reddit.com", "R"),
        ShortcutItem("X", "https://x.com", "X"),
        ShortcutItem("Bing", "https://www.bing.com", "B")
    )

    private var bookmarksCache: MutableList<SavedItem>? = null
    private var historyCache: MutableList<SavedItem>? = null
    private var shortcutsCache: MutableList<ShortcutItem>? = null
    private var closedTabsCache: MutableList<ClosedTab>? = null

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    @Synchronized
    fun invalidateCache() {
        bookmarksCache = null
        historyCache = null
        shortcutsCache = null
        closedTabsCache = null
    }

    private fun parseSavedList(raw: String?): MutableList<SavedItem> {
        val out = mutableListOf<SavedItem>()
        val arr = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "").trim()
            if (url.isBlank()) continue
            out.add(
                SavedItem(
                    title = o.optString("title", url).ifBlank { url },
                    url = url,
                    time = o.optLong("time", 0L),
                    folder = o.optString("folder", "").trim()
                )
            )
        }
        return out
    }

    private fun writeSavedList(ctx: Context, key: String, list: List<SavedItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(JSONObject().apply {
                put("title", item.title)
                put("url", item.url)
                put("time", item.time)
                if (item.folder.isNotBlank()) put("folder", item.folder)
            })
        }
        prefs(ctx).edit().putString(key, arr.toString()).apply()
    }

    private fun parseShortcuts(raw: String?): MutableList<ShortcutItem> {
        val out = mutableListOf<ShortcutItem>()
        val arr = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "").trim()
            val label = o.optString("label", "").trim()
            if (url.isBlank() || label.isBlank()) continue
            val icon = o.optString("iconText", "").trim().ifBlank { label.take(2).uppercase(Locale.ROOT) }
            out.add(ShortcutItem(label, url, icon))
        }
        return out
    }

    private fun writeShortcuts(ctx: Context, list: List<ShortcutItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(JSONObject().apply {
                put("label", item.label)
                put("url", item.url)
                put("iconText", item.iconText)
            })
        }
        prefs(ctx).edit()
            .putString(KEY_SHORTCUTS, arr.toString())
            .putBoolean(KEY_SHORTCUTS_SEEDED, true)
            .apply()
    }

    private fun parseClosedTabs(raw: String?): MutableList<ClosedTab> {
        val out = mutableListOf<ClosedTab>()
        val arr = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "").trim()
            if (url.isBlank()) continue
            out.add(
                ClosedTab(
                    title = o.optString("title", url).ifBlank { url },
                    url = url,
                    closedAt = o.optLong("closedAt", 0L),
                    isPrivate = o.optBoolean("isPrivate", false)
                )
            )
        }
        return out
    }

    private fun writeClosedTabs(ctx: Context, list: List<ClosedTab>) {
        val arr = JSONArray()
        for (tab in list) {
            if (tab.isPrivate) continue
            arr.put(JSONObject().apply {
                put("title", tab.title)
                put("url", tab.url)
                put("closedAt", tab.closedAt)
                put("isPrivate", false)
            })
        }
        prefs(ctx).edit().putString(KEY_CLOSED_TABS, arr.toString()).apply()
    }

    // Bookmarks
    @Synchronized
    private fun loadBookmarks(ctx: Context): MutableList<SavedItem> =
        bookmarksCache ?: parseSavedList(prefs(ctx).getString(KEY_BOOKMARKS, "[]")).also { bookmarksCache = it }

    @Synchronized
    fun bookmarks(ctx: Context, folder: String? = null): List<SavedItem> {
        val all = loadBookmarks(ctx)
        return if (folder == null) all.toList() else all.filter { it.folder.equals(folder.trim(), ignoreCase = true) }
    }

    @Synchronized
    fun isBookmarked(ctx: Context, url: String): Boolean = loadBookmarks(ctx).any { it.url == url }

    @Synchronized
    fun toggleBookmark(ctx: Context, title: String, url: String, folder: String = ""): Boolean {
        val list = loadBookmarks(ctx)
        val idx = list.indexOfFirst { it.url == url }
        val added = if (idx >= 0) {
            list.removeAt(idx)
            false
        } else {
            list.add(0, SavedItem(title.ifBlank { url }, url, folder = folder.trim()))
            true
        }
        writeSavedList(ctx, KEY_BOOKMARKS, list)
        return added
    }

    @Synchronized
    fun removeBookmark(ctx: Context, url: String): Boolean {
        val list = loadBookmarks(ctx)
        val removed = list.removeAll { it.url == url }
        if (removed) writeSavedList(ctx, KEY_BOOKMARKS, list)
        return removed
    }

    // Editable Start Page Shortcuts
    @Synchronized
    private fun loadShortcuts(ctx: Context): MutableList<ShortcutItem> {
        shortcutsCache?.let { return it }
        val sp = prefs(ctx)
        val loaded = if (!sp.getBoolean(KEY_SHORTCUTS_SEEDED, false)) {
            DEFAULT_SHORTCUTS.toMutableList().also { writeShortcuts(ctx, it) }
        } else {
            parseShortcuts(sp.getString(KEY_SHORTCUTS, "[]"))
        }
        shortcutsCache = loaded
        return loaded
    }

    @Synchronized
    fun shortcuts(ctx: Context): List<ShortcutItem> = loadShortcuts(ctx).toList()

    @Synchronized
    fun addOrUpdateShortcut(ctx: Context, label: String, url: String, oldUrl: String? = null): Boolean {
        val cleanUrl = UrlUtils.normalizeShortcutUrl(url) ?: return false
        val cleanLabel = label.trim().ifBlank { UrlUtils.extractHost(cleanUrl) ?: cleanUrl }
        val icon = cleanLabel.take(2).uppercase(Locale.ROOT)
        val list = loadShortcuts(ctx)
        if (!oldUrl.isNullOrBlank()) {
            val idx = list.indexOfFirst { it.url.equals(oldUrl, ignoreCase = true) }
            if (idx >= 0) {
                list[idx] = ShortcutItem(cleanLabel, cleanUrl, icon)
                writeShortcuts(ctx, list)
                return true
            }
        }
        if (list.size >= MAX_SHORTCUTS) return false
        list.removeAll { it.url.equals(cleanUrl, ignoreCase = true) }
        list.add(ShortcutItem(cleanLabel, cleanUrl, icon))
        writeShortcuts(ctx, list)
        return true
    }

    @Synchronized
    fun removeShortcut(ctx: Context, url: String): Boolean {
        val list = loadShortcuts(ctx)
        val removed = list.removeAll { it.url.equals(url, ignoreCase = true) }
        if (removed) writeShortcuts(ctx, list)
        return removed
    }

    // History
    @Synchronized
    private fun loadHistory(ctx: Context): MutableList<SavedItem> =
        historyCache ?: parseSavedList(prefs(ctx).getString(KEY_HISTORY, "[]")).also { historyCache = it }

    @Synchronized
    fun history(ctx: Context): List<SavedItem> = loadHistory(ctx).toList()

    @Synchronized
    fun searchHistory(ctx: Context, query: String): List<SavedItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        val list = loadHistory(ctx)
        if (q.isEmpty()) return list.toList()
        return list.filter {
            it.title.lowercase(Locale.ROOT).contains(q) || it.url.lowercase(Locale.ROOT).contains(q)
        }
    }

    @Synchronized
    fun addHistory(ctx: Context, title: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank() || cleanUrl == "about:blank" || UrlUtils.isHomeUrl(cleanUrl)) return
        val list = loadHistory(ctx)
        list.removeAll { it.url == cleanUrl }
        list.add(0, SavedItem(title.ifBlank { cleanUrl }, cleanUrl))
        if (list.size > MAX_HISTORY) list.subList(MAX_HISTORY, list.size).clear()
        writeSavedList(ctx, KEY_HISTORY, list)
    }

    @Synchronized
    fun removeHistoryItem(ctx: Context, url: String): Boolean {
        val list = loadHistory(ctx)
        val removed = list.removeAll { it.url == url }
        if (removed) writeSavedList(ctx, KEY_HISTORY, list)
        return removed
    }

    @Synchronized
    fun clearHistory(ctx: Context) {
        historyCache = mutableListOf()
        writeSavedList(ctx, KEY_HISTORY, emptyList())
    }

    // Recently Closed Tabs Stack
    @Synchronized
    private fun loadClosedTabs(ctx: Context): MutableList<ClosedTab> =
        closedTabsCache ?: parseClosedTabs(prefs(ctx).getString(KEY_CLOSED_TABS, "[]")).also { closedTabsCache = it }

    @Synchronized
    fun pushClosedTab(ctx: Context, title: String, url: String, isPrivate: Boolean) {
        if (isPrivate) return
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank() || UrlUtils.isHomeUrl(cleanUrl)) return
        val stack = loadClosedTabs(ctx)
        stack.removeAll { it.url == cleanUrl }
        stack.add(0, ClosedTab(title.ifBlank { cleanUrl }, cleanUrl, isPrivate = false))
        if (stack.size > MAX_CLOSED_TABS) stack.subList(MAX_CLOSED_TABS, stack.size).clear()
        writeClosedTabs(ctx, stack)
    }

    @Synchronized
    fun popLastClosedTab(ctx: Context): ClosedTab? {
        val stack = loadClosedTabs(ctx)
        if (stack.isEmpty()) return null
        val tab = stack.removeAt(0)
        writeClosedTabs(ctx, stack)
        return tab
    }

    @Synchronized
    fun hasClosedTabs(ctx: Context): Boolean = loadClosedTabs(ctx).isNotEmpty()
}
