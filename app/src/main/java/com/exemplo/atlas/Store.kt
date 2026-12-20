package com.exemplo.atlas

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedItem(
    val title: String,
    val url: String,
    val time: Long = System.currentTimeMillis()
)

object Store {
    private const val PREF = "atlas_store"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val KEY_HISTORY = "history"
    private const val MAX_HISTORY = 250

    private var bookmarksCache: MutableList<SavedItem>? = null
    private var historyCache: MutableList<SavedItem>? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    @Synchronized
    private fun loadBookmarks(ctx: Context): MutableList<SavedItem> {
        bookmarksCache?.let { return it }
        val loaded = parseList(prefs(ctx).getString(KEY_BOOKMARKS, "[]"))
        bookmarksCache = loaded
        return loaded
    }

    @Synchronized
    private fun loadHistory(ctx: Context): MutableList<SavedItem> {
        historyCache?.let { return it }
        val loaded = parseList(prefs(ctx).getString(KEY_HISTORY, "[]"))
        historyCache = loaded
        return loaded
    }

    private fun parseList(raw: String?): MutableList<SavedItem> {
        val out = mutableListOf<SavedItem>()
        val arr = try { JSONArray(raw ?: "[]") } catch (_: Exception) { return out }
        for (i in 0 until arr.length()) {
            try {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "").trim()
                if (url.isBlank()) continue
                val title = o.optString("title", url)
                val time = o.optLong("time", 0L)
                out.add(SavedItem(title, url, time))
            } catch (_: Exception) {}
        }
        return out
    }

    private fun write(ctx: Context, key: String, list: List<SavedItem>) {
        val arr = JSONArray()
        for (item in list) {
            try {
                arr.put(JSONObject().apply {
                    put("title", item.title)
                    put("url", item.url)
                    put("time", item.time)
                })
            } catch (_: Exception) {}
        }
        prefs(ctx).edit().putString(key, arr.toString()).apply()
    }

    @Synchronized
    fun bookmarks(ctx: Context): List<SavedItem> = loadBookmarks(ctx).toList()

    @Synchronized
    fun isBookmarked(ctx: Context, url: String): Boolean =
        loadBookmarks(ctx).any { it.url == url }

    @Synchronized
    fun toggleBookmark(ctx: Context, title: String, url: String): Boolean {
        val list = loadBookmarks(ctx)
        val idx = list.indexOfFirst { it.url == url }
        val added = if (idx >= 0) {
            list.removeAt(idx)
            false
        } else {
            list.add(0, SavedItem(title.ifBlank { url }, url))
            true
        }
        write(ctx, KEY_BOOKMARKS, list)
        return added
    }

    @Synchronized
    fun history(ctx: Context): List<SavedItem> = loadHistory(ctx).toList()

    @Synchronized
    fun addHistory(ctx: Context, title: String, url: String) {
        if (url.isBlank() || url == "about:blank" || UrlUtils.isHomeUrl(url)) return
        val list = loadHistory(ctx)
        list.removeAll { it.url == url }
        list.add(0, SavedItem(title.ifBlank { url }, url))
        if (list.size > MAX_HISTORY) {
            list.subList(MAX_HISTORY, list.size).clear()
        }
        write(ctx, KEY_HISTORY, list)
    }

    @Synchronized
    fun clearHistory(ctx: Context) {
        historyCache = mutableListOf()
        write(ctx, KEY_HISTORY, emptyList())
    }
}
