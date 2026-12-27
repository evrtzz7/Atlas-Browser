package com.project.atlas.core

import android.content.Context
import com.project.atlas.R
import org.json.JSONArray

data class MenuActionSpec(
    val id: String,
    val labelRes: Int,
    val iconRes: Int,
    val webPageOnly: Boolean = false
)

object MenuLayoutStore {
    private const val PREF = "atlas_menu_layout"
    private const val KEY_ACTIVE = "active_ids_json"
    const val PAGE_SIZE = 10

    val CATALOG: List<MenuActionSpec> = listOf(
        MenuActionSpec("settings", R.string.settings, R.drawable.ic_settings),
        MenuActionSpec("bookmarks", R.string.bookmarks, R.drawable.ic_bookmark),
        MenuActionSpec("add_bookmark", R.string.add_bookmark, R.drawable.ic_star_plus, webPageOnly = true),
        MenuActionSpec("downloads", R.string.downloads, R.drawable.ic_download),
        MenuActionSpec("history", R.string.history, R.drawable.ic_history),
        MenuActionSpec("user_agent", R.string.user_agent, R.drawable.ic_user_agent),
        MenuActionSpec("desktop", R.string.desktop_mode, R.drawable.ic_desktop),
        MenuActionSpec("orientation", R.string.orientation, R.drawable.ic_orientation),
        MenuActionSpec("text_size", R.string.text_size, R.drawable.ic_text_size, webPageOnly = true),
        MenuActionSpec("resources", R.string.resource_detector, R.drawable.ic_resource_detector, webPageOnly = true),
        MenuActionSpec("site_settings", R.string.site_settings, R.drawable.ic_site_settings, webPageOnly = true),
        MenuActionSpec("translate", R.string.translate, R.drawable.ic_translate, webPageOnly = true),
        MenuActionSpec("qr", R.string.qr_scanner, R.drawable.ic_scan_frame),
        MenuActionSpec("adblock", R.string.adblock, R.drawable.ic_block_off),
        MenuActionSpec("view_source", R.string.view_source, R.drawable.ic_code_file, webPageOnly = true),
        MenuActionSpec("add_home", R.string.add_home_shortcut, R.drawable.ic_home_pin, webPageOnly = true),
        MenuActionSpec("incognito", R.string.incognito, R.drawable.ic_incognito),
        MenuActionSpec("dark_mode", R.string.dark_mode, R.drawable.ic_dark),
        MenuActionSpec("reader", R.string.reader_mode, R.drawable.ic_reader, webPageOnly = true),
        MenuActionSpec("read_aloud", R.string.read_aloud, R.drawable.ic_volume, webPageOnly = true),
        MenuActionSpec("find", R.string.find_in_page, R.drawable.ic_find, webPageOnly = true),
        MenuActionSpec("network_log", R.string.network_log, R.drawable.ic_network_log),
        MenuActionSpec("mark_ad", R.string.mark_ad, R.drawable.ic_picker, webPageOnly = true),
        MenuActionSpec("show_images", R.string.show_images, R.drawable.ic_image),
        MenuActionSpec("save_offline", R.string.save_offline, R.drawable.ic_offline, webPageOnly = true),
        MenuActionSpec("print_pdf", R.string.print_pdf, R.drawable.ic_print, webPageOnly = true),
        MenuActionSpec("share", R.string.share, R.drawable.ic_share, webPageOnly = true),
        MenuActionSpec("open_external", R.string.open_external, R.drawable.ic_open_external, webPageOnly = true),
        MenuActionSpec("add_favorite", R.string.add_favorite, R.drawable.ic_heart_plus),
        MenuActionSpec("fullscreen", R.string.fullscreen, R.drawable.ic_fullscreen),
        MenuActionSpec("clear_data", R.string.clear_data, R.drawable.ic_delete)
    )

    val DEFAULT_ACTIVE = listOf(
        "settings", "bookmarks", "add_bookmark", "downloads", "history",
        "user_agent", "desktop", "orientation", "text_size", "resources",
        "site_settings", "add_favorite", "translate", "qr", "adblock",
        "view_source", "add_home", "fullscreen", "incognito", "dark_mode"
    )

    private val byId = CATALOG.associateBy { it.id }

    fun spec(id: String): MenuActionSpec? = byId[id]

    fun activeIds(ctx: Context): List<String> {
        val raw = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE, null) ?: return DEFAULT_ACTIVE
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return DEFAULT_ACTIVE
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optString(i)
            if (byId.containsKey(id) && !out.contains(id)) out.add(id)
        }
        return out.ifEmpty { DEFAULT_ACTIVE }
    }

    fun activeSpecs(ctx: Context): List<MenuActionSpec> =
        activeIds(ctx).mapNotNull { byId[it] }

    fun extraSpecs(ctx: Context): List<MenuActionSpec> {
        val active = activeIds(ctx).toSet()
        return CATALOG.filter { it.id !in active }
    }

    fun saveActiveIds(ctx: Context, ids: List<String>) {
        val arr = JSONArray()
        ids.filter { byId.containsKey(it) }.distinct().forEach { arr.put(it) }
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY_ACTIVE, arr.toString()).commit()
    }

    fun reset(ctx: Context) {
        saveActiveIds(ctx, DEFAULT_ACTIVE)
    }

    fun pageOfAction(ctx: Context, id: String): Int? {
        val idx = activeIds(ctx).indexOf(id)
        return if (idx >= 0) (idx / PAGE_SIZE) + 1 else null
    }
}
