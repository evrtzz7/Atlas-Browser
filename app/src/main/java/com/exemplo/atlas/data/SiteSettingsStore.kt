package com.exemplo.atlas.data

import android.content.Context
import android.content.SharedPreferences
import com.exemplo.atlas.core.UrlUtils
import org.json.JSONArray
import org.json.JSONObject

data class SiteSettings(
    val host: String,
    val jsEnabled: Boolean? = null,
    val adBlockEnabled: Boolean? = null,
    val desktopMode: Boolean? = null,
    val darkMode: Boolean? = null,
    val webrtcDisabled: Boolean? = null,
    val thirdPartyCookies: Boolean? = null,
    val showImages: Boolean? = null,
    val popupsAllowed: Boolean? = null,
    val locationAllowed: Boolean? = null,
    val cameraAllowed: Boolean? = null,
    val micAllowed: Boolean? = null,
    val openAppAllowed: Boolean? = null,
    val redirectAllowed: Boolean? = null,
    val cosmeticRules: List<String> = emptyList()
) {
    fun isEmpty(): Boolean =
        jsEnabled == null && adBlockEnabled == null && desktopMode == null &&
            darkMode == null && webrtcDisabled == null && thirdPartyCookies == null &&
            showImages == null && popupsAllowed == null && locationAllowed == null &&
            cameraAllowed == null && micAllowed == null && openAppAllowed == null &&
            redirectAllowed == null && cosmeticRules.isEmpty()
}

data class ResolvedSiteSettings(
    val host: String,
    val jsEnabled: Boolean,
    val adBlockEnabled: Boolean,
    val desktopMode: Boolean,
    val darkMode: Boolean,
    val webrtcDisabled: Boolean,
    val thirdPartyCookies: Boolean,
    val showImages: Boolean,
    val popupsAllowed: Boolean,
    val locationAllowed: Boolean,
    val cameraAllowed: Boolean,
    val micAllowed: Boolean,
    val openAppAllowed: Boolean,
    val redirectAllowed: Boolean,
    val cosmeticRules: List<String>,
    val relaxedThisSession: Boolean
)

object SiteSettingsStore {
    private const val PREF = "atlas_site_settings"
    private const val KEY_MAP = "overrides"

    private var cache: MutableMap<String, SiteSettings>? = null
    private val sessionRelaxedHosts = mutableSetOf<String>()

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    @Synchronized
    fun relaxForSession(hostOrUrl: String?) {
        UrlUtils.normalizeHost(hostOrUrl)?.let { sessionRelaxedHosts.add(it) }
    }

    @Synchronized
    fun isRelaxedForSession(hostOrUrl: String?): Boolean {
        val h = UrlUtils.normalizeHost(hostOrUrl) ?: return false
        return sessionRelaxedHosts.contains(h)
    }

    @Synchronized
    fun addCosmeticRule(ctx: Context, hostOrUrl: String?, selector: String) {
        val clean = selector.trim()
        if (clean.isEmpty() || clean.length > 180) return
        update(ctx, hostOrUrl) { s ->
            if (s.cosmeticRules.contains(clean)) s else s.copy(cosmeticRules = s.cosmeticRules + clean)
        }
    }

    @Synchronized
    private fun load(ctx: Context): MutableMap<String, SiteSettings> {
        cache?.let { return it }
        val map = mutableMapOf<String, SiteSettings>()
        val raw = prefs(ctx).getString(KEY_MAP, "{}") ?: "{}"
        val root = runCatching { JSONObject(raw) }.getOrNull()
        if (root != null) {
            val keys = root.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val host = UrlUtils.normalizeHost(rawKey) ?: continue
                val obj = root.optJSONObject(rawKey) ?: continue
                val rules = mutableListOf<String>()
                val arr = obj.optJSONArray("cosmetic")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val r = arr.optString(i)
                        if (r.isNotBlank()) rules.add(r)
                    }
                }
                val s = SiteSettings(
                    host = host,
                    jsEnabled = obj.optNullableBoolean("js"),
                    adBlockEnabled = obj.optNullableBoolean("adblock"),
                    desktopMode = obj.optNullableBoolean("desktop"),
                    darkMode = obj.optNullableBoolean("dark"),
                    webrtcDisabled = obj.optNullableBoolean("webrtc_off"),
                    thirdPartyCookies = obj.optNullableBoolean("cookies_3p"),
                    showImages = obj.optNullableBoolean("images"),
                    popupsAllowed = obj.optNullableBoolean("popups"),
                    locationAllowed = obj.optNullableBoolean("location"),
                    cameraAllowed = obj.optNullableBoolean("camera"),
                    micAllowed = obj.optNullableBoolean("mic"),
                    openAppAllowed = obj.optNullableBoolean("open_app"),
                    redirectAllowed = obj.optNullableBoolean("redirect"),
                    cosmeticRules = rules
                )
                if (!s.isEmpty()) map[host] = s
            }
        }
        cache = map
        return map
    }

    private fun save(ctx: Context, map: Map<String, SiteSettings>) {
        val root = JSONObject()
        for ((host, s) in map) {
            if (s.isEmpty()) continue
            root.put(host, JSONObject().apply {
                s.jsEnabled?.let { put("js", it) }
                s.adBlockEnabled?.let { put("adblock", it) }
                s.desktopMode?.let { put("desktop", it) }
                s.darkMode?.let { put("dark", it) }
                s.webrtcDisabled?.let { put("webrtc_off", it) }
                s.thirdPartyCookies?.let { put("cookies_3p", it) }
                s.showImages?.let { put("images", it) }
                s.popupsAllowed?.let { put("popups", it) }
                s.locationAllowed?.let { put("location", it) }
                s.cameraAllowed?.let { put("camera", it) }
                s.micAllowed?.let { put("mic", it) }
                s.openAppAllowed?.let { put("open_app", it) }
                s.redirectAllowed?.let { put("redirect", it) }
                if (s.cosmeticRules.isNotEmpty()) {
                    put("cosmetic", JSONArray(s.cosmeticRules))
                }
            })
        }
        prefs(ctx).edit().putString(KEY_MAP, root.toString()).apply()
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? =
        if (has(key) && !isNull(key)) optBoolean(key) else null

    @Synchronized
    fun get(ctx: Context, hostOrUrl: String?): SiteSettings? {
        var cur = UrlUtils.normalizeHost(hostOrUrl) ?: return null
        val map = load(ctx)
        while (true) {
            map[cur]?.let { return it }
            val dot = cur.indexOf('.')
            if (dot < 0) return null
            cur = cur.substring(dot + 1)
        }
    }

    @Synchronized
    fun resolve(ctx: Context, hostOrUrl: String?): ResolvedSiteSettings {
        val host = UrlUtils.normalizeHost(hostOrUrl).orEmpty()
        val o = if (host.isNotEmpty()) get(ctx, host) else null
        val relaxed = host.isNotEmpty() && sessionRelaxedHosts.contains(host)
        return ResolvedSiteSettings(
            host = host,
            jsEnabled = o?.jsEnabled ?: AppSettings.jsEnabled(ctx),
            adBlockEnabled = if (relaxed) false else (o?.adBlockEnabled ?: AppSettings.blockAds(ctx)),
            desktopMode = o?.desktopMode ?: AppSettings.desktopMode(ctx),
            darkMode = o?.darkMode ?: AppSettings.algorithmicDark(ctx),
            webrtcDisabled = if (relaxed) false else (o?.webrtcDisabled ?: AppSettings.webrtcBlock(ctx)),
            thirdPartyCookies = o?.thirdPartyCookies ?: AppSettings.thirdPartyCookies(ctx),
            showImages = o?.showImages ?: AppSettings.showImages(ctx),
            popupsAllowed = o?.popupsAllowed ?: false,
            locationAllowed = o?.locationAllowed ?: true,
            cameraAllowed = o?.cameraAllowed ?: true,
            micAllowed = o?.micAllowed ?: true,
            openAppAllowed = o?.openAppAllowed ?: true,
            redirectAllowed = o?.redirectAllowed ?: true,
            cosmeticRules = if (relaxed) emptyList() else (o?.cosmeticRules ?: emptyList()),
            relaxedThisSession = relaxed
        )
    }

    @Synchronized
    fun update(ctx: Context, hostOrUrl: String?, transform: (SiteSettings) -> SiteSettings) {
        val host = UrlUtils.normalizeHost(hostOrUrl) ?: return
        val map = load(ctx)
        val updated = transform(map[host] ?: SiteSettings(host = host)).copy(host = host)
        if (updated.isEmpty()) map.remove(host) else map[host] = updated
        save(ctx, map)
    }

    @Synchronized
    fun remove(ctx: Context, hostOrUrl: String?) {
        val host = UrlUtils.normalizeHost(hostOrUrl) ?: return
        val map = load(ctx)
        if (map.remove(host) != null) save(ctx, map)
    }

    @Synchronized
    fun allHosts(ctx: Context): List<String> = load(ctx).keys.sorted()

    fun exportJson(ctx: Context): JSONObject =
        runCatching { JSONObject(prefs(ctx).getString(KEY_MAP, "{}") ?: "{}") }.getOrDefault(JSONObject())

    @Synchronized
    fun importJson(ctx: Context, obj: JSONObject) {
        prefs(ctx).edit().putString(KEY_MAP, obj.toString()).apply()
        cache = null
    }
}
