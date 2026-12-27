package com.project.atlas.data

import android.content.Context
import com.project.atlas.core.BrowserTab
import com.project.atlas.core.UrlUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * Salva e restaura abas abertas (exceto abas anônimas) de forma síncrona com commit()
 * para garantir que nenhuma aba se perca mesmo se o Android encerrar o processo por falta de RAM.
 */
object SessionStore {
    private const val PREF = "atlas_session"
    private const val KEY_TABS = "open_tabs_json"
    private const val KEY_ACTIVE = "active_tab_index"

    data class RestoredTab(val url: String, val title: String)
    data class RestoredSession(val tabs: List<RestoredTab>, val activeIndex: Int)

    fun save(context: Context, tabs: List<BrowserTab>, currentIndex: Int) {
        runCatching {
            val arr = JSONArray()
            var mappedActive = 0
            tabs.forEachIndexed { idx, tab ->
                if (!tab.isPrivate) {
                    val safeUrl = tab.url.ifBlank { UrlUtils.HOME_URL }
                    if (idx == currentIndex) mappedActive = arr.length()
                    arr.put(
                        JSONObject().apply {
                            put("url", safeUrl)
                            put("title", tab.title.ifBlank { "" })
                        }
                    )
                }
            }
            context.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TABS, arr.toString())
                .putInt(KEY_ACTIVE, mappedActive)
                .commit()
        }
    }

    fun load(context: Context): RestoredSession {
        return runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_TABS, null) ?: return RestoredSession(emptyList(), 0)
            val arr = JSONArray(raw)
            val out = mutableListOf<RestoredTab>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").ifBlank { UrlUtils.HOME_URL }
                val title = obj.optString("title", "")
                out.add(RestoredTab(url, title))
            }
            val active = prefs.getInt(KEY_ACTIVE, 0).coerceIn(0, (out.size - 1).coerceAtLeast(0))
            RestoredSession(out, active)
        }.getOrDefault(RestoredSession(emptyList(), 0))
    }
}
