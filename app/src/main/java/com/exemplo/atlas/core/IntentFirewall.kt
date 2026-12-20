package com.exemplo.atlas.core

import android.content.Context
import android.content.Intent
import android.net.Uri

object IntentFirewall {
    private val BLOCKED_SCHEMES = setOf("javascript", "vbscript", "data", "file", "content")

    sealed class Action {
        object AllowWebView : Action()
        object Block : Action()
        data class LoadFallback(val url: String) : Action()
        data class ConfirmExternal(val intent: Intent, val displayLabel: String) : Action()
    }

    fun inspect(ctx: Context, url: String?, isMainFrame: Boolean, hasGesture: Boolean): Action {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return Action.Block
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return Action.Block
        val scheme = uri.scheme?.lowercase().orEmpty()

        if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "atlas") {
            return Action.AllowWebView
        }
        if (scheme in BLOCKED_SCHEMES) return Action.Block
        if (!isMainFrame || !hasGesture) return Action.Block

        return if (scheme == "intent") {
            parseSafeIntent(ctx, raw)
        } else {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            if (intent.resolveActivity(ctx.packageManager) != null) {
                Action.ConfirmExternal(intent, "$scheme://")
            } else {
                Action.Block
            }
        }
    }

    private fun parseSafeIntent(ctx: Context, raw: String): Action {
        val parsed = runCatching { Intent.parseUri(raw, Intent.URI_INTENT_SCHEME) }.getOrNull()
            ?: return Action.Block
        parsed.component = null
        parsed.selector = null
        parsed.flags = parsed.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION).inv()
        parsed.addCategory(Intent.CATEGORY_BROWSABLE)

        val fallback = parsed.getStringExtra("browser_fallback_url")
        if (parsed.resolveActivity(ctx.packageManager) != null) {
            return Action.ConfirmExternal(parsed, parsed.`package` ?: "app externo")
        }
        if (!fallback.isNullOrBlank()) {
            val fbScheme = Uri.parse(fallback).scheme?.lowercase()
            if (fbScheme == "http" || fbScheme == "https") {
                return Action.LoadFallback(fallback)
            }
        }
        return Action.Block
    }
}
