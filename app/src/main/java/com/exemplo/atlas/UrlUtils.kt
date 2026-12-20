package com.exemplo.atlas

import android.net.Uri
import java.net.URLEncoder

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
        val lower = input.trim().lowercase()
        return lower.startsWith("javascript:") || lower.startsWith("vbscript:")
    }

    fun isHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    fun extractHost(url: String?): String? =
        url?.let { runCatching { Uri.parse(it).host }.getOrNull() }

    fun toUrl(input: String, engine: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return HOME_URL
        if (isBlockedScheme(text)) return null
        val lower = text.lowercase()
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
        return searchUrl(engine, text)
    }

    fun searchUrl(engine: String, query: String): String {
        val q = URLEncoder.encode(query, "UTF-8")
        return when (engine) {
            "google" -> "https://www.google.com/search?q=$q"
            "bing" -> "https://www.bing.com/search?q=$q"
            else -> "https://duckduckgo.com/?q=$q"
        }
    }
}
