package com.project.atlas.data

import android.content.Context
import android.content.SharedPreferences
import com.project.atlas.core.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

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
    private const val FLUSH_DELAY_MS = 1500L

    private val DEFAULT_SHORTCUTS: List<ShortcutItem> = emptyList()

    private val ioExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "atlas-store-writer").apply { isDaemon = true }
    }
    private var appContext: Context? = null
    private var pendingFlushFuture: ScheduledFuture<*>? = null
    private var bookmarksDirty = false
    private var historyDirty = false
    private var shortcutsDirty = false
    private var closedTabsDirty = false

    private var bookmarksCache: MutableList<SavedItem>? = null
    private var historyCache: MutableList<SavedItem>? = null
    private var shortcutsCache: MutableList<ShortcutItem>? = null
    private var closedTabsCache: MutableList<ClosedTab>? = null

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /**
     * Normaliza uma URL para comparação consistente (deduplicação/atualização/remoção)
     * entre atalhos e favoritos, sem alterar query strings nem o texto exibido.
     */
    private fun normalizedKey(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val normalized = UrlUtils.normalizeShortcutUrl(trimmed) ?: trimmed
        val noFragment = normalized.substringBefore('#')
        return noFragment.trimEnd('/').lowercase(Locale.ROOT)
    }

    @Synchronized
    fun invalidateCache() {
        pendingFlushFuture?.cancel(false)
        pendingFlushFuture = null
        bookmarksDirty = false
        historyDirty = false
        shortcutsDirty = false
        closedTabsDirty = false
        bookmarksCache = null
        historyCache = null
        shortcutsCache = null
        closedTabsCache = null
    }

    private fun scheduleFlushLocked(ctx: Context) {
        appContext = ctx.applicationContext
        if (pendingFlushFuture?.isDone == false) return
        pendingFlushFuture = ioExecutor.schedule(
            { flushPending() },
            FLUSH_DELAY_MS,
            TimeUnit.MILLISECONDS
        )
    }

    fun flushPending() {
        val ctx: Context
        val bmSnap: List<SavedItem>?
        val histSnap: List<SavedItem>?
        val scSnap: List<ShortcutItem>?
        val closedSnap: List<ClosedTab>?

        synchronized(this) {
            ctx = appContext ?: return
            pendingFlushFuture?.cancel(false)
            pendingFlushFuture = null

            bmSnap = if (bookmarksDirty) bookmarksCache?.toList() else null
            histSnap = if (historyDirty) historyCache?.toList() else null
            scSnap = if (shortcutsDirty) shortcutsCache?.toList() else null
            closedSnap = if (closedTabsDirty) closedTabsCache?.toList() else null

            bookmarksDirty = false
            historyDirty = false
            shortcutsDirty = false
            closedTabsDirty = false
        }

        if (bmSnap == null && histSnap == null && scSnap == null && closedSnap == null) return

        ioExecutor.execute {
            val editor = prefs(ctx).edit()
            if (bmSnap != null) editor.putString(KEY_BOOKMARKS, encodeSavedList(bmSnap))
            if (histSnap != null) editor.putString(KEY_HISTORY, encodeSavedList(histSnap))
            if (scSnap != null) {
                editor.putString(KEY_SHORTCUTS, encodeShortcuts(scSnap))
                editor.putBoolean(KEY_SHORTCUTS_SEEDED, true)
            }
            if (closedSnap != null) editor.putString(KEY_CLOSED_TABS, encodeClosedTabs(closedSnap))
            editor.apply()
        }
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

    private fun encodeSavedList(list: List<SavedItem>): String {
        val arr = JSONArray()
        for (item in list) {
            arr.put(JSONObject().apply {
                put("title", item.title)
                put("url", item.url)
                put("time", item.time)
                if (item.folder.isNotBlank()) put("folder", item.folder)
            })
        }
        return arr.toString()
    }

    private fun writeSavedList(ctx: Context, key: String, list: List<SavedItem>) {
        when (key) {
            KEY_BOOKMARKS -> bookmarksDirty = true
            KEY_HISTORY -> historyDirty = true
        }
        scheduleFlushLocked(ctx)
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

    private fun encodeShortcuts(list: List<ShortcutItem>): String {
        val arr = JSONArray()
        for (item in list) {
            arr.put(JSONObject().apply {
                put("label", item.label)
                put("url", item.url)
                put("iconText", item.iconText)
            })
        }
        return arr.toString()
    }

    private fun writeShortcuts(ctx: Context, list: List<ShortcutItem>) {
        shortcutsDirty = true
        scheduleFlushLocked(ctx)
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

    private fun encodeClosedTabs(list: List<ClosedTab>): String {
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
        return arr.toString()
    }

    private fun writeClosedTabs(ctx: Context, list: List<ClosedTab>) {
        closedTabsDirty = true
        scheduleFlushLocked(ctx)
    }

    private fun ensureBookmarkLocked(ctx: Context, title: String, url: String, folder: String = "") {
        val key = normalizedKey(url)
        if (key.isEmpty()) return
        val bmList = loadBookmarks(ctx)
        if (bmList.any { normalizedKey(it.url) == key }) return
        bmList.add(0, SavedItem(title.ifBlank { url }, url, folder = folder.trim()))
        writeSavedList(ctx, KEY_BOOKMARKS, bmList)
    }

    // Bookmarks
    @Synchronized
    private fun loadBookmarks(ctx: Context): MutableList<SavedItem> =
        bookmarksCache ?: parseSavedList(prefs(ctx).getString(KEY_BOOKMARKS, "[]")).also { bookmarksCache = it }

    /**
     * Retorna os favoritos salvos e garante que TODA página presente em [shortcuts]
     * também apareça automaticamente na lista retornada, sem duplicar URLs
     * (comparação normalizada) e sem pré-popular sites falsos quando a Home estiver vazia.
     */
    @Synchronized
    fun bookmarks(ctx: Context, folder: String? = null): List<SavedItem> {
        val saved = loadBookmarks(ctx)
        val shortcuts = loadShortcuts(ctx)

        val merged = mutableListOf<SavedItem>()
        val seenKeys = HashSet<String>()

        for (item in saved) {
            val key = normalizedKey(item.url)
            if (key.isEmpty() || seenKeys.add(key)) {
                merged.add(item)
            }
        }
        for (sc in shortcuts) {
            val key = normalizedKey(sc.url)
            if (key.isNotEmpty() && seenKeys.add(key)) {
                merged.add(SavedItem(title = sc.label, url = sc.url, time = 0L, folder = ""))
            }
        }

        return if (folder == null) merged else merged.filter { it.folder.equals(folder.trim(), ignoreCase = true) }
    }

    @Synchronized
    fun isBookmarked(ctx: Context, url: String): Boolean {
        val key = normalizedKey(url)
        if (key.isEmpty()) return false
        return loadBookmarks(ctx).any { normalizedKey(it.url) == key }
    }

    @Synchronized
    fun toggleBookmark(ctx: Context, title: String, url: String, folder: String = ""): Boolean {
        val list = loadBookmarks(ctx)
        val key = normalizedKey(url)
        val idx = list.indexOfFirst { key.isNotEmpty() && normalizedKey(it.url) == key || it.url == url }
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
        val key = normalizedKey(url)
        val removed = list.removeAll { (key.isNotEmpty() && normalizedKey(it.url) == key) || it.url == url }
        if (removed) writeSavedList(ctx, KEY_BOOKMARKS, list)
        return removed
    }

    /**
     * Remove o favorito correspondente e, opcionalmente, também remove o atalho da Home
     * em uma única operação sincronizada.
     */
    @Synchronized
    fun removeBookmarkAndOptionalShortcut(
        ctx: Context,
        url: String,
        alsoRemoveShortcut: Boolean = false
    ): Boolean {
        val removedBookmark = removeBookmark(ctx, url)
        val removedShortcut = if (alsoRemoveShortcut) removeShortcut(ctx, url) else false
        return removedBookmark || removedShortcut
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

    /**
     * Adiciona um atalho à tela inicial (ou atualiza se a URL normalizada já existir)
     * e garante que a página também exista em [bookmarks] sem duplicar por URL normalizada.
     */
    @Synchronized
    fun addShortcut(ctx: Context, item: ShortcutItem): Boolean {
        val cleanUrl = UrlUtils.normalizeShortcutUrl(item.url) ?: return false
        val cleanLabel = item.label.trim().ifBlank { UrlUtils.extractHost(cleanUrl) ?: cleanUrl }
        val cleanIcon = item.iconText.trim().ifBlank { cleanLabel.take(2).uppercase(Locale.ROOT) }
        val newKey = normalizedKey(cleanUrl)

        val list = loadShortcuts(ctx)
        val existingIdx = list.indexOfFirst { normalizedKey(it.url) == newKey }
        if (existingIdx >= 0) {
            list[existingIdx] = ShortcutItem(cleanLabel, cleanUrl, cleanIcon)
            writeShortcuts(ctx, list)
            ensureBookmarkLocked(ctx, cleanLabel, cleanUrl)
            return true
        }

        if (list.size >= MAX_SHORTCUTS) return false
        list.add(ShortcutItem(cleanLabel, cleanUrl, cleanIcon))
        writeShortcuts(ctx, list)
        ensureBookmarkLocked(ctx, cleanLabel, cleanUrl)
        return true
    }

    /**
     * Atualiza título e URL do atalho mantendo sua posição na Home e também atualiza
     * o favorito correspondente em `bookmarks` se a URL bater (comparação normalizada).
     */
    @Synchronized
    fun updateShortcut(ctx: Context, oldUrl: String, newTitle: String, newUrl: String): Boolean {
        val oldKey = normalizedKey(oldUrl)
        if (oldKey.isEmpty()) return false
        val cleanUrl = UrlUtils.normalizeShortcutUrl(newUrl) ?: return false
        val cleanLabel = newTitle.trim().ifBlank { UrlUtils.extractHost(cleanUrl) ?: cleanUrl }
        val icon = cleanLabel.take(2).uppercase(Locale.ROOT)
        val newKey = normalizedKey(cleanUrl)

        val list = loadShortcuts(ctx)
        val idx = list.indexOfFirst { normalizedKey(it.url) == oldKey }
        if (idx < 0) return false

        list[idx] = ShortcutItem(cleanLabel, cleanUrl, icon)
        // Evita duplicata caso a nova URL já existisse em outra posição.
        if (newKey != oldKey) {
            for (i in list.indices.reversed()) {
                if (i != idx && normalizedKey(list[i].url) == newKey) {
                    list.removeAt(i)
                }
            }
        }
        writeShortcuts(ctx, list)

        // Sincroniza título e URL do favorito correspondente se a URL antiga bater.
        val bmList = loadBookmarks(ctx)
        var bmChanged = false
        for (i in bmList.indices) {
            if (normalizedKey(bmList[i].url) == oldKey) {
                val existing = bmList[i]
                bmList[i] = existing.copy(title = cleanLabel, url = cleanUrl)
                bmChanged = true
            }
        }
        if (bmChanged) {
            // Remove eventuais duplicatas de bookmark geradas pela troca de URL.
            val seen = HashSet<String>()
            bmList.removeAll { item ->
                val k = normalizedKey(item.url)
                k.isNotEmpty() && !seen.add(k)
            }
            writeSavedList(ctx, KEY_BOOKMARKS, bmList)
        }
        return true
    }

    /**
     * Salva a nova ordem dos atalhos da tela inicial (deduplicando por URL normalizada
     * e respeitando o limite máximo [MAX_SHORTCUTS]).
     */
    @Synchronized
    fun reorderShortcuts(ctx: Context, ordered: List<ShortcutItem>) {
        val sanitized = mutableListOf<ShortcutItem>()
        val seen = HashSet<String>()
        for (item in ordered) {
            val cleanUrl = UrlUtils.normalizeShortcutUrl(item.url) ?: continue
            val key = normalizedKey(cleanUrl)
            if (key.isEmpty() || !seen.add(key)) continue
            val cleanLabel = item.label.trim().ifBlank { UrlUtils.extractHost(cleanUrl) ?: cleanUrl }
            val cleanIcon = item.iconText.trim().ifBlank { cleanLabel.take(2).uppercase(Locale.ROOT) }
            sanitized.add(ShortcutItem(cleanLabel, cleanUrl, cleanIcon))
            if (sanitized.size >= MAX_SHORTCUTS) break
        }
        shortcutsCache = sanitized
        shortcutsDirty = false
        val appCtx = ctx.applicationContext
        appContext = appCtx
        prefs(appCtx).edit().putString(KEY_SHORTCUTS, encodeShortcuts(sanitized)).apply()
    }

    @Synchronized
    fun addOrUpdateShortcut(ctx: Context, label: String, url: String, oldUrl: String? = null): Boolean {
        val cleanUrl = UrlUtils.normalizeShortcutUrl(url) ?: return false
        val cleanLabel = label.trim().ifBlank { UrlUtils.extractHost(cleanUrl) ?: cleanUrl }
        val icon = cleanLabel.take(2).uppercase(Locale.ROOT)
        if (!oldUrl.isNullOrBlank()) {
            if (updateShortcut(ctx, oldUrl, cleanLabel, cleanUrl)) {
                return true
            }
        }
        return addShortcut(ctx, ShortcutItem(cleanLabel, cleanUrl, icon))
    }

    @Synchronized
    fun removeShortcut(ctx: Context, url: String): Boolean {
        val key = normalizedKey(url)
        if (key.isEmpty()) return false
        val list = loadShortcuts(ctx)
        val removed = list.removeAll { normalizedKey(it.url) == key }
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
        val q = query.trim()
        val list = loadHistory(ctx)
        if (q.isEmpty()) return list.toList()
        return list.filter {
            it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true)
        }
    }

    /** Busca direta sem alocacoes extras para sugestoes da omnibox. */
    @Synchronized
    fun searchSuggestions(ctx: Context, query: String, limit: Int = 6): List<SavedItem> {
        val needle = query.trim()
        if (needle.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<SavedItem>(limit)
        val seenUrls = HashSet<String>(limit * 2)

        for (item in loadBookmarks(ctx)) {
            if (out.size >= limit) return out
            if ((item.url.contains(needle, ignoreCase = true) || item.title.contains(needle, ignoreCase = true)) &&
                seenUrls.add(item.url)
            ) out.add(item)
        }
        for (sc in loadShortcuts(ctx)) {
            if (out.size >= limit) return out
            if ((sc.url.contains(needle, ignoreCase = true) || sc.label.contains(needle, ignoreCase = true)) &&
                seenUrls.add(sc.url)
            ) out.add(SavedItem(title = sc.label, url = sc.url, time = 0L, folder = ""))
        }
        for (item in loadHistory(ctx)) {
            if (out.size >= limit) return out
            if ((item.url.contains(needle, ignoreCase = true) || item.title.contains(needle, ignoreCase = true)) &&
                seenUrls.add(item.url)
            ) out.add(item)
        }
        return out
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
        historyDirty = false
        val appCtx = ctx.applicationContext
        appContext = appCtx
        ioExecutor.execute {
            prefs(appCtx).edit().putString(KEY_HISTORY, "[]").apply()
        }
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
