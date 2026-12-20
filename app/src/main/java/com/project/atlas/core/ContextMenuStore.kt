package com.project.atlas.core

import android.content.Context
import android.content.SharedPreferences
import com.project.atlas.R

data class ContextMenuItemSpec(
    val id: String,
    val label: String,
    val iconRes: Int,
    val defaultEnabled: Boolean
)

/**
 * Persistência dos 16 itens do menu de contexto da WebView (Via 7.6.1 — print 65612.jpg).
 * Armazena os toggles em SharedPreferences("atlas_prefs").
 */
object ContextMenuStore {

    const val PREFS_NAME = "atlas_prefs"
    private const val KEY_PREFIX = "ctx_menu_"

    val ITEMS: List<ContextMenuItemSpec> = listOf(
        ContextMenuItemSpec("open_bg", "Abrir em segundo plano", R.drawable.ic_layers, true),
        ContextMenuItemSpec("open_new_tab", "Abrir em uma nova aba", R.drawable.ic_add, true),
        ContextMenuItemSpec("view_image", "Ver imagem", R.drawable.ic_image, true),
        ContextMenuItemSpec("save_image", "Salvar imagem", R.drawable.ic_image, false),
        ContextMenuItemSpec("download_image", "Baixar imagem", R.drawable.ic_download, true),
        ContextMenuItemSpec("copy_image", "Copiar imagem", R.drawable.ic_image, true),
        ContextMenuItemSpec("share_image", "Compartilhar imagem", R.drawable.ic_share, true),
        ContextMenuItemSpec("search_image", "Pesquisar por imagem", R.drawable.ic_search, true),
        ContextMenuItemSpec("image_mode", "Modo imagem", R.drawable.ic_image, true),
        ContextMenuItemSpec("page_info", "Informações da página", R.drawable.ic_info, true),
        ContextMenuItemSpec("mark_ad", "Marcar como anúncio", R.drawable.ic_picker, true),
        ContextMenuItemSpec("copy_link_text", "Copiar texto do link", R.drawable.ic_edit, false),
        ContextMenuItemSpec("select_text", "Selecionar texto", R.drawable.ic_text_size, true),
        ContextMenuItemSpec("scan_qr", "Ler código QR", R.drawable.ic_scan_frame, true),
        ContextMenuItemSpec("copy_link", "Copiar link", R.drawable.ic_open_external, true),
        ContextMenuItemSpec("share", "Compartilhar", R.drawable.ic_share, true)
    )

    private val byId: Map<String, ContextMenuItemSpec> = ITEMS.associateBy { it.id }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun spec(id: String): ContextMenuItemSpec? = byId[id]

    fun isEnabled(context: Context, id: String): Boolean {
        val item = byId[id] ?: return false
        return prefs(context).getBoolean(KEY_PREFIX + id, item.defaultEnabled)
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        if (!byId.containsKey(id)) return
        prefs(context).edit().putBoolean(KEY_PREFIX + id, enabled).apply()
    }

    fun toggle(context: Context, id: String): Boolean {
        val next = !isEnabled(context, id)
        setEnabled(context, id, next)
        return next
    }

    fun enabledIds(context: Context): Set<String> {
        val sp = prefs(context)
        return ITEMS.filter { sp.getBoolean(KEY_PREFIX + it.id, it.defaultEnabled) }
            .map { it.id }
            .toSet()
    }

    fun enabledItems(context: Context): List<ContextMenuItemSpec> {
        val sp = prefs(context)
        return ITEMS.filter { sp.getBoolean(KEY_PREFIX + it.id, it.defaultEnabled) }
    }

    fun reset(context: Context) {
        val editor = prefs(context).edit()
        ITEMS.forEach { item ->
            editor.putBoolean(KEY_PREFIX + item.id, item.defaultEnabled)
        }
        editor.apply()
    }
}
