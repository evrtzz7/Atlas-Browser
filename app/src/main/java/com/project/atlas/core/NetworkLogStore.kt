package com.project.atlas.core

import android.net.Uri
import java.util.ArrayDeque
import java.util.Locale

data class NetworkEntry(
    val timestampMs: Long,
    val url: String,
    val host: String,
    val type: String,
    val blocked: Boolean
)

data class MediaResource(
    val url: String,
    val kind: String,        // "VIDEO" | "AUDIO" | "HLS" | "DASH" | "IMG"
    val ext: String,         // "mp4" | "m3u8" | "webm" | "mpd" | "mp3" | "m4a" | "ogg" | "flac" | ""
    val host: String,
    val tabId: String = "global",
    val timestampMs: Long = System.currentTimeMillis(),
    val source: String = "net"
)

object NetworkLogStore {
    private const val MAX_ENTRIES = 300
    private const val MAX_MEDIA = 120
    private val entries = ArrayDeque<NetworkEntry>(MAX_ENTRIES)
    private val media = LinkedHashMap<String, MediaResource>()

    @Synchronized
    fun record(
        url: String,
        blocked: Boolean,
        tabId: String = "global",
        mimeHint: String? = null,
        source: String = "net"
    ) {
        val host = runCatching { Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        val type = classify(url, mimeHint)
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(NetworkEntry(System.currentTimeMillis(), url, host, type, blocked))

        if (!blocked && (type == "HLS" || type == "DASH" || type == "VIDEO" || type == "AUDIO" || type == "IMG")) {
            recordMediaInternal(url, host, type, tabId, source)
        }
    }

    @Synchronized
    fun recordMedia(url: String, tabId: String, kindHint: String? = null, source: String = "dom") {
        val clean = url.trim()
        if (clean.isEmpty() || clean.startsWith("blob:") || clean.startsWith("data:") || clean.startsWith("about:")) return
        val host = runCatching { Uri.parse(clean).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        val detected = classify(clean, kindHint)
        val finalKind = if (detected in setOf("HLS", "DASH", "VIDEO", "AUDIO", "IMG")) {
            detected
        } else {
            when (kindHint?.lowercase(Locale.ROOT)) {
                "audio" -> "AUDIO"
                else -> "VIDEO"
            }
        }
        recordMediaInternal(clean, host, finalKind, tabId, source)
    }

    private fun recordMediaInternal(url: String, host: String, kind: String, tabId: String, source: String) {
        val key = "$tabId|${normalizeMediaKey(url)}"
        val ext = extractExt(url, kind)
        val entry = MediaResource(url, kind, ext, host, tabId, System.currentTimeMillis(), source)
        if (media.containsKey(key)) {
            media.remove(key)
            media[key] = entry
        } else {
            if (media.size >= MAX_MEDIA) {
                val firstKey = media.keys.firstOrNull()
                if (firstKey != null) media.remove(firstKey)
            }
            media[key] = entry
        }
    }

    @Synchronized
    fun snapshotLogs(): List<NetworkEntry> = entries.toList().asReversed()

    @Synchronized
    fun snapshotMedia(tabId: String? = null, includeImages: Boolean = false): List<MediaResource> {
        return media.values.filter { item ->
            (tabId == null || item.tabId == tabId) && (includeImages || item.kind != "IMG")
        }.asReversed()
    }

    @Synchronized
    fun mediaCount(tabId: String, includeImages: Boolean = false): Int {
        return media.values.count { item ->
            item.tabId == tabId && (includeImages || item.kind != "IMG")
        }
    }

    @Synchronized
    fun clearTab(tabId: String) {
        val it = media.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.tabId == tabId) it.remove()
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        media.clear()
    }

    fun badgeLabels(item: MediaResource): Pair<String, String> {
        val cat = when (item.kind) {
            "AUDIO" -> "audio"
            "IMG" -> "img"
            else -> "video"
        }
        val ext = item.ext.ifBlank { item.kind.lowercase(Locale.ROOT) }
        return cat to ext
    }

    private fun extractExt(url: String, kind: String): String {
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val known = listOf("m3u8", "mpd", "mp4", "m4v", "webm", "mkv", "mov", "ts", "m4s", "flv", "avi", "3gp", "wmv", "f4v", "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")
        for (e in known) {
            if (clean.endsWith(".$e")) return e
        }
        return when (kind) {
            "HLS" -> "m3u8"
            "DASH" -> "mpd"
            "AUDIO" -> "mp3"
            "VIDEO" -> "mp4"
            else -> ""
        }
    }

    private fun classify(url: String, mimeHint: String? = null): String {
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val hint = mimeHint?.lowercase(Locale.ROOT).orEmpty()
        return when {
            clean.endsWith(".m3u8") || hint.contains("mpegurl") -> "HLS"
            clean.endsWith(".mpd") || hint.contains("dash+xml") -> "DASH"
            clean.endsWith(".mp4") || clean.endsWith(".m4v") || clean.endsWith(".webm") ||
                clean.endsWith(".mkv") || clean.endsWith(".mov") || clean.endsWith(".ts") || clean.endsWith(".m4s") || clean.endsWith(".flv") || clean.endsWith(".avi") || clean.endsWith(".3gp") || clean.endsWith(".wmv") || clean.endsWith(".f4v") || hint.startsWith("video/") -> "VIDEO"
            clean.endsWith(".mp3") || clean.endsWith(".m4a") || clean.endsWith(".aac") ||
                clean.endsWith(".flac") || clean.endsWith(".ogg") || clean.endsWith(".opus") || clean.endsWith(".wav") ||
                hint.startsWith("audio/") -> "AUDIO"
            clean.endsWith(".jpg") || clean.endsWith(".jpeg") || clean.endsWith(".png") || clean.endsWith(".webp") -> "IMG"
            clean.endsWith(".js") -> "JS"
            clean.endsWith(".css") -> "CSS"
            clean.contains("/api/") || clean.endsWith(".json") -> "XHR"
            else -> "REQ"
        }
    }

    private fun normalizeMediaKey(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
        return "${uri.host.orEmpty()}${uri.path.orEmpty()}"
    }
}
