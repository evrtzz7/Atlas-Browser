package com.project.atlas.adblock

import android.content.Context
import android.webkit.WebResourceResponse
import com.project.atlas.data.AppSettings
import com.project.atlas.data.SiteSettingsStore
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object AdBlocker {
    private val coreHosts: Set<String> = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "google-analytics.com", "adservice.google.com", "adnxs.com",
        "criteo.com", "criteo.net", "taboola.com", "outbrain.com",
        "scorecardresearch.com", "amazon-adsystem.com", "moatads.com",
        "pubmatic.com", "rubiconproject.com", "openx.net",
        "smartadserver.com", "adsrvr.org", "casalemedia.com",
        "quantserve.com", "hotjar.com", "mixpanel.com", "appsflyer.com",
        "pagead2.googlesyndication.com", "ads.youtube.com", "popads.net",
        "propellerads.com", "mgid.com", "doubleclick.com", "adcolony.com",
        "unityads.unity3d.com", "applovin.com", "vungle.com", "ironsrc.com",
        "advertising.com", "yieldmo.com", "revcontent.com", "zedo.com",
        "adsafeprotected.com", "analytics.tiktok.com", "ads-twitter.com", "bat.bing.com"
    )

    data class FilterSnapshot(
        val blockedDomains: Set<String>,
        val whitelist: Set<String>
    )

    @Volatile var enabled: Boolean = true
        private set

    @Volatile var builtinEnabled: Boolean = true
        private set

    @Volatile private var snapshot: FilterSnapshot = FilterSnapshot(
        blockedDomains = coreHosts,
        whitelist = emptySet()
    )

    private val globalBlockedCount = AtomicLong(0L)
    private val perTabBlockedCount = ConcurrentHashMap<String, AtomicInteger>()

    private const val PREF_STATS = "atlas_adblock_stats"
    private const val KEY_TOTAL_BLOCKED = "total_blocked"
    private const val ESTIMATED_KB_PER_AD = 57.8

    @Volatile private var statsPrefs: android.content.SharedPreferences? = null

    fun syncFromPrefs(ctx: Context) {
        enabled = AppSettings.blockAds(ctx)
        builtinEnabled = AppSettings.adblockBuiltinEnabled(ctx)
        val wl = AppSettings.adblockWhitelist(ctx).mapNotNull { normalizeHost(it) }.toSet()
        snapshot = FilterSnapshot(
            blockedDomains = if (builtinEnabled) coreHosts else emptySet(),
            whitelist = wl
        )
        val sp = ctx.applicationContext.getSharedPreferences(PREF_STATS, Context.MODE_PRIVATE)
        statsPrefs = sp
        if (globalBlockedCount.get() == 0L) {
            globalBlockedCount.set(sp.getLong(KEY_TOTAL_BLOCKED, 0L))
        }
    }

    fun formatStatusSummary(ctx: Context): String {
        if (!AppSettings.blockAds(ctx)) return "Desativado"
        val count = totalBlockedCount(ctx)
        val mb = String.format(Locale.US, "%.1f", estimatedSavedMb(ctx))
        return "Ativado: $count anúncios bloqueados, $mb MB economizados"
    }

    fun totalBlockedCount(ctx: Context): Long {
        val sp = ctx.applicationContext.getSharedPreferences(PREF_STATS, Context.MODE_PRIVATE)
        val persisted = sp.getLong(KEY_TOTAL_BLOCKED, 0L)
        return maxOf(persisted, globalBlockedCount.get())
    }

    fun estimatedSavedMb(ctx: Context): Double =
        (totalBlockedCount(ctx) * ESTIMATED_KB_PER_AD) / 1024.0

    fun flushStats(ctx: Context) {
        val sp = ctx.applicationContext.getSharedPreferences(PREF_STATS, Context.MODE_PRIVATE)
        sp.edit().putLong(KEY_TOTAL_BLOCKED, globalBlockedCount.get()).apply()
    }

    fun shouldBlock(ctx: Context, requestHost: String?, pageHost: String?, isMainFrame: Boolean, tabId: String?): Boolean {
        if (isMainFrame) return false
        val perSite = if (!pageHost.isNullOrBlank()) SiteSettingsStore.get(ctx, pageHost)?.adBlockEnabled else null
        if (perSite == false) return false
        if (perSite == null && !enabled) return false
        return isBlocked(requestHost, pageHost, tabId)
    }

    fun isBlocked(host: String?, pageHost: String? = null, tabId: String? = null): Boolean {
        val target = normalizeHost(host) ?: return false
        val snap = snapshot
        val normPage = normalizeHost(pageHost)
        if (normPage != null && matchesDomainSet(normPage, snap.whitelist)) return false
        val blocked = matchesDomainSet(target, snap.blockedDomains)
        if (blocked) {
            val total = globalBlockedCount.incrementAndGet()
            if (total % 10L == 0L) {
                statsPrefs?.edit()?.putLong(KEY_TOTAL_BLOCKED, total)?.apply()
            }
            if (!tabId.isNullOrEmpty()) {
                perTabBlockedCount.computeIfAbsent(tabId) { AtomicInteger(0) }.incrementAndGet()
            }
        }
        return blocked
    }

    fun getTabBlockedCount(tabId: String?): Int =
        if (tabId.isNullOrEmpty()) 0 else perTabBlockedCount[tabId]?.get() ?: 0

    fun resetTabCounter(tabId: String?) {
        if (!tabId.isNullOrEmpty()) perTabBlockedCount.remove(tabId)
    }

    fun resetCounters() {
        globalBlockedCount.set(0L)
        perTabBlockedCount.clear()
        statsPrefs?.edit()?.putLong(KEY_TOTAL_BLOCKED, 0L)?.apply()
    }

    fun getSnapshotStats(): FilterSnapshot = snapshot

    private val EMPTY_BYTES = ByteArray(0)
    private val NO_STORE_HEADERS = mapOf("Cache-Control" to "no-store")

    fun emptyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 200, "OK",
        NO_STORE_HEADERS,
        ByteArrayInputStream(EMPTY_BYTES)
    )

    private fun matchesDomainSet(host: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var cur = host
        while (true) {
            if (set.contains(cur)) return true
            val dot = cur.indexOf('.')
            if (dot < 0) return false
            cur = cur.substring(dot + 1)
        }
    }

    internal fun normalizeHost(host: String?): String? =
        host?.trim()?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.')?.takeIf { it.isNotEmpty() }
}
