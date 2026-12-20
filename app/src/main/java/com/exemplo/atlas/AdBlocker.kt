package com.exemplo.atlas

import android.content.Context
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object AdBlocker {
    private val blockedHosts: HashSet<String> = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "google-analytics.com", "adservice.google.com", "adnxs.com",
        "criteo.com", "criteo.net", "taboola.com", "outbrain.com",
        "scorecardresearch.com", "amazon-adsystem.com", "moatads.com",
        "pubmatic.com", "rubiconproject.com", "openx.net",
        "smartadserver.com", "adsrvr.org", "casalemedia.com",
        "quantserve.com", "hotjar.com", "mixpanel.com", "appsflyer.com",
        "pagead2.googlesyndication.com", "ads.youtube.com", "popads.net",
        "propellerads.com", "mgid.com"
    )

    @Volatile
    var enabled: Boolean = true
        private set

    private val whitelist: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val blockedCount = AtomicLong(0L)
    private val perPageBlocked = ConcurrentHashMap<String, AtomicInteger>()

    fun syncFromPrefs(ctx: Context) {
        enabled = AppSettings.blockAds(ctx)
        whitelist.clear()
        AppSettings.adblockWhitelist(ctx).forEach { d ->
            normalizeHost(d)?.let(whitelist::add)
        }
    }

    fun isBlocked(host: String?, pageHost: String? = null): Boolean {
        if (!enabled) return false
        val target = normalizeHost(host) ?: return false
        if (isWhitelisted(pageHost)) return false
        var h = target
        while (true) {
            if (blockedHosts.contains(h)) {
                blockedCount.incrementAndGet()
                normalizeHost(pageHost)?.let { ph ->
                    perPageBlocked.computeIfAbsent(ph) { AtomicInteger(0) }.incrementAndGet()
                }
                return true
            }
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }

    fun isWhitelisted(host: String?): Boolean {
        val h = normalizeHost(host) ?: return false
        var cur = h
        while (true) {
            if (whitelist.contains(cur)) return true
            val dot = cur.indexOf('.')
            if (dot < 0) return false
            cur = cur.substring(dot + 1)
        }
    }

    fun resetCounter() {
        blockedCount.set(0L)
        perPageBlocked.clear()
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun normalizeHost(host: String?): String? =
        host?.trim()?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() }
}
