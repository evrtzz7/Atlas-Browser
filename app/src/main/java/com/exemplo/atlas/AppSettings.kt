package com.exemplo.atlas

import android.content.Context
import androidx.preference.PreferenceManager

object AppSettings {
    const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun prefs(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx)

    fun searchEngine(ctx: Context): String =
        prefs(ctx).getString("search_engine", "duckduckgo") ?: "duckduckgo"

    fun homeUrl(ctx: Context): String =
        prefs(ctx).getString("home_url", UrlUtils.HOME_URL)?.ifBlank { UrlUtils.HOME_URL }
            ?: UrlUtils.HOME_URL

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

    fun adblockWhitelist(ctx: Context): Set<String> =
        prefs(ctx).getStringSet("adblock_whitelist", emptySet())?.toSet() ?: emptySet()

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
