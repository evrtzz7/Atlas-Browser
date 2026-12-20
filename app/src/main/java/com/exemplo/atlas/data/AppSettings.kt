package com.exemplo.atlas.data

import android.content.Context
import androidx.preference.PreferenceManager
import com.exemplo.atlas.core.UrlUtils
import com.exemplo.atlas.core.UserAgentPreset

object AppSettings {
    const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun prefs(ctx: Context) =
        PreferenceManager.getDefaultSharedPreferences(ctx.applicationContext)

    fun searchEngine(ctx: Context): String =
        prefs(ctx).getString("search_engine", "duckduckgo") ?: "duckduckgo"

    fun customSearchUrl(ctx: Context): String =
        prefs(ctx).getString("custom_search_url", "") ?: ""

    fun homeUrl(ctx: Context): String =
        prefs(ctx).getString("home_url", UrlUtils.HOME_URL)?.ifBlank { UrlUtils.HOME_URL }
            ?: UrlUtils.HOME_URL

    fun gestureNav(ctx: Context): Boolean = prefs(ctx).getBoolean("gesture_nav", true)

    fun blockAds(ctx: Context): Boolean = prefs(ctx).getBoolean("block_ads", true)
    fun setBlockAds(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("block_ads", value).apply()
    }

    fun jsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("js_enabled", true)

    fun desktopMode(ctx: Context): Boolean = prefs(ctx).getBoolean("desktop_mode", false)
    fun setDesktopMode(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("desktop_mode", value).apply()
    }

    fun algorithmicDark(ctx: Context): Boolean = prefs(ctx).getBoolean("algorithmic_dark", true)

    fun webrtcBlock(ctx: Context): Boolean = prefs(ctx).getBoolean("webrtc_block", true)

    fun dntEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("dnt_enabled", true)

    fun thirdPartyCookies(ctx: Context): Boolean = prefs(ctx).getBoolean("third_party_cookies", false)

    fun preferHttps(ctx: Context): Boolean = prefs(ctx).getBoolean("prefer_https", true)

    fun uaPreset(ctx: Context): UserAgentPreset =
        UserAgentPreset.fromId(prefs(ctx).getString("ua_preset", "android"))

    fun customUa(ctx: Context): String =
        prefs(ctx).getString("custom_ua", "") ?: ""

    fun adblockWhitelist(ctx: Context): Set<String> =
        prefs(ctx).getStringSet("adblock_whitelist", emptySet())?.toSet() ?: emptySet()

    fun setAdblockWhitelist(ctx: Context, set: Set<String>) {
        prefs(ctx).edit().putStringSet("adblock_whitelist", HashSet(set)).apply()
    }

    fun webdavUrl(ctx: Context): String = prefs(ctx).getString("webdav_url", "") ?: ""
    fun webdavUser(ctx: Context): String = prefs(ctx).getString("webdav_username", "") ?: ""
    fun saveWebdavMeta(ctx: Context, url: String, user: String) {
        prefs(ctx).edit()
            .putString("webdav_url", url.trim())
            .putString("webdav_username", user.trim())
            .apply()
    }

    fun requestCacheClear(ctx: Context) {
        prefs(ctx).edit().putBoolean("pending_cache_clear", true).apply()
    }

    fun consumePendingCacheClear(ctx: Context): Boolean {
        val sp = prefs(ctx)
        val pending = sp.getBoolean("pending_cache_clear", false)
        if (pending) sp.edit().putBoolean("pending_cache_clear", false).apply()
        return pending
    }
}
