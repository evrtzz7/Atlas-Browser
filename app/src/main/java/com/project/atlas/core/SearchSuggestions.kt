package com.project.atlas.core

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight live search autocomplete engine (no extra dependencies).
 * Fetches real-time suggestions in PT-BR and ignores stale responses.
 */
object SearchSuggestions {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val seq = AtomicInteger(0)
    private const val TIMEOUT_MS = 2500

    fun fetchAsync(
        query: String,
        engine: String,
        maxItems: Int = 6,
        onResult: (query: String, suggestions: List<String>) -> Unit
    ) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            onResult(query, emptyList())
            return
        }
        val token = seq.incrementAndGet()
        Thread {
            val results = runCatching { fetchBlocking(trimmed, engine, maxItems) }.getOrDefault(emptyList())
            if (seq.get() != token) return@Thread
            mainHandler.post {
                if (seq.get() == token) {
                    onResult(query, results)
                }
            }
        }.apply {
            name = "atlas-suggest"
            isDaemon = true
            start()
        }
    }

    fun cancelPending() {
        seq.incrementAndGet()
    }

    private fun fetchBlocking(query: String, engine: String, maxItems: Int): List<String> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoint = when (engine) {
            "bing" -> "https://api.bing.com/osjson.aspx?query=$encoded"
            "duckduckgo", "brave", "startpage", "qwant" -> "https://duckduckgo.com/ac/?q=$encoded&type=list"
            else -> "https://suggestqueries.google.com/complete/search?client=firefox&hl=pt-BR&q=$encoded"
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
            setRequestProperty("Accept", "application/json,text/plain,*/*")
        }
        return try {
            if (conn.responseCode !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONArray(body)
            val arr = if (root.length() >= 2) root.optJSONArray(1) else null
            if (arr == null) return emptyList()
            val out = ArrayList<String>(minOf(arr.length(), maxItems))
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty() && !item.equals(query, ignoreCase = true)) {
                    out.add(item)
                    if (out.size >= maxItems) break
                }
            }
            out
        } finally {
            conn.disconnect()
        }
    }
}
