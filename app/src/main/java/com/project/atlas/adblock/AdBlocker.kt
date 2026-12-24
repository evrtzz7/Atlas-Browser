package com.project.atlas.adblock

import android.content.Context
import android.net.Uri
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
        // Google / Meta / Microsoft / TikTok / X ads & analytics
        "doubleclick.net", "doubleclick.com", "googlesyndication.com",
        "pagead2.googlesyndication.com", "googleadservices.com",
        "google-analytics.com", "adservice.google.com", "adservice.google.com.br",
        "tpc.googlesyndication.com", "partner.googleadservices.com",
        "ads.youtube.com", "ads.google.com", "fundingchoicesmessages.google.com",
        "analytics.tiktok.com", "ads-twitter.com", "ads-api.twitter.com",
        "bat.bing.com", "ads.linkedin.com", "px.ads.linkedin.com",
        "connect.facebook.net", "an.facebook.com", "ads.yahoo.com",
        "advertising.com", "adroll.com", "amazon-adsystem.com",

        // Major programmatic ad exchanges & SSPs/DSPs
        "adnxs.com", "criteo.com", "criteo.net", "pubmatic.com",
        "rubiconproject.com", "openx.net", "smartadserver.com",
        "adsrvr.org", "casalemedia.com", "indexww.com", "yieldmo.com",
        "contextweb.com", "lijit.com", "sovrn.com", "media.net",
        "sharethrough.com", "triplelift.com", "33across.com",
        "improvedigital.com", "teads.tv", "gumgum.com", "kargo.com",
        "spotxchange.com", "spotx.tv", "tremorhub.com", "stickyadstv.com",
        "appnexus.com", "adform.net", "adtechus.com", "turn.com",
        "bidswitch.net", "ipredictive.com", "simpli.fi", "stackadapt.com",
        "bidgear.com", "admanmedia.com", "connatix.com", "primis.tech",
        "vidoomy.com", "ex.co", "minutemedia.com", "zedo.com",

        // Native ads & clickbait widgets
        "taboola.com", "outbrain.com", "mgid.com", "revcontent.com",
        "contentad.net", "zergnet.com", "nativo.com", "dianomi.com",
        "adblade.com", "idealmedia.io", "jsc.mgid.com", "servicer.mgid.com",
        "lentainform.com", "marketgid.com", "adnow.com", "engageya.com",

        // Aggressive popup, popunder, redirect & interstitial networks
        "popads.net", "popcash.net", "popmyads.com", "propellerads.com",
        "propellerclick.com", "adsterra.com", "adsterratools.com",
        "highperformanceformat.com", "highcpmgate.com", "highcpmrevenuenetwork.com",
        "profitabledisplaynetwork.com", "profitablecpmrate.com", "effectivegatecpm.com",
        "topcreativeformat.com", "effectivedisplaycontent.com", "pl25.com",
        "hilltopads.com", "hilltopads.net", "clickadu.com", "clkadu.com",
        "galaksion.com", "monetag.com", "alwingulla.com", "dolohen.com",
        "gloaphoo.net", "tzegilo.com", "upgulpinon.com", "whoursie.com",
        "oackorow.com", "acscdn.com", "onclickalgo.com", "onclickmax.com",
        "onclickperformance.com", "onclicksuper.com", "onclickpredictiv.com",
        "onclkds.com", "deloton.com", "go.oclasrv.com", "oclasrv.com",
        "admaven.com", "ad-maven.com", "d16fk4ms6rqz1v.cloudfront.net",
        "evadav.com", "richads.com", "richpush.co", "pushground.com",
        "rollerads.com", "pushhouse.com", "pushengage.com", "onesignal.com",
        "izooto.com", "gravitec.net", "webpushs.com", "notix.io",
        "bidvertiser.com", "clickaine.com", "directrev.com", "revenuehits.com",
        "adcash.com", "adk2x.com", "adreactor.com", "adskeeper.com",
        "adskeeper.co.uk", "adf.ly", "bc.vc", "ouo.press", "linkvertise.com",
        "shortest.com", "sh.st", "cuty.io", "exe.io", "fc.lc",
        "a-ads.com", "coinzilla.com", "bitmedia.io", "cointraffic.io",
        "infolinks.com", "chitika.com", "yllix.com", "yllixcdn.com",
        "popunder.net", "popunder.ru", "clicksor.com", "cpalead.com",
        "cpagrip.com", "ogads.com", "adworkmedia.com", "monetizer.co",
        "los-pollos.com", "lospollos.com", "traffforce.com", "mobidea.com",
        "zeropark.com", "tonics.com", "voluumtrk.com", "voluumtrk2.com",
        "bemobtracks.com", "binomtrack.com", "redtrack.io", "keitaro.io",
        "trk.adsterra.com", "go.track.com", "syndicate.com", "syndication.ad",

        // Streaming / manga / download / adult popunder & redirect networks
        "exoclick.com", "exosrv.com", "exdynsrv.com", "realsrv.com",
        "magsrv.com", "syndication.realsrv.com", "a.realsrv.com",
        "juicyads.com", "jads.co", "trafficjunky.net", "trafficjunky.com",
        "trafficstars.com", "tsyndicate.com", "ts-trk.com", "plugrush.com",
        "ero-advertising.com", "eroadvertising.com", "adxpansion.com",
        "adultadworld.com", "adnium.com", "clickadilla.com", "trafficfactory.biz",
        "trafficforce.com", "hubtraffic.com", "xlirdr.com", "go.xlirdr.com",
        "chaturbate.com", "bongacams.com", "stripchat.com", "livejasmin.com",
        "cam4.com", "camsoda.com", "myfreecams.com", "jerkmate.com",
        "brazzersnetwork.com", "dtscout.com", "s.magsrv.com", "a.magsrv.com",
        "a.labadena.com", "pemsrv.com", "a.pemsrv.com", "s.pemsrv.com",
        "wpadmngr.com", "bvtpk.com", "creative.mnaspm.com", "mnaspm.com",
        "myavlive.com", "awempire.com", "faphouse.com", "reature.com",

        // Mobile ad SDKs, trackers, session replay & telemetry
        "scorecardresearch.com", "moatads.com", "quantserve.com", "hotjar.com",
        "mixpanel.com", "appsflyer.com", "adjust.com", "branch.io",
        "kochava.com", "amplitude.com", "segment.io", "segment.com",
        "fullstory.com", "clarity.ms", "mouseflow.com", "luckyorange.com",
        "adcolony.com", "unityads.unity3d.com", "applovin.com", "vungle.com",
        "ironsrc.com", "chartboost.com", "inmobi.com", "startappservice.com",
        "adsafeprotected.com", "doubleverify.com", "comscore.com",
        "krxd.net", "bluekai.com", "demdex.net", "omtrdc.net",
        "agkn.com", "mathtag.com", "rlcdn.com", "tapad.com",
        "lotame.com", "crwdcntrl.net", "exelator.com", "eyeota.net",
        "newrelic.com", "nr-data.net", "bugsnag.com", "sentry-cdn.com",
        "histats.com", "statcounter.com", "mc.yandex.ru", "yandex.ru/ads",
        "an.yandex.ru", "mc.yandex.com", "smetrics.com", "2o7.net"
    )

    private val blockedSubresourcePathKeywords: Array<String> = arrayOf(
        "/pagead/", "/popunder", "/pop_under", "/pop-under", "/pop.js",
        "/pops.js", "/popscript", "/popup.js", "/popads", "/popcash",
        "/adserver", "/adservice", "/adscript", "/adview", "/adclick",
        "/ads/banner", "/ads/pop", "/ads/native", "/ads.js", "/adv.js",
        "/advert.js", "/advertisement", "/interstitial", "/directlink",
        "/clicktrack", "/click_track", "/syndication/tag", "/prebid",
        "/vast.xml", "/vpaid", "/ima3.js", "/exoclick", "/juicyads",
        "/adsterra", "/propeller", "/monetag", "/hilltopads", "/clickadu",
        "/trafficjunky", "/realsrv", "/magsrv", "/bnr_", "/aff_c?",
        "/offer.php?", "/track.php?", "/redirect.php?url="
    )

    private val redirectQueryIndicators: Array<String> = arrayOf(
        "popunder=", "pop_under=", "zoneid=", "banid=", "adunit=",
        "click_id=", "clickid=", "aff_id=", "subid=", "campaign_id=",
        "adspot=", "syndication="
    )

    data class FilterSnapshot(
        val blockedDomains: Set<String>,
        val whitelist: Set<String>
    )

    @Volatile var enabled: Boolean = true
        private set

    @Volatile var builtinEnabled: Boolean = true
        private set

    @Volatile private var extraAssetDomains: Set<String> = emptySet()
    @Volatile private var extraAssetPaths: Array<String> = emptyArray()
    @Volatile private var assetsLoadingStarted: Boolean = false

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
            blockedDomains = if (builtinEnabled) mergeDomains() else emptySet(),
            whitelist = wl
        )
        val sp = ctx.applicationContext.getSharedPreferences(PREF_STATS, Context.MODE_PRIVATE)
        statsPrefs = sp
        if (globalBlockedCount.get() == 0L) {
            globalBlockedCount.set(sp.getLong(KEY_TOTAL_BLOCKED, 0L))
        }
        loadAssetRulesAsync(ctx.applicationContext)
    }

    private fun mergeDomains(): Set<String> {
        val extra = extraAssetDomains
        if (extra.isEmpty()) return coreHosts
        return HashSet<String>(coreHosts.size + extra.size).apply {
            addAll(coreHosts)
            addAll(extra)
        }
    }

    private fun loadAssetRulesAsync(appCtx: Context) {
        if (assetsLoadingStarted) return
        synchronized(this) {
            if (assetsLoadingStarted) return
            assetsLoadingStarted = true
        }
        Thread {
            runCatching {
                val domains = HashSet<String>(3500)
                val paths = ArrayList<String>(64)
                appCtx.assets.open("adblock_rules.txt").bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val s = raw.trim().lowercase(Locale.ROOT)
                        if (s.isEmpty() || s.startsWith("!")) return@forEach
                        if (s.startsWith("||") && s.contains("^")) {
                            val host = s.substring(2).substringBefore("^").substringBefore("/")
                            if (host.contains(".") && !host.contains(" ")) {
                                domains.add(host)
                            }
                        } else if (s.startsWith("/") && s.length >= 4) {
                            paths.add(s)
                        }
                    }
                }
                if (domains.isNotEmpty() || paths.isNotEmpty()) {
                    extraAssetDomains = domains
                    extraAssetPaths = paths.toTypedArray()
                    val wl = snapshot.whitelist
                    if (builtinEnabled) {
                        snapshot = FilterSnapshot(
                            blockedDomains = mergeDomains(),
                            whitelist = wl
                        )
                    }
                }
            }
        }.apply {
            name = "atlas-adblock-assets"
            isDaemon = true
            start()
        }
    }

    fun formatStatusSummary(ctx: Context): String {
        if (!AppSettings.blockAds(ctx)) return "Desativado"
        val count = totalBlockedCount(ctx)
        val mb = String.format(Locale.US, "%.1f", estimatedSavedMb(ctx))
        return "Ativado: $count bloqueios, $mb MB economizados"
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

    fun shouldBlockUrl(
        ctx: Context,
        requestUrl: String?,
        requestHost: String?,
        pageHost: String?,
        isMainFrame: Boolean,
        tabId: String?
    ): Boolean {
        if (isMainFrame) return false
        val perSite = if (!pageHost.isNullOrBlank()) SiteSettingsStore.get(ctx, pageHost)?.adBlockEnabled else null
        if (perSite == false) return false
        if (perSite == null && !enabled) return false

        val snap = snapshot
        val normPage = normalizeHost(pageHost)
        if (normPage != null && matchesDomainSet(normPage, snap.whitelist)) return false

        if (isBlocked(requestHost, pageHost, tabId)) return true

        val lowerUrl = requestUrl?.lowercase(Locale.ROOT) ?: return false
        if (lowerUrl.isNotEmpty() && builtinEnabled) {
            for (kw in blockedSubresourcePathKeywords) {
                if (lowerUrl.contains(kw)) {
                    recordBlocked(tabId)
                    return true
                }
            }
            for (kw in extraAssetPaths) {
                if (lowerUrl.contains(kw)) {
                    recordBlocked(tabId)
                    return true
                }
            }
        }
        return false
    }

    /**
     * Blocks top-level redirects / popunders / forced ad navigations before the WebView loads them.
     */
    fun shouldBlockNavigation(
        ctx: Context,
        targetUrl: String?,
        fromHost: String?,
        hasGesture: Boolean,
        isRedirect: Boolean,
        tabId: String?
    ): Boolean {
        val raw = targetUrl?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "http" && scheme != "https") return false

        val perSite = if (!fromHost.isNullOrBlank()) SiteSettingsStore.get(ctx, fromHost)?.adBlockEnabled else null
        if (perSite == false) return false
        if (perSite == null && !enabled) return false

        val snap = snapshot
        val normFrom = normalizeHost(fromHost)
        if (normFrom != null && matchesDomainSet(normFrom, snap.whitelist)) return false

        val targetHost = normalizeHost(uri.host) ?: return false
        // If navigating directly inside the same root domain, allow
        if (normFrom != null && isSameRootDomain(normFrom, targetHost)) return false

        if (matchesDomainSet(targetHost, snap.blockedDomains)) {
            recordBlocked(tabId)
            return true
        }

        val lowerUrl = raw.lowercase(Locale.ROOT)
        if (builtinEnabled && !hasGesture && isRedirect) {
            for (kw in blockedSubresourcePathKeywords) {
                if (lowerUrl.contains(kw)) {
                    recordBlocked(tabId)
                    return true
                }
            }
        }
        if (builtinEnabled && isCrossOriginAdRedirect(lowerUrl, hasGesture, isRedirect)) {
            recordBlocked(tabId)
            return true
        }
        return false
    }

    fun isAdHost(host: String?): Boolean {
        val target = normalizeHost(host) ?: return false
        return matchesDomainSet(target, snapshot.blockedDomains)
    }

    fun isAdUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
        if (isAdHost(uri.host)) return true
        val lower = raw.lowercase(Locale.ROOT)
        for (kw in blockedSubresourcePathKeywords) {
            if (lower.contains(kw)) return true
        }
        return false
    }

    fun isBlocked(host: String?, pageHost: String? = null, tabId: String? = null): Boolean {
        val target = normalizeHost(host) ?: return false
        val snap = snapshot
        val normPage = normalizeHost(pageHost)
        if (normPage != null && matchesDomainSet(normPage, snap.whitelist)) return false
        val blocked = matchesDomainSet(target, snap.blockedDomains)
        if (blocked) {
            recordBlocked(tabId)
        }
        return blocked
    }

    fun recordExternalBlock(tabId: String?) {
        recordBlocked(tabId)
    }

    private fun recordBlocked(tabId: String?) {
        globalBlockedCount.incrementAndGet()
        if (!tabId.isNullOrEmpty()) {
            perTabBlockedCount.computeIfAbsent(tabId) { AtomicInteger(0) }.incrementAndGet()
        }
    }

    private fun isCrossOriginAdRedirect(lowerUrl: String, hasGesture: Boolean, isRedirect: Boolean): Boolean {
        var hits = 0
        for (ind in redirectQueryIndicators) {
            if (lowerUrl.contains(ind)) {
                hits++
                if (hits >= 2) return true
            }
        }
        if (!hasGesture && isRedirect && hits >= 1) return true
        return false
    }

    private fun isSameRootDomain(a: String, b: String): Boolean {
        if (a == b) return true
        val pa = rootDomain(a)
        val pb = rootDomain(b)
        return pa.isNotEmpty() && pa == pb
    }

    private fun rootDomain(host: String): String {
        val parts = host.split('.')
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host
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
