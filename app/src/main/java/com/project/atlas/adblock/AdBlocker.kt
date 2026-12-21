package com.project.atlas.adblock

import android.content.Context
import android.webkit.WebResourceResponse
import com.project.atlas.data.AppSettings
import com.project.atlas.data.SiteSettingsStore
import java.io.ByteArrayInputStream
import java.io.File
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
        val thirdPartyBlockedDomains: Set<String>,
        val allowedDomains: Set<String>,
        val thirdPartyAllowedDomains: Set<String>,
        val whitelist: Set<String>,
        val subscriptionRuleCount: Int
    )

    class ParsedRules {
        val blocked = HashSet<String>(1024)
        val thirdPartyBlocked = HashSet<String>(256)
        val allowed = HashSet<String>(128)
        val thirdPartyAllowed = HashSet<String>(64)
        val ruleCount: Int get() = blocked.size + thirdPartyBlocked.size + allowed.size + thirdPartyAllowed.size
    }

    @Volatile var enabled: Boolean = true
        private set

    @Volatile var builtinEnabled: Boolean = true
        private set

    @Volatile private var snapshot: FilterSnapshot = FilterSnapshot(
        blockedDomains = coreHosts,
        thirdPartyBlockedDomains = emptySet(),
        allowedDomains = emptySet(),
        thirdPartyAllowedDomains = emptySet(),
        whitelist = emptySet(),
        subscriptionRuleCount = 0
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
        snapshot = snapshot.copy(whitelist = wl)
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

    fun applySubscriptionRules(parsed: ParsedRules) {
        val base = if (builtinEnabled) coreHosts else emptySet()
        val merged = HashSet<String>(base.size + parsed.blocked.size).apply {
            addAll(base)
            addAll(parsed.blocked)
        }
        snapshot = FilterSnapshot(
            blockedDomains = merged,
            thirdPartyBlockedDomains = HashSet(parsed.thirdPartyBlocked),
            allowedDomains = HashSet(parsed.allowed),
            thirdPartyAllowedDomains = HashSet(parsed.thirdPartyAllowed),
            whitelist = snapshot.whitelist,
            subscriptionRuleCount = parsed.ruleCount
        )
    }

    fun clearSubscriptionRules() {
        snapshot = snapshot.copy(
            blockedDomains = if (builtinEnabled) coreHosts else emptySet(),
            thirdPartyBlockedDomains = emptySet(),
            allowedDomains = emptySet(),
            thirdPartyAllowedDomains = emptySet(),
            subscriptionRuleCount = 0
        )
    }

    fun parseCustomRules(raw: String, out: ParsedRules): Int {
        if (raw.isBlank()) return 0
        var added = 0
        raw.lineSequence().forEach { line ->
            if (parseRuleLine(line, out)) added++
        }
        return added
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
        val thirdParty = isThirdParty(target, normPage)
        if (matchesDomainSet(target, snap.allowedDomains)) return false
        if (thirdParty && matchesDomainSet(target, snap.thirdPartyAllowedDomains)) return false

        val blocked = matchesDomainSet(target, snap.blockedDomains) ||
            (thirdParty && matchesDomainSet(target, snap.thirdPartyBlockedDomains))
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

    fun emptyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 200, "OK",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0))
    )

    fun parseFilterFile(file: File, out: ParsedRules): Int {
        if (!file.exists() || !file.isFile) return 0
        var added = 0
        runCatching {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (raw in lines) if (parseRuleLine(raw, out)) added++
            }
        }
        return added
    }

    private fun parseRuleLine(rawLine: String, out: ParsedRules): Boolean {
        if (rawLine.length > 512) return false
        val line = rawLine.trim()
        if (line.isEmpty()) return false
        val first = line[0]
        if (first == '!' || first == '#' || first == '[') return false
        if (line.contains("##") || line.contains("#@#") || line.contains("#?#")) return false

        if (line.startsWith("0.0.0.0") || line.startsWith("127.0.0.1")) {
            val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                val host = normalizeHost(parts[1].substringBefore('#')) ?: return false
                if (isValidDomain(host)) return out.blocked.add(host)
            }
            return false
        }

        val isException = line.startsWith("@@||")
        val body = when {
            isException -> line.substring(4)
            line.startsWith("||") -> line.substring(2)
            else -> return false
        }
        val dollarIdx = body.indexOf('$')
        val pattern = if (dollarIdx >= 0) body.substring(0, dollarIdx) else body
        val optionsStr = if (dollarIdx >= 0) body.substring(dollarIdx + 1) else ""
        val cleanDomain = pattern.trimEnd('^', '|').substringBefore(':')
        if (cleanDomain.contains('/') || cleanDomain.contains('*') || cleanDomain.contains('?')) return false
        val host = normalizeHost(cleanDomain) ?: return false
        if (!isValidDomain(host)) return false

        var thirdPartyOnly = false
        if (optionsStr.isNotEmpty()) {
            for (opt in optionsStr.lowercase(Locale.ROOT).split(',')) {
                when (opt.trim()) {
                    "third-party", "3p" -> thirdPartyOnly = true
                    "~third-party", "first-party", "1p" -> return false
                    "important", "" -> {}
                    else -> return false
                }
            }
        }
        return when {
            isException && thirdPartyOnly -> out.thirdPartyAllowed.add(host)
            isException -> out.allowed.add(host)
            thirdPartyOnly -> out.thirdPartyBlocked.add(host)
            else -> out.blocked.add(host)
        }
    }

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

    private fun isThirdParty(targetHost: String, pageHost: String?): Boolean {
        if (pageHost.isNullOrEmpty() || targetHost == pageHost) return false
        if (targetHost.endsWith(".$pageHost") || pageHost.endsWith(".$targetHost")) return false
        return baseDomain(targetHost) != baseDomain(pageHost)
    }

    private fun baseDomain(host: String): String {
        val lastDot = host.lastIndexOf('.')
        if (lastDot < 0) return host
        val secondLast = host.lastIndexOf('.', lastDot - 1)
        return if (secondLast < 0) host else host.substring(secondLast + 1)
    }

    private fun isValidDomain(host: String): Boolean {
        if (host.length < 3 || host.length > 253 || !host.contains('.')) return false
        if (host == "localhost" || host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        return host.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' }
    }

    internal fun normalizeHost(host: String?): String? =
        host?.trim()?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.')?.takeIf { it.isNotEmpty() }
}
