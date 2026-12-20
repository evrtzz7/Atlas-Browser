package com.project.atlas.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import com.project.atlas.data.DownloadRecord
import com.project.atlas.data.DownloadStatus
import com.project.atlas.data.DownloadStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Gerenciador de download direto via HttpURLConnection + MediaStore.
 * Evita que downloads fiquem presos em "PENDENTE" no DownloadManager do sistema.
 */
object AtlasDownloader {
    private const val MAX_REDIRECTS = 6
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 16 * 1024
    private const val PROGRESS_INTERVAL_MS = 300L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val idGenerator = AtomicLong(System.currentTimeMillis())

    fun start(
        context: Context,
        rawUrl: String,
        suggestedFilename: String? = null,
        mimeType: String? = null,
        userAgent: String? = null,
        referer: String? = null,
        contentDisposition: String? = null
    ): Boolean {
        val appCtx = context.applicationContext
        val cleanUrl = rawUrl.trim()
        val lower = cleanUrl.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            toast(appCtx, "Link não suportado para download (ex.: blob/data)")
            return false
        }
        if (lower.contains(".m3u8")) {
            toast(appCtx, "Stream HLS (.m3u8): use player externo ou copie o link")
            return false
        }

        val safeMime = mimeType?.trim()?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val guessed = suggestedFilename?.trim()?.takeIf { it.isNotBlank() }
            ?: URLUtil.guessFileName(cleanUrl, contentDisposition, safeMime)
        val safeName = sanitizeFilename(guessed)
        val downloadId = idGenerator.incrementAndGet()

        DownloadStore.record(
            appCtx,
            DownloadRecord(
                id = downloadId,
                filename = safeName,
                url = cleanUrl,
                mimeType = safeMime,
                sizeBytes = -1L,
                status = DownloadStatus.RUNNING,
                timestamp = System.currentTimeMillis(),
                downloadedBytes = 0L,
                localUri = ""
            )
        )
        toast(appCtx, "Baixando: $safeName")

        thread(name = "AtlasDownload-$downloadId", isDaemon = true) {
            performDownload(
                appCtx = appCtx,
                id = downloadId,
                initialUrl = cleanUrl,
                filename = safeName,
                mimeType = safeMime,
                userAgent = userAgent,
                referer = referer
            )
        }
        return true
    }

    private fun performDownload(
        appCtx: Context,
        id: Long,
        initialUrl: String,
        filename: String,
        mimeType: String,
        userAgent: String?,
        referer: String?
    ) {
        var conn: HttpURLConnection? = null
        var mediaUri: Uri? = null
        var legacyFile: File? = null
        try {
            var currentUrl = initialUrl
            var redirects = 0
            while (true) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "identity")
                    val ua = userAgent?.trim().orEmpty()
                    if (ua.isNotEmpty()) setRequestProperty("User-Agent", ua)
                    val ref = referer?.trim().orEmpty()
                    if (ref.isNotEmpty()) setRequestProperty("Referer", ref)
                    val cookies = runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull()
                    if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                }
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                        throw IllegalStateException("Redirecionamento inválido ($code)")
                    }
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    redirects++
                    continue
                }
                conn = c
                if (code >= 400) {
                    throw IllegalStateException("Erro HTTP $code")
                }
                break
            }

            val activeConn = conn ?: throw IllegalStateException("Falha na conexão")
            val contentLength = activeConn.contentLengthLong.takeIf { it > 0L } ?: -1L
            val serverMime = activeConn.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: mimeType

            val target: Pair<OutputStream, Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, serverMime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = appCtx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Não foi possível criar o arquivo em Downloads")
                mediaUri = uri
                val os = appCtx.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Não foi possível abrir o arquivo para escrita")
                os to uri
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val outFile = uniqueFile(dir, filename)
                legacyFile = outFile
                FileOutputStream(outFile) to Uri.fromFile(outFile)
            }

            val (outStream, outUri) = target
            var written = 0L
            var lastUpdate = 0L
            val buffer = ByteArray(BUFFER_SIZE)

            activeConn.inputStream.use { input ->
                outStream.use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= PROGRESS_INTERVAL_MS) {
                            lastUpdate = now
                            DownloadStore.updateProgress(
                                ctx = appCtx,
                                id = id,
                                downloadedBytes = written,
                                totalBytes = contentLength,
                                status = DownloadStatus.RUNNING
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                appCtx.contentResolver.update(mediaUri, doneValues, null, null)
            }

            val finalSize = if (written > 0L) written else contentLength
            DownloadStore.updateProgress(
                ctx = appCtx,
                id = id,
                downloadedBytes = finalSize,
                totalBytes = finalSize,
                status = DownloadStatus.COMPLETED,
                localUri = outUri.toString(),
                mimeType = serverMime
            )
            toast(appCtx, "Download concluído: $filename")
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
                runCatching { appCtx.contentResolver.delete(mediaUri, null, null) }
            }
            legacyFile?.let { runCatching { if (it.exists()) it.delete() } }
            DownloadStore.updateProgress(
                ctx = appCtx,
                id = id,
                downloadedBytes = 0L,
                totalBytes = -1L,
                status = DownloadStatus.FAILED
            )
            val reason = e.message?.takeIf { it.isNotBlank() } ?: "Erro de rede"
            toast(appCtx, "Falha no download: $reason")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_")
            .trim(' ', '.')
        return cleaned.ifBlank { "download_${System.currentTimeMillis()}" }.take(120)
    }

    private fun uniqueFile(dir: File, filename: String): File {
        var candidate = File(dir, filename)
        if (!candidate.exists()) return candidate
        val dot = filename.lastIndexOf('.')
        val base = if (dot > 0) filename.substring(0, dot) else filename
        val ext = if (dot > 0) filename.substring(dot) else ""
        var i = 1
        while (candidate.exists() && i < 1000) {
            candidate = File(dir, "${base}_($i)$ext")
            i++
        }
        return candidate
    }

    private fun toast(context: Context, msg: String) {
        mainHandler.post {
            runCatching {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
