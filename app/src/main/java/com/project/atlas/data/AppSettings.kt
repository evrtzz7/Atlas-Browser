package com.project.atlas.data

import android.content.Context
import androidx.preference.PreferenceManager
import com.project.atlas.core.UrlUtils
import com.project.atlas.core.UserAgentPreset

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

    fun gestureNav(ctx: Context): Boolean = prefs(ctx).getBoolean("gesture_nav", false)
    fun blockAds(ctx: Context): Boolean = prefs(ctx).getBoolean("block_ads", true)
    fun setBlockAds(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("block_ads", v).apply() }

    fun adblockBuiltinEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean("adblock_builtin_enabled", true)
    fun setAdblockBuiltinEnabled(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean("adblock_builtin_enabled", v).apply()
    }

    fun adblockCustomFilters(ctx: Context): String =
        prefs(ctx).getString("adblock_custom_filters", "") ?: ""
    fun setAdblockCustomFilters(ctx: Context, v: String) {
        prefs(ctx).edit().putString("adblock_custom_filters", v).apply()
    }

    // never | daily | weekly | monthly
    fun adblockSubUpdateInterval(ctx: Context): String =
        prefs(ctx).getString("adblock_sub_update_interval", "never") ?: "never"
    fun setAdblockSubUpdateInterval(ctx: Context, v: String) {
        prefs(ctx).edit().putString("adblock_sub_update_interval", v).apply()
    }

    fun jsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("js_enabled", true)
    fun desktopMode(ctx: Context): Boolean = prefs(ctx).getBoolean("desktop_mode", false)
    fun setDesktopMode(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("desktop_mode", v).apply() }

    fun algorithmicDark(ctx: Context): Boolean = prefs(ctx).getBoolean("algorithmic_dark", true)
    fun webrtcBlock(ctx: Context): Boolean = prefs(ctx).getBoolean("webrtc_block", true)
    fun dntEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("dnt_enabled", true)
    fun doNotSellData(ctx: Context): Boolean = prefs(ctx).getBoolean("do_not_sell_data", false)
    fun thirdPartyCookies(ctx: Context): Boolean = prefs(ctx).getBoolean("third_party_cookies", false)
    fun preferHttps(ctx: Context): Boolean = prefs(ctx).getBoolean("prefer_https", true)

    fun showImages(ctx: Context): Boolean = prefs(ctx).getBoolean("show_images", true)
    fun setShowImages(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("show_images", v).apply() }

    fun textZoom(ctx: Context): Int = prefs(ctx).getInt("text_zoom", 100).coerceIn(50, 200)
    fun setTextZoom(ctx: Context, v: Int) { prefs(ctx).edit().putInt("text_zoom", v.coerceIn(50, 200)).apply() }

    fun orientationMode(ctx: Context): String = prefs(ctx).getString("orientation_mode", "auto") ?: "auto"
    fun setOrientationMode(ctx: Context, v: String) { prefs(ctx).edit().putString("orientation_mode", v).apply() }

    // v0.9 + v0.9.2 Toolbar settings
    fun toolbarPosition(ctx: Context): String = prefs(ctx).getString("toolbar_position", "bottom") ?: "bottom"
    fun setToolbarPosition(ctx: Context, v: String) { prefs(ctx).edit().putString("toolbar_position", v).apply() }

    fun toolbarStyle(ctx: Context): String = prefs(ctx).getString("toolbar_style", "floating") ?: "floating"
    fun setToolbarStyle(ctx: Context, v: String) { prefs(ctx).edit().putString("toolbar_style", v).apply() }

    fun toolbarAutoHide(ctx: Context): String = prefs(ctx).getString("toolbar_autohide", "always") ?: "always"
    fun setToolbarAutoHide(ctx: Context, v: String) { prefs(ctx).edit().putString("toolbar_autohide", v).apply() }

    fun colorMode(ctx: Context): Boolean = prefs(ctx).getBoolean("toolbar_color_mode", false)
    fun setColorMode(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("toolbar_color_mode", v).apply() }

    fun tabStripEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("tab_strip_enabled", false)
    fun setTabStripEnabled(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("tab_strip_enabled", v).apply() }

    // domain | url | title
    fun urlContentMode(ctx: Context): String = prefs(ctx).getString("url_content_mode", "domain") ?: "domain"
    fun setUrlContentMode(ctx: Context, v: String) { prefs(ctx).edit().putString("url_content_mode", v).apply() }

    // v0.9.2 Advanced toggles from Via video
    fun autoShowDetector(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_show_detector", true)
    fun setAutoShowDetector(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("auto_show_detector", v).apply() }

    fun disablePredictiveBack(ctx: Context): Boolean = prefs(ctx).getBoolean("disable_predictive_back", false)
    fun setDisablePredictiveBack(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("disable_predictive_back", v).apply() }

    fun homeSearchVisible(ctx: Context): Boolean = prefs(ctx).getBoolean("home_search_visible", true)
    fun setHomeSearchVisible(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("home_search_visible", v).apply() }

    fun homeCustomCss(ctx: Context): String = prefs(ctx).getString("home_custom_css", "") ?: ""
    fun setHomeCustomCss(ctx: Context, v: String) { prefs(ctx).edit().putString("home_custom_css", v).apply() }

    fun homeSearchBarStyle(ctx: Context): String = prefs(ctx).getString("home_search_bar_style", "pill") ?: "pill"
    fun setHomeSearchBarStyle(ctx: Context, v: String) { prefs(ctx).edit().putString("home_search_bar_style", v).apply() }

    fun forceZoom(ctx: Context): Boolean = prefs(ctx).getBoolean("force_zoom", false)
    fun webDebugEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("web_debug_enabled", false)
    fun disableCustomTabs(ctx: Context): Boolean = prefs(ctx).getBoolean("disable_custom_tabs", false)
    fun ignoreSslWarnings(ctx: Context): Boolean = prefs(ctx).getBoolean("ignore_ssl_warnings", false)

    // v0.9.2 Live Appearance Editor (Home Page)
    fun logoMode(ctx: Context): String = prefs(ctx).getString("home_logo_mode", "none") ?: "none"
    fun setLogoMode(ctx: Context, v: String) { prefs(ctx).edit().putString("home_logo_mode", v).apply() }

    fun logoCustomText(ctx: Context): String = prefs(ctx).getString("home_logo_text", "ATLAS") ?: "ATLAS"
    fun setLogoCustomText(ctx: Context, v: String) { prefs(ctx).edit().putString("home_logo_text", v).apply() }

    fun searchRadiusDp(ctx: Context): Int = prefs(ctx).getInt("home_search_radius", 24).coerceIn(0, 28)
    fun setSearchRadiusDp(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_search_radius", v.coerceIn(0, 28)).apply() }

    fun searchOpacityPct(ctx: Context): Int = prefs(ctx).getInt("home_search_opacity", 44).coerceIn(0, 100)
    fun setSearchOpacityPct(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_search_opacity", v.coerceIn(0, 100)).apply() }

    fun searchBorderWidthDp(ctx: Context): Int = prefs(ctx).getInt("home_search_border_w", 0).coerceIn(0, 4)
    fun setSearchBorderWidthDp(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_search_border_w", v.coerceIn(0, 4)).apply() }

    fun searchBorderOpacityPct(ctx: Context): Int = prefs(ctx).getInt("home_search_border_op", 0).coerceIn(0, 100)
    fun setSearchBorderOpacityPct(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_search_border_op", v.coerceIn(0, 100)).apply() }

    fun homeBgTheme(ctx: Context): String = prefs(ctx).getString("home_bg_theme", "auto") ?: "auto"
    fun setHomeBgTheme(ctx: Context, v: String) { prefs(ctx).edit().putString("home_bg_theme", v).apply() }

    fun homeScrimOpacityPct(ctx: Context): Int = prefs(ctx).getInt("home_scrim_opacity", 0).coerceIn(0, 80)
    fun setHomeScrimOpacityPct(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_scrim_opacity", v.coerceIn(0, 80)).apply() }

    fun shortcutColumns(ctx: Context): Int = prefs(ctx).getInt("home_shortcut_cols", 7).coerceIn(4, 7)
    fun setShortcutColumns(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_shortcut_cols", v.coerceIn(4, 7)).apply() }

    fun shortcutSizeDp(ctx: Context): Int = prefs(ctx).getInt("home_shortcut_size", 44).coerceIn(36, 64)
    fun setShortcutSizeDp(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_shortcut_size", v.coerceIn(36, 64)).apply() }

    fun shortcutRadiusPct(ctx: Context): Int = prefs(ctx).getInt("home_shortcut_radius_pct", 100).coerceIn(0, 100)
    fun setShortcutRadiusPct(ctx: Context, v: Int) { prefs(ctx).edit().putInt("home_shortcut_radius_pct", v.coerceIn(0, 100)).apply() }

    fun shortcutTextOnly(ctx: Context): Boolean = prefs(ctx).getBoolean("home_shortcut_text_only", false)
    fun setShortcutTextOnly(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("home_shortcut_text_only", v).apply() }

    fun shortcutTransparent(ctx: Context): Boolean = prefs(ctx).getBoolean("home_shortcut_transparent", true)
    fun setShortcutTransparent(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("home_shortcut_transparent", v).apply() }

    fun resetAppearance(ctx: Context) {
        prefs(ctx).edit()
            .remove("home_logo_mode")
            .remove("home_logo_text")
            .remove("home_search_radius")
            .remove("home_search_opacity")
            .remove("home_search_border_w")
            .remove("home_search_border_op")
            .remove("home_bg_theme")
            .remove("home_scrim_opacity")
            .remove("home_shortcut_cols")
            .remove("home_shortcut_size")
            .remove("home_shortcut_radius_pct")
            .remove("home_shortcut_text_only")
            .remove("home_shortcut_transparent")
            .remove("home_search_visible")
            .remove("home_custom_css")
            .remove("home_search_bar_style")
            .apply()
    }

    fun uaPreset(ctx: Context): UserAgentPreset =
        UserAgentPreset.fromId(prefs(ctx).getString("ua_preset", "android"))
    fun setUaPreset(ctx: Context, preset: UserAgentPreset) {
        prefs(ctx).edit().putString("ua_preset", preset.id).apply()
    }

    fun customUa(ctx: Context): String = prefs(ctx).getString("custom_ua", "") ?: ""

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

    fun downloadLocation(ctx: Context): String =
        prefs(ctx).getString("download_location", "/sdcard/Download")?.ifBlank { "/sdcard/Download" }
            ?: "/sdcard/Download"

    fun setDownloadLocation(ctx: Context, path: String) {
        prefs(ctx).edit().putString("download_location", path.trim().ifBlank { "/sdcard/Download" }).apply()
    }

    fun externalVideoPlayer(ctx: Context): String =
        prefs(ctx).getString("external_video_player", "system_share") ?: "system_share"

    fun setExternalVideoPlayer(ctx: Context, mode: String) {
        prefs(ctx).edit().putString("external_video_player", mode).apply()
    }
}
