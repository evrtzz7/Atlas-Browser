package com.exemplo.atlas.core

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.preference.PreferenceManager
import com.exemplo.atlas.data.Store
import java.io.File

object DataCleaner {
    const val MASK_CACHE = 1 shl 0
    const val MASK_FORM_DATA = 1 shl 1
    const val MASK_HISTORY = 1 shl 2
    const val MASK_WEB_STORAGE = 1 shl 3
    const val MASK_COOKIES = 1 shl 4
    const val MASK_APP_CACHE = 1 shl 5

    val LABELS = arrayOf(
        "Cache",
        "Dados de formulário",
        "Histórico",
        "Armazenamento da web",
        "Cookies (status de login)",
        "Cache do app"
    )

    val MASKS = intArrayOf(
        MASK_CACHE,
        MASK_FORM_DATA,
        MASK_HISTORY,
        MASK_WEB_STORAGE,
        MASK_COOKIES,
        MASK_APP_CACHE
    )

    private const val KEY_EXIT_MASK = "exit_wipe_mask"
    private const val KEY_PENDING_MASK = "pending_wipe_mask"

    private fun prefs(ctx: Context) =
        PreferenceManager.getDefaultSharedPreferences(ctx.applicationContext)

    fun exitMask(ctx: Context): Int = prefs(ctx).getInt(KEY_EXIT_MASK, 0)

    fun setExitMask(ctx: Context, mask: Int) {
        prefs(ctx).edit().putInt(KEY_EXIT_MASK, mask).commit()
    }

    fun schedulePendingWipe(ctx: Context, mask: Int) {
        if (mask == 0) return
        val cur = prefs(ctx).getInt(KEY_PENDING_MASK, 0)
        prefs(ctx).edit().putInt(KEY_PENDING_MASK, cur or mask).commit()
    }

    fun consumePendingWipe(ctx: Context): Int {
        val sp = prefs(ctx)
        val mask = sp.getInt(KEY_PENDING_MASK, 0)
        if (mask != 0) sp.edit().putInt(KEY_PENDING_MASK, 0).commit()
        return mask
    }

    fun applyNow(ctx: Context, mask: Int, webView: WebView? = null) {
        if (mask == 0) return
        if ((mask and MASK_CACHE) != 0) {
            runCatching { webView?.clearCache(true) }
        }
        if ((mask and MASK_FORM_DATA) != 0) {
            runCatching { webView?.clearFormData() }
        }
        if ((mask and MASK_HISTORY) != 0) {
            runCatching { Store.clearHistory(ctx) }
            runCatching { webView?.clearHistory() }
        }
        if ((mask and MASK_WEB_STORAGE) != 0) {
            runCatching { WebStorage.getInstance().deleteAllData() }
        }
        if ((mask and MASK_COOKIES) != 0) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.flush()
            }
        }
        if ((mask and MASK_APP_CACHE) != 0) {
            runCatching { deleteChildren(ctx.cacheDir) }
        }
    }

    private fun deleteChildren(dir: File?) {
        dir?.listFiles()?.forEach { f ->
            if (f.isDirectory) deleteChildren(f)
            runCatching { f.delete() }
        }
    }
}
