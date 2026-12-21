package com.project.atlas.adblock

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object FilterSubscriptionManager {
    private const val PREF_KEY_SUBS = "adblock_subscriptions_json"
    private const val CACHE_DIR_NAME = "adblock"
    private const val MAX_LIST_BYTES = 5L * 1024L * 1024L
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val AUTO_UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L

    data class FilterSubscription(
        val id: String,
        val name: String,
        val url: String,
        val enabled: Boolean,
        val lastUpdatedMs: Long = 0L,
        val ruleCount: Int = 0,
        val isDefault: Boolean = false
    )

    data class UpdateResult(val succeeded: Int, val failed: Int, val totalRulesLoaded: Int)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Atlas-FilterSync").apply { isDaemon = true }
    }
    private val autoUpdateChecked = AtomicBoolean(false)
    private val updateInFlight = AtomicBoolean(false)

    private fun defaultSubs(): List<FilterSubscription> = listOf(
        FilterSubscription("easylist", "EasyList", "https://easylist.to/easylist/easylist.txt", false, isDefault = true),
        FilterSubscription("adguard_es_pt", "Adguard filter (Spanish/Portuguese)", "https://filters.adtidy.org/extension/ublock/filters/9.txt", false, isDefault = true),
        FilterSubscription("easyprivacy", "Easylist Privacy", "https://easylist.to/easylist/easyprivacy.txt", false, isDefault = true),
        FilterSubscription("easylist_warning", "Easylist Warning Removal", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", false, isDefault = true),
        FilterSubscription("stevenblack", "StevenBlack Hosts", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", false, isDefault = true)
    )

    private fun cacheDir(ctx: Context): File =
        File(ctx.applicationContext.filesDir, CACHE_DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun cacheFile(ctx: Context, id: String): File =
        File(cacheDir(ctx), "${id.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.txt")

    @Synchronized
    fun listSubscriptions(ctx: Context): List<FilterSubscription> {
        val sp = PreferenceManager.getDefaultSharedPreferences(ctx.applicationContext)
        val raw = sp.getString(PREF_KEY_SUBS, null)
        if (raw.isNullOrBlank()) return defaultSubs().also { saveSubscriptions(ctx, it) }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url")
                if (!url.startsWith("https://", ignoreCase = true)) return@mapNotNull null
                FilterSubscription(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name").ifBlank { url },
                    url = url,
                    enabled = o.optBoolean("enabled", false),
                    lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
                    ruleCount = o.optInt("ruleCount", 0),
                    isDefault = o.optBoolean("isDefault", false)
                )
            }
        }.getOrElse { defaultSubs().also { saveSubscriptions(ctx, it) } }
    }

    @Synchronized
    private fun saveSubscriptions(ctx: Context, list: List<FilterSubscription>) {
        val arr = JSONArray()
        for (s in list) {
            arr.put(JSONObject().apply {
                put("id", s.id); put("name", s.name); put("url", s.url)
                put("enabled", s.enabled); put("lastUpdatedMs", s.lastUpdatedMs)
                put("ruleCount", s.ruleCount); put("isDefault", s.isDefault)
            })
        }
        PreferenceManager.getDefaultSharedPreferences(ctx.applicationContext)
            .edit().putString(PREF_KEY_SUBS, arr.toString()).apply()
    }

    fun addCustom(ctx: Context, name: String, rawUrl: String): FilterSubscription? {
        val url = rawUrl.trim()
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val cur = listSubscriptions(ctx)
        if (cur.any { it.url.equals(url, ignoreCase = true) }) return null
        val sub = FilterSubscription("custom_${UUID.randomUUID().toString().take(8)}", name.trim().ifBlank { url }, url, true, isDefault = false)
        saveSubscriptions(ctx, cur + sub)
        return sub
    }

    fun setEnabled(ctx: Context, id: String, enabled: Boolean) {
        val appCtx = ctx.applicationContext
        saveSubscriptions(appCtx, listSubscriptions(appCtx).map { if (it.id == id) it.copy(enabled = enabled) else it })
        executor.execute { reloadCached(appCtx) }
    }

    fun remove(ctx: Context, id: String): Boolean {
        val cur = listSubscriptions(ctx)
        val t = cur.find { it.id == id } ?: return false
        if (t.isDefault) return false
        saveSubscriptions(ctx, cur.filterNot { it.id == id })
        executor.execute {
            runCatching { cacheFile(ctx, id).delete() }
            reloadCached(ctx.applicationContext)
        }
        return true
    }

    fun loadCachedAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        executor.execute { reloadCached(appCtx) }
    }

    fun autoUpdateIfStale(ctx: Context, maxAgeMs: Long = AUTO_UPDATE_INTERVAL_MS) {
        if (!autoUpdateChecked.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        executor.execute {
            reloadCached(appCtx)
            val now = System.currentTimeMillis()
            val enabled = listSubscriptions(appCtx).filter { it.enabled }
            val hasStale = enabled.any { it.lastUpdatedMs <= 0L || (now - it.lastUpdatedMs) > maxAgeMs }
            if (hasStale && updateInFlight.compareAndSet(false, true)) {
                try {
                    updateAllEnabledInternal(appCtx)
                } finally {
                    updateInFlight.set(false)
                }
            }
        }
    }

    fun updateAllEnabled(ctx: Context, onComplete: ((UpdateResult) -> Unit)? = null) {
        val appCtx = ctx.applicationContext
        executor.execute {
            if (!updateInFlight.compareAndSet(false, true)) {
                val total = reloadCached(appCtx)
                onComplete?.let { cb -> mainHandler.post { cb(UpdateResult(0, 0, total)) } }
                return@execute
            }
            val result = try {
                updateAllEnabledInternal(appCtx)
            } finally {
                updateInFlight.set(false)
            }
            onComplete?.let { cb -> mainHandler.post { cb(result) } }
        }
    }

    private fun updateAllEnabledInternal(appCtx: Context): UpdateResult {
        val subs = listSubscriptions(appCtx).toMutableList()
        var ok = 0; var fail = 0
        for (i in subs.indices) {
            val sub = subs[i]
            if (!sub.enabled) continue
            try {
                val f = downloadToCache(appCtx, sub)
                val probe = AdBlocker.ParsedRules()
                val count = AdBlocker.parseFilterFile(f, probe)
                subs[i] = sub.copy(lastUpdatedMs = System.currentTimeMillis(), ruleCount = count)
                ok++
            } catch (_: Throwable) {
                fail++
            }
        }
        saveSubscriptions(appCtx, subs)
        val total = reloadCached(appCtx)
        return UpdateResult(ok, fail, total)
    }

    private fun reloadCached(ctx: Context): Int {
        val enabledSubs = listSubscriptions(ctx).filter { it.enabled }
        val customRaw = com.project.atlas.data.AppSettings.adblockCustomFilters(ctx)
        if (enabledSubs.isEmpty() && customRaw.isBlank()) {
            AdBlocker.clearSubscriptionRules()
            return 0
        }
        val merged = AdBlocker.ParsedRules()
        for (sub in enabledSubs) {
            val f = cacheFile(ctx, sub.id)
            if (f.exists()) AdBlocker.parseFilterFile(f, merged)
        }
        AdBlocker.parseCustomRules(customRaw, merged)
        AdBlocker.applySubscriptionRules(merged)
        return merged.ruleCount
    }

    private fun downloadToCache(ctx: Context, sub: FilterSubscription): File {
        val target = cacheFile(ctx, sub.id)
        val tmp = File(cacheDir(ctx), "${sub.id}.tmp")
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(sub.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_LIST_BYTES) throw IllegalStateException("Lista excede 5 MB")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true).also { tmp.delete() }
            return target
        } finally {
            conn?.disconnect()
            if (tmp.exists()) tmp.delete()
        }
    }
}
