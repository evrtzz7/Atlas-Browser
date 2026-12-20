package com.project.atlas.core

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.app.DownloadManager
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import com.project.atlas.data.DownloadRecord
import com.project.atlas.data.DownloadStatus
import com.project.atlas.data.DownloadStore
import android.webkit.WebView
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONTokener
import java.util.Locale

enum class UserAgentPreset(val id: String, val label: String, val ua: String?) {
    ANDROID("android", "Android (Padrao)", null),
    DESKTOP_LINUX(
        "desktop_linux",
        "Desktop Linux (Chrome)",
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    ),
    IPHONE_SAFARI(
        "iphone_safari",
        "iPhone (Safari)",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1"
    ),
    CUSTOM("custom", "Personalizado", null);

    companion object {
        fun fromId(id: String?): UserAgentPreset =
            entries.firstOrNull { it.id == id } ?: ANDROID
    }
}

object BrowserTools {
    private const val MAX_SOURCE_CHARS = 250_000

    fun resolveUserAgent(
        preset: UserAgentPreset,
        customUa: String?,
        defaultWebViewUa: String
    ): String = when (preset) {
        UserAgentPreset.ANDROID -> defaultWebViewUa
        UserAgentPreset.DESKTOP_LINUX,
        UserAgentPreset.IPHONE_SAFARI -> preset.ua ?: defaultWebViewUa
        UserAgentPreset.CUSTOM -> customUa?.trim()?.takeIf { it.isNotEmpty() } ?: defaultWebViewUa
    }

    fun printOrSavePdf(activity: Activity, webView: WebView, title: String?): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        val url = webView.url ?: return false
        if (url.isBlank() || url == "about:blank") return false
        return try {
            val pm = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
            val jobName = (title?.takeIf { it.isNotBlank() } ?: "Atlas_Page")
                .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
                .take(80)
            val adapter = webView.createPrintDocumentAdapter(jobName)
            pm.print(jobName, adapter, PrintAttributes.Builder().build())
            true
        } catch (_: Exception) {
            Toast.makeText(activity, "Impressao/PDF indisponivel", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun viewPageSource(activity: Activity, webView: WebView) {
        if (activity.isFinishing || activity.isDestroyed) return
        val js = "(function(){return document.documentElement?document.documentElement.outerHTML:'';})();"
        webView.evaluateJavascript(js) { raw ->
            if (activity.isFinishing || activity.isDestroyed) return@evaluateJavascript
            val html = try {
                when (val decoded = JSONTokener(raw ?: "null").nextValue()) {
                    is String -> decoded
                    else -> ""
                }
            } catch (_: Exception) {
                ""
            }
            val display = if (html.length > MAX_SOURCE_CHARS) {
                html.take(MAX_SOURCE_CHARS) + "\n\n/* Truncado em $MAX_SOURCE_CHARS caracteres */"
            } else {
                html.ifEmpty { "<!-- Sem codigo-fonte disponivel -->" }
            }
            val tv = TextView(activity).apply {
                text = display
                typeface = Typeface.MONOSPACE
                textSize = 11f
                setTextIsSelectable(true)
                setPadding(32, 24, 32, 24)
            }
            val hScroll = HorizontalScrollView(activity).apply { addView(tv) }
            val vScroll = ScrollView(activity).apply { addView(hScroll) }
            MaterialAlertDialogBuilder(activity)
                .setTitle("Codigo-fonte")
                .setView(vScroll)
                .setPositiveButton("Copiar") { _, _ -> copyText(activity, "Codigo", display) }
                .setNegativeButton("Fechar", null)
                .show()
        }
    }

    fun copyUrl(context: Context, url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return false
        return copyText(context, "Link", clean)
    }

    fun shareUrl(activity: Activity, title: String?, url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty() || activity.isFinishing || activity.isDestroyed) return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title?.takeIf { it.isNotBlank() } ?: clean)
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        return try {
            activity.startActivity(Intent.createChooser(intent, "Compartilhar"))
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, "Nenhum app para compartilhar", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun buildTranslateUrl(
        pageUrl: String?,
        targetLang: String = Locale.getDefault().language.ifBlank { "pt" }
    ): String? {
        val clean = pageUrl?.trim().orEmpty()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return null
        return "https://translate.google.com/translate?sl=auto&tl=${Uri.encode(targetLang)}&u=${Uri.encode(clean)}"
    }


    fun guessMimeType(item: MediaResource): String = when (item.ext.lowercase(Locale.ROOT)) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "m3u8" -> "application/vnd.apple.mpegurl"
        "mpd" -> "application/dash+xml"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        else -> if (item.kind == "AUDIO") "audio/*" else "video/*"
    }

    fun openExternalPlayer(activity: Activity, url: String, mimeType: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), mimeType)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(Intent.createChooser(intent, "Abrir com player"))
            true
        } catch (_: Exception) {
            Toast.makeText(activity, "Nenhum player compatível encontrado", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun enqueueMediaDownload(
        context: Context,
        url: String,
        mimeType: String,
        userAgent: String? = null,
        referer: String? = null
    ): Boolean {
        val cleanUrl = url.trim()
        val lower = cleanUrl.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            Toast.makeText(context, "Link não suportado pelo gerenciador (ex.: blob/data)", Toast.LENGTH_SHORT).show()
            return false
        }
        if (lower.contains(".m3u8")) {
            Toast.makeText(context, "Stream HLS (.m3u8): use player externo ou copie o link", Toast.LENGTH_SHORT).show()
            return false
        }
        return try {
            val safeMime = mimeType.ifBlank { "application/octet-stream" }
            val fname = URLUtil.guessFileName(cleanUrl, null, safeMime)
            val req = DownloadManager.Request(Uri.parse(cleanUrl))
                .setMimeType(safeMime)
                .setTitle(fname)
                .setAllowedNetworkTypes(
                    DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fname)
            val cookies = runCatching { CookieManager.getInstance().getCookie(cleanUrl) }.getOrNull()
            if (!cookies.isNullOrBlank()) req.addRequestHeader("Cookie", cookies)
            if (!userAgent.isNullOrBlank()) req.addRequestHeader("User-Agent", userAgent)
            if (!referer.isNullOrBlank()) req.addRequestHeader("Referer", referer)
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(req)
            DownloadStore.record(
                context,
                DownloadRecord(
                    id = id,
                    filename = fname,
                    url = cleanUrl,
                    mimeType = safeMime,
                    sizeBytes = -1L,
                    status = DownloadStatus.PENDING
                )
            )
            Toast.makeText(context, "Download iniciado: $fname", Toast.LENGTH_SHORT).show()
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Falha ao iniciar download", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun copyText(context: Context, label: String, text: String): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copiado", Toast.LENGTH_SHORT).show()
        return true
    }
}
