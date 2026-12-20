package com.exemplo.atlas.data

import android.content.Context
import android.content.SharedPreferences
import com.exemplo.atlas.core.UrlUtils
import org.json.JSONObject

data class SiteSettings(
    val host: String,
    val jsEnabled: Boolean? = null,
    val adBlockEnabled: Boolean? = null,
    val desktopMode: Boolean? = null,
    val darkMode: Boolean? = null,
    val webrtcDisabled: Boolean? = null,
    val thirdPartyCookies: Boolean? = null
) {
    fun isEmpty(): Boolean =
        jsEnabled == null && adBlockEnabled == null && desktopMode == null &&
            darkMode == null && webrtcDisabled == null && thirdPartyCookies == null
}

data class ResolvedSiteSettings(
    val host: String,
    val jsEnabled: Boolean,
    val adBlockEnabled: Boolean,
    val desktopMode: Boolean,
    val darkMode: Boolean,
    val webrtcDisabled: Boolean,
    val thirdPartyCookies: Boolean
)

object SiteSettingsStore {
    private const val PREF = "atlas_site_settings"
    private const val KEY_MAP = "overrides"

    private var cache: MutableMap<String, SiteSettings>? = null

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    @Synchronized
    fun invalidateCache() {
        cache = null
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
                val s = SiteSettings(
                    host = host,
                    jsEnabled = obj.optNullableBoolean("js"),
                    adBlockEnabled = obj.optNullableBoolean("adblock"),
                    desktopMode = obj.optNullableBoolean("desktop"),
                    darkMode = obj.optNullableBoolean("dark"),
                    webrtcDisabled = obj.optNullableBoolean("webrtc_off"),
                    thirdPartyCookies = obj.optNullableBoolean("cookies_3p")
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
        return ResolvedSiteSettings(
            host = host,
            jsEnabled = o?.jsEnabled ?: AppSettings.jsEnabled(ctx),
            adBlockEnabled = o?.adBlockEnabled ?: AppSettings.blockAds(ctx),
            desktopMode = o?.desktopMode ?: AppSettings.desktopMode(ctx),
            darkMode = o?.darkMode ?: AppSettings.algorithmicDark(ctx),
            webrtcDisabled = o?.webrtcDisabled ?: AppSettings.webrtcBlock(ctx),
            thirdPartyCookies = o?.thirdPartyCookies ?: AppSettings.thirdPartyCookies(ctx)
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

    fun exportJson(ctx: Context): JSONObject =
        runCatching { JSONObject(prefs(ctx).getString(KEY_MAP, "{}") ?: "{}") }.getOrDefault(JSONObject())

    @Synchronized
    fun importJson(ctx: Context, obj: JSONObject) {
        prefs(ctx).edit().putString(KEY_MAP, obj.toString()).apply()
        cache = null
    }
}
