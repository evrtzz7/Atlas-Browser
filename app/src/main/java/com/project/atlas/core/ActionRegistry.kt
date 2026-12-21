package com.project.atlas.core

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.preference.PreferenceManager
import com.project.atlas.R

enum class ActionGroup(val label: String) {
    NONE(""),
    TAB("Ações de aba"),
    FEATURE("Ações de recurso"),
    ADDRESS_BAR("Ações da barra de endereços"),
    WEBPAGE("Ações de página da web")
}

data class BrowserAction(
    val id: String,
    val label: String,
    val group: ActionGroup,
    @DrawableRes val iconRes: Int = 0
)

/**
 * Registro central de ações configuráveis (Via 7.6.1: 65606.jpg / 65608.jpg),
 * além das chaves e helpers de SharedPreferences para Gestos, Toolbar e Video Player.
 */
object ActionRegistry {

    // --- SharedPreferences Keys ---
    const val KEY_EDGE_BACK_FORWARD = "edge_back_forward"
    const val KEY_VOLUME_SCROLL = "volume_scroll"

    const val KEY_VIDEO_GESTURES_ENABLED = "video_gestures_enabled"
    const val KEY_VIDEO_SWIPE_SEEK = "video_swipe_seek"
    const val KEY_VIDEO_HOLD_SPEED = "video_hold_speed"
    const val KEY_VIDEO_ADJUST_VOLUME = "video_adjust_volume"
    const val KEY_VIDEO_ADJUST_BRIGHTNESS = "video_adjust_brightness"

    // Toolbar buttons (<, >, Home, [1], ≡)
    const val KEY_TOOLBAR_BTN_BACK = "toolbar_btn_back_action"
    const val KEY_TOOLBAR_BTN_FORWARD = "toolbar_btn_forward_action"
    const val KEY_TOOLBAR_BTN_HOME = "toolbar_btn_home_action"
    const val KEY_TOOLBAR_BTN_TABS = "toolbar_btn_tabs_action"
    const val KEY_TOOLBAR_BTN_MENU = "toolbar_btn_menu_action"

    // Toolbar swipe gestures
    const val KEY_SWIPE_LEFT_ACTION = "swipe_left_action"
    const val KEY_SWIPE_RIGHT_ACTION = "swipe_right_action"
    const val KEY_SWIPE_UP_ACTION = "swipe_up_action"

    // --- Action IDs ---
    const val NONE = "none"

    // Ações de aba
    const val NEW_TAB = "new_tab"
    const val PREV_TAB = "prev_tab"
    const val NEXT_TAB = "next_tab"
    const val BACK = "back"
    const val FORWARD = "forward"
    const val CLOSE_TAB = "close_tab"
    const val CLOSE_ALL_TABS = "close_all_tabs"
    const val DUPLICATE_TAB = "duplicate_tab"

    // Ações de recurso
    const val BOOKMARKS = "bookmarks"
    const val HISTORY = "history"
    const val TABS_PANEL = "tabs_panel"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val FIND_IN_PAGE = "find_in_page"
    const val TRANSLATE = "translate"
    const val TTS_READ = "tts_read"
    const val READER_MODE = "reader_mode"

    // Barra de endereços
    const val FOCUS_URL = "focus_url"

    // Página da web
    const val SAVE_PAGE = "save_page"
    const val RELOAD = "reload"
    const val VIEW_SOURCE = "view_source"
    const val ADD_BOOKMARK = "add_bookmark"
    const val SCROLL_UP = "scroll_up"
    const val SCROLL_DOWN = "scroll_down"
    const val SCROLL_TOP = "scroll_top"
    const val SCROLL_BOTTOM = "scroll_bottom"

    val ALL: List<BrowserAction> = listOf(
        // Nenhuma ação
        BrowserAction(NONE, "Nenhuma ação", ActionGroup.NONE, R.drawable.ic_close),

        // Ações de aba
        BrowserAction(NEW_TAB, "Nova aba", ActionGroup.TAB, R.drawable.ic_add),
        BrowserAction(PREV_TAB, "Aba anterior", ActionGroup.TAB, R.drawable.ic_arrow_back),
        BrowserAction(NEXT_TAB, "Próxima aba", ActionGroup.TAB, R.drawable.ic_arrow_forward),
        BrowserAction(BACK, "Voltar", ActionGroup.TAB, R.drawable.ic_arrow_back),
        BrowserAction(FORWARD, "Avançar", ActionGroup.TAB, R.drawable.ic_arrow_forward),
        BrowserAction(CLOSE_TAB, "Fechar aba", ActionGroup.TAB, R.drawable.ic_close),
        BrowserAction(CLOSE_ALL_TABS, "Fechar todas as abas", ActionGroup.TAB, R.drawable.ic_delete),
        BrowserAction(DUPLICATE_TAB, "Duplicar aba", ActionGroup.TAB, R.drawable.ic_layers),

        // Ações de recurso
        BrowserAction(BOOKMARKS, "Abrir favoritos", ActionGroup.FEATURE, R.drawable.ic_bookmark),
        BrowserAction(HISTORY, "Abrir histórico", ActionGroup.FEATURE, R.drawable.ic_history),
        BrowserAction(TABS_PANEL, "Mostrar painel de abas", ActionGroup.FEATURE, R.drawable.ic_tabs),
        BrowserAction(DOWNLOADS, "Abrir downloads", ActionGroup.FEATURE, R.drawable.ic_download),
        BrowserAction(SETTINGS, "Abrir configurações", ActionGroup.FEATURE, R.drawable.ic_settings),
        BrowserAction(FIND_IN_PAGE, "Localizar na página", ActionGroup.FEATURE, R.drawable.ic_find),
        BrowserAction(TRANSLATE, "Traduzir", ActionGroup.FEATURE, R.drawable.ic_translate),
        BrowserAction(TTS_READ, "Ler em voz alta", ActionGroup.FEATURE, R.drawable.ic_volume),
        BrowserAction(READER_MODE, "Modo leitor", ActionGroup.FEATURE, R.drawable.ic_reader),

        // Ações da barra de endereços
        BrowserAction(FOCUS_URL, "Inserir URL", ActionGroup.ADDRESS_BAR, R.drawable.ic_search),

        // Ações de página da web
        BrowserAction(SAVE_PAGE, "Salvar página", ActionGroup.WEBPAGE, R.drawable.ic_offline),
        BrowserAction(RELOAD, "Recarregar", ActionGroup.WEBPAGE, R.drawable.ic_refresh),
        BrowserAction(VIEW_SOURCE, "Ver código-fonte", ActionGroup.WEBPAGE, R.drawable.ic_code),
        BrowserAction(ADD_BOOKMARK, "Adicionar favorito", ActionGroup.WEBPAGE, R.drawable.ic_bookmark),
        BrowserAction(SCROLL_UP, "Rolar para cima", ActionGroup.WEBPAGE, R.drawable.ic_chevron_up),
        BrowserAction(SCROLL_DOWN, "Rolar para baixo", ActionGroup.WEBPAGE, R.drawable.ic_chevron_down),
        BrowserAction(SCROLL_TOP, "Ir para cima", ActionGroup.WEBPAGE, R.drawable.ic_chevron_up),
        BrowserAction(SCROLL_BOTTOM, "Ir para baixo", ActionGroup.WEBPAGE, R.drawable.ic_chevron_down)
    )

    private val BY_ID: Map<String, BrowserAction> = ALL.associateBy { it.id }

    fun findById(id: String?): BrowserAction = BY_ID[id] ?: ALL.first()

    fun labelOf(id: String?): String = findById(id).label

    fun grouped(): List<Pair<ActionGroup, List<BrowserAction>>> =
        ActionGroup.values().map { group -> group to ALL.filter { it.group == group } }

    fun defaultActionFor(prefKey: String): String = when (prefKey) {
        KEY_TOOLBAR_BTN_BACK -> BACK
        KEY_TOOLBAR_BTN_FORWARD -> FORWARD
        KEY_TOOLBAR_BTN_HOME -> FOCUS_URL
        KEY_TOOLBAR_BTN_TABS -> TABS_PANEL
        KEY_TOOLBAR_BTN_MENU -> SETTINGS
        KEY_SWIPE_LEFT_ACTION -> NEXT_TAB
        KEY_SWIPE_RIGHT_ACTION -> PREV_TAB
        KEY_SWIPE_UP_ACTION -> TABS_PANEL
        else -> NONE
    }

    private fun prefs(ctx: Context) =
        PreferenceManager.getDefaultSharedPreferences(ctx.applicationContext)

    fun getAction(ctx: Context, prefKey: String): String =
        prefs(ctx).getString(prefKey, defaultActionFor(prefKey)) ?: defaultActionFor(prefKey)

    fun setAction(ctx: Context, prefKey: String, actionId: String) {
        val valid = if (BY_ID.containsKey(actionId)) actionId else NONE
        prefs(ctx).edit().putString(prefKey, valid).apply()
    }

    fun getBool(ctx: Context, key: String, default: Boolean): Boolean =
        prefs(ctx).getBoolean(key, default)

    fun setBool(ctx: Context, key: String, value: Boolean) {
        prefs(ctx).edit().putBoolean(key, value).apply()
    }

    fun isEdgeBackForwardEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_EDGE_BACK_FORWARD, false)

    fun isVolumeScrollEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_VOLUME_SCROLL, false)

    fun isVideoGesturesEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_VIDEO_GESTURES_ENABLED, false)

    fun isVideoSwipeSeekEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_VIDEO_SWIPE_SEEK, false)

    fun isVideoHoldSpeedEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_VIDEO_HOLD_SPEED, false)

    fun isVideoAdjustVolumeEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_VIDEO_ADJUST_VOLUME, false)

    fun isVideoAdjustBrightnessEnabled(ctx: Context): Boolean =
        getBool(ctx, KEY_VIDEO_ADJUST_BRIGHTNESS, false)
}
