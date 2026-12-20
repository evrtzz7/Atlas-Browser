package com.exemplo.atlas.core

import android.net.Uri
import java.util.ArrayDeque

data class NetworkEntry(
    val timestampMs: Long,
    val url: String,
    val host: String,
    val type: String,
    val blocked: Boolean
)

data class MediaResource(
    val url: String,
    val kind: String,
    val host: String
)

object NetworkLogStore {
    private const val MAX_ENTRIES = 300
    private val entries = ArrayDeque<NetworkEntry>(MAX_ENTRIES)
    private val media = LinkedHashMap<String, MediaResource>()

    @Synchronized
    fun record(url: String, blocked: Boolean) {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        val type = classify(url)
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(NetworkEntry(System.currentTimeMillis(), url, host, type, blocked))

        if (!blocked && (type == "HLS" || type == "DASH" || type == "VIDEO" || type == "AUDIO" || type == "IMG")) {
            val key = normalizeMediaKey(url)
            if (!media.containsKey(key) && media.size < 120) {
                media[key] = MediaResource(url, type, host)
            }
        }
    }

    @Synchronized
    fun snapshotLogs(): List<NetworkEntry> = entries.toList().asReversed()

    @Synchronized
    fun snapshotMedia(): List<MediaResource> = media.values.toList().asReversed()

    @Synchronized
    fun clear() {
        entries.clear()
        media.clear()
    }

    private fun classify(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            clean.endsWith(".m3u8") -> "HLS"
            clean.endsWith(".mpd") -> "DASH"
            clean.endsWith(".mp4") || clean.endsWith(".webm") || clean.endsWith(".mkv") -> "VIDEO"
            clean.endsWith(".mp3") || clean.endsWith(".m4a") || clean.endsWith(".flac") || clean.endsWith(".ogg") -> "AUDIO"
            clean.endsWith(".jpg") || clean.endsWith(".jpeg") || clean.endsWith(".png") || clean.endsWith(".webp") -> "IMG"
            clean.endsWith(".js") -> "JS"
            clean.endsWith(".css") -> "CSS"
            clean.contains("/api/") || clean.endsWith(".json") -> "XHR"
            else -> "REQ"
        }
    }

    private fun normalizeMediaKey(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
        val path = uri.path.orEmpty()
        return "${uri.host.orEmpty()}$path"
    }
}
