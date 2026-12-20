package com.exemplo.atlas.data

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class UserScript(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val matchPattern: String,
    val code: String,
    val enabled: Boolean = true
)

object UserScriptStore {
    private const val PREF = "atlas_userscripts"
    private const val KEY_SCRIPTS = "scripts_json"
    private const val MAX_SCRIPT_CHARS = 100_000

    private var cache: MutableList<UserScript>? = null

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    @Synchronized
    fun list(ctx: Context): List<UserScript> = load(ctx).toList()

    @Synchronized
    fun save(ctx: Context, script: UserScript) {
        val list = load(ctx)
        val sanitized = script.copy(
            name = script.name.trim().ifBlank { "Script" },
            matchPattern = script.matchPattern.trim().ifBlank { "*" },
            code = script.code.take(MAX_SCRIPT_CHARS)
        )
        val idx = list.indexOfFirst { it.id == sanitized.id }
        if (idx >= 0) list[idx] = sanitized else list.add(0, sanitized)
        persist(ctx, list)
    }

    @Synchronized
    fun toggle(ctx: Context, id: String, enabled: Boolean) {
        val list = load(ctx)
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(enabled = enabled)
            persist(ctx, list)
        }
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        val list = load(ctx)
        if (list.removeAll { it.id == id }) persist(ctx, list)
    }

    fun matchingScripts(ctx: Context, url: String?): List<UserScript> {
        val raw = url?.trim().orEmpty()
        if (!raw.startsWith("http://") && !raw.startsWith("https://")) return emptyList()
        val host = Uri.parse(raw).host?.lowercase().orEmpty()
        if (host.isEmpty()) return emptyList()
        return list(ctx).filter { it.enabled && it.code.isNotBlank() && matchesAny(raw, host, it.matchPattern) }
    }

    fun injectMatching(ctx: Context, webView: WebView, url: String?, jsEnabled: Boolean) {
        if (!jsEnabled) return
        for (script in matchingScripts(ctx, url)) {
            val guardKey = "__atlas_us_" + script.id.replace(Regex("[^a-zA-Z0-9_]"), "_")
            val wrapped = "(function(){try{if(window.$guardKey)return;window.$guardKey=true;${script.code}}catch(e){console.warn('AtlasUS:',e);}})();"
            webView.evaluateJavascript(wrapped, null)
        }
    }

    fun exportJson(ctx: Context): JSONArray {
        val arr = JSONArray()
        for (s in list(ctx)) {
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("matchPattern", s.matchPattern)
                put("code", s.code)
                put("enabled", s.enabled)
            })
        }
        return arr
    }

    @Synchronized
    fun importJson(ctx: Context, arr: JSONArray): Int {
        val out = mutableListOf<UserScript>()
        var count = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val code = o.optString("code", "").take(MAX_SCRIPT_CHARS)
            if (code.isBlank()) continue
            out.add(
                UserScript(
                    id = o.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name", "Script").ifBlank { "Script" },
                    matchPattern = o.optString("matchPattern", "*").ifBlank { "*" },
                    code = code,
                    enabled = o.optBoolean("enabled", true)
                )
            )
            count++
        }
        persist(ctx, out)
        return count
    }

    private fun matchesAny(url: String, host: String, rawPatterns: String): Boolean =
        rawPatterns.split(',').map { it.trim() }.filter { it.isNotEmpty() }.any { pat ->
            when {
                pat == "*" || pat == "<all_urls>" -> true
                pat.contains("://") -> globToRegex(pat).matches(url)
                pat.startsWith("*.") -> {
                    val suffix = pat.removePrefix("*.").lowercase()
                    host == suffix || host.endsWith(".$suffix")
                }
                pat.contains('*') -> globToRegex(pat.lowercase()).matches(host)
                else -> host.equals(pat, ignoreCase = true)
            }
        }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        for (ch in glob) {
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '.', '(', ')', '[', ']', '{', '}', '+', '^', '$', '|', '\\' -> sb.append('\\').append(ch)
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    private fun load(ctx: Context): MutableList<UserScript> {
        cache?.let { return it }
        val out = mutableListOf<UserScript>()
        val arr = runCatching { JSONArray(prefs(ctx).getString(KEY_SCRIPTS, "[]")) }.getOrNull() ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val code = o.optString("code", "")
            if (code.isBlank()) continue
            out.add(
                UserScript(
                    id = o.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name", "Script"),
                    matchPattern = o.optString("matchPattern", "*"),
                    code = code,
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }
        cache = out
        return out
    }

    private fun persist(ctx: Context, list: MutableList<UserScript>) {
        cache = list
        val arr = JSONArray()
        for (s in list) {
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("matchPattern", s.matchPattern)
                put("code", s.code)
                put("enabled", s.enabled)
            })
        }
        prefs(ctx).edit().putString(KEY_SCRIPTS, arr.toString()).apply()
    }
}
