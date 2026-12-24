package com.project.atlas.core

import android.net.Uri
import java.net.URLEncoder
import java.util.Locale

object UrlUtils {
    const val HOME_URL = "about:home"

    private val LOCAL_HOST_REGEX = Regex(
        """^(localhost|127\.\d{1,3}\.\d{1,3}\.\d{1,3}|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[0-1])\.\d{1,3}\.\d{1,3}|\[::1\])(:\d{1,5})?(/.*)?$""",
        RegexOption.IGNORE_CASE
    )
    private val IPV4_PORT_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d{1,5})?(/.*)?$""")

    fun isHomeUrl(url: String?): Boolean =
        url.isNullOrBlank() || url.equals(HOME_URL, ignoreCase = true)

    fun isBlockedScheme(input: String): Boolean {
        val lower = input.trim().lowercase(Locale.ROOT)
        return lower.startsWith("javascript:") || lower.startsWith("vbscript:")
    }

    fun isHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase(Locale.ROOT)
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    fun extractHost(url: String?): String? =
        url?.let { runCatching { Uri.parse(it).host }.getOrNull() }

    fun normalizeHost(hostOrUrl: String?): String? {
        if (hostOrUrl.isNullOrBlank()) return null
        val candidate = if (hostOrUrl.contains("://")) extractHost(hostOrUrl) else hostOrUrl
        return candidate?.trim()
            ?.lowercase(Locale.ROOT)
            ?.removePrefix("www.")
            ?.trimEnd('.')
            ?.takeIf { it.isNotEmpty() }
    }

    fun normalizeShortcutUrl(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty() || isBlockedScheme(text)) return null
        val lower = text.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://")) return text
        if (LOCAL_HOST_REGEX.matches(text) || IPV4_PORT_REGEX.matches(text)) return "http://$text"
        if (!text.contains(' ') && text.contains('.')) return "https://$text"
        return null
    }

    fun toUrl(input: String, engine: String, customSearchTemplate: String = ""): String? {
        val text = input.trim()
        if (text.isEmpty()) return HOME_URL
        if (isBlockedScheme(text)) return null
        val lower = text.lowercase(Locale.ROOT)
        if (lower == HOME_URL) return HOME_URL
        if (lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("about:") || lower.startsWith("data:")
        ) {
            return text
        }
        if (LOCAL_HOST_REGEX.matches(text) || IPV4_PORT_REGEX.matches(text)) {
            return "http://$text"
        }
        if (!text.contains(' ') && text.contains('.') && !text.endsWith('.')) {
            return "https://$text"
        }
        // Quick bang shortcuts (e.g. "yt musica", "gh atlas", "w brasil", "ddg privacidade")
        resolveBang(text)?.let { return it }
        return searchUrl(engine, text, customSearchTemplate)
    }

    private fun resolveBang(text: String): String? {
        val sp = text.indexOf(' ')
        if (sp <= 0 || sp >= text.length - 1) return null
        val prefix = text.substring(0, sp).lowercase(Locale.ROOT)
        val term = text.substring(sp + 1).trim()
        if (term.isEmpty()) return null
        val q = URLEncoder.encode(term, "UTF-8")
        return when (prefix) {
            "g" -> "https://www.google.com/search?hl=pt-BR&q=$q"
            "yt" -> "https://www.youtube.com/results?search_query=$q"
            "gh" -> "https://github.com/search?q=$q"
            "w" -> "https://pt.wikipedia.org/w/index.php?search=$q"
            "ddg" -> "https://duckduckgo.com/?q=$q"
            "b" -> "https://www.bing.com/search?q=$q"
            "br" -> "https://search.brave.com/search?q=$q"
            "y" -> "https://yandex.com/search/?text=$q"
            "sp" -> "https://www.startpage.com/do/search?query=$q"
            "q" -> "https://www.qwant.com/?q=$q"
            else -> null
        }
    }

    fun searchUrl(engine: String, query: String, customTemplate: String = ""): String {
        val q = URLEncoder.encode(query, "UTF-8")
        return when (engine.lowercase(Locale.ROOT)) {
            "google" -> "https://www.google.com/search?hl=pt-BR&q=$q"
            "bing" -> "https://www.bing.com/search?q=$q"
            "brave" -> "https://search.brave.com/search?q=$q"
            "duckduckgo" -> "https://duckduckgo.com/?q=$q"
            "ecosia" -> "https://www.ecosia.org/search?q=$q"
            "yahoo" -> "https://br.search.yahoo.com/search?p=$q"
            "yandex" -> "https://yandex.com/search/?text=$q"
            "startpage" -> "https://www.startpage.com/do/search?query=$q"
            "qwant" -> "https://www.qwant.com/?q=$q"
            "custom" -> {
                val tpl = customTemplate.trim()
                if (tpl.contains("%s")) tpl.replace("%s", q)
                else if (tpl.startsWith("http://") || tpl.startsWith("https://")) "$tpl$q"
                else "https://www.google.com/search?hl=pt-BR&q=$q"
            }
            else -> "https://www.google.com/search?hl=pt-BR&q=$q"
        }
    }
}
