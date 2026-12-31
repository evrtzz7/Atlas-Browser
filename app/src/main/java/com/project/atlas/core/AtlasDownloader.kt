package com.project.atlas.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.widget.Toast
import androidx.core.content.FileProvider
import com.project.atlas.data.DownloadRecord
import com.project.atlas.data.DownloadStatus
import com.project.atlas.data.DownloadStore
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Gerenciador de download direto avançado via HttpURLConnection + MediaStore.
 * ZERO dependências externas.
 *
 * Recursos:
 * - Suporte real a `data:` URIs (Base64 e URL-encoded) com extensão derivada do MIME.
 * - Parser robusto de `Content-Disposition` (RFC 5987 `filename*=UTF-8''...` e `filename="..."`).
 * - Pausa / Retomada via HTTP `Range` (`bytes=<offset>-`) com arquivo parcial em `cacheDir`
 *   e fallback limpo para reiniciar quando o servidor responde `200 OK`.
 * - Cancelamento limpo por `id` via `AtomicBoolean`.
 * - Retry automático leve (até 2 novas tentativas com backoff curto em quedas/timeouts).
 * - Mapeamento honesto para streams `.m3u8`, `.mpd` e links `blob:` (com helper JS opcional).
 */
object AtlasDownloader {
    private const val MAX_REDIRECTS = 6
    private const val MAX_RETRIES = 2
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 16 * 1024
    private const val PROGRESS_INTERVAL_MS = 300L
    private const val MAX_DATA_URI_RECORD_URL_LEN = 512
    private const val MAX_FILENAME_LENGTH = 120
    private const val PART_DIR_NAME = "atlas_dl_parts"
    private const val BACKOFF_POLL_MS = 100L
    private val RETRY_BACKOFF_MS = longArrayOf(800L, 1_800L)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerThreadIndex = AtomicInteger(1)
    private val downloadExecutor = Executors.newFixedThreadPool(3) { runnable ->
        Thread(runnable, "AtlasDownloadWorker-${workerThreadIndex.getAndIncrement()}").apply { isDaemon = true }
    }
    private val idGenerator = AtomicLong(System.currentTimeMillis())
    private val activeTasks = ConcurrentHashMap<Long, DownloadTask>()
    private val activeBlobSessions = ConcurrentHashMap<Long, BlobSession>()

    private class BlobSession(
        val id: Long,
        val filename: String,
        val mimeType: String,
        val totalExpected: Long,
        val output: FinalOutput,
        @Volatile var writtenBytes: Long = 0L,
        @Volatile var lastUpdateMs: Long = 0L,
        @Volatile var lastSampleBytes: Long = 0L,
        @Volatile var smoothedSpeedBps: Double = 0.0,
        @Volatile var closed: Boolean = false
    )

    data class DownloadProgress(
        val id: Long,
        val filename: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
        val etaSeconds: Long,
        val status: DownloadStatus,
        val canPauseResume: Boolean = true,
        val localUri: String? = null,
        val mimeType: String? = null
    )

    data class CompletedDownload(
        val id: Long,
        val filename: String,
        val mimeType: String,
        val localUri: String,
        val sizeBytes: Long
    )

    @Volatile
    var onDownloadCompleted: ((CompletedDownload) -> Unit)? = null

    @Volatile
    private var pendingCompleted: CompletedDownload? = null

    fun consumePendingCompleted(): CompletedDownload? {
        val item = pendingCompleted
        pendingCompleted = null
        return item
    }

    private class DownloadTask(
        val id: Long,
        val url: String,
        @Volatile var filename: String,
        @Volatile var mimeType: String,
        @Volatile var userAgent: String? = null,
        @Volatile var referer: String? = null,
        @Volatile var contentDisposition: String? = null,
        val pauseRequested: AtomicBoolean = AtomicBoolean(false),
        val cancelRequested: AtomicBoolean = AtomicBoolean(false),
        val running: AtomicBoolean = AtomicBoolean(false),
        @Volatile var activeConn: HttpURLConnection? = null
    )

    private data class ParsedDataUri(
        val mimeType: String,
        val bytes: ByteArray
    )

    private class DownloadPausedException : RuntimeException("Download pausado")
    private class DownloadCancelledException : RuntimeException("Download cancelado")
    private class RetryableHttpException(val code: Int, message: String) : IOException(message)

    /**
     * Inicia um download. Mantém a mesma assinatura da versão anterior.
     */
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
        if (cleanUrl.isEmpty()) {
            toast(appCtx, "Link de download vazio ou inválido")
            return false
        }

        val lower = cleanUrl.lowercase(Locale.ROOT)

        // 1) Suporte real a data: URIs
        if (lower.startsWith("data:")) {
            return startDataUriDownload(
                appCtx = appCtx,
                dataUri = cleanUrl,
                suggestedFilename = suggestedFilename,
                hintedMime = mimeType,
                contentDisposition = contentDisposition
            )
        }

        // 2) Mapeamento honesto para blob:, streams adaptativos e esquemas não suportados
        if (lower.startsWith("blob:")) {
            toast(appCtx, "Preparando captura blob: pela aba ativa...")
            return false
        }

        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            val scheme = cleanUrl.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
            val label = if (scheme.isNotBlank()) "$scheme:" else "desconhecido"
            toast(appCtx, "Esquema de link não suportado para download direto ($label)")
            return false
        }

        // Sem restrição de tipo: permite baixar qualquer arquivo direto, inclusive .apk, .xapk, .apkm, .m3u8 e .mpd.

        val safeMime = normalizeMime(mimeType) ?: "application/octet-stream"
        val cdName = parseContentDisposition(contentDisposition)
        val rawName = suggestedFilename?.trim()?.takeIf { it.isNotBlank() }
            ?: cdName
            ?: URLUtil.guessFileName(cleanUrl, contentDisposition, safeMime)
        val safeName = sanitizeFilename(rawName, safeMime)
        val downloadId = nextDownloadId()

        val task = DownloadTask(
            id = downloadId,
            url = cleanUrl,
            filename = safeName,
            mimeType = safeMime,
            userAgent = userAgent,
            referer = referer,
            contentDisposition = contentDisposition
        )
        activeTasks[downloadId] = task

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
        emitProgress(
            appCtx,
            DownloadProgress(
                id = downloadId,
                filename = safeName,
                downloadedBytes = 0L,
                totalBytes = -1L,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                status = DownloadStatus.RUNNING,
                canPauseResume = true,
                mimeType = safeMime
            )
        )

        launchDownloadWorker(appCtx, task, isResumeAttempt = false)
        return true
    }

    /**
     * Pausa um download HTTP/HTTPS em andamento mantendo o arquivo parcial em cacheDir.
     */
    fun pause(context: Context, id: Long): Boolean {
        val appCtx = context.applicationContext
        val task = activeTasks[id] ?: return false
        if (!task.running.get()) return false
        task.pauseRequested.set(true)
        disconnectAsync(task)
        val saved = partFileFor(appCtx, id).let { if (it.exists()) it.length() else 0L }
        DownloadStore.updateProgress(
            ctx = appCtx,
            id = id,
            downloadedBytes = saved,
            totalBytes = -1L,
            status = DownloadStatus.PAUSED
        )
        emitProgress(
            appCtx,
            DownloadProgress(
                id = id,
                filename = task.filename,
                downloadedBytes = saved,
                totalBytes = DownloadStore.list(appCtx).firstOrNull { it.id == id }?.sizeBytes ?: -1L,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                status = DownloadStatus.PAUSED,
                canPauseResume = true,
                mimeType = task.mimeType
            )
        )
        return true
    }

    /**
     * Retoma um download pausado ou com falha via HTTP `Range` (`bytes=<offset>-`),
     * aproveitando o arquivo parcial em `cacheDir` quando disponível.
     */
    fun resume(
        context: Context,
        id: Long,
        userAgent: String? = null,
        referer: String? = null
    ): Boolean {
        val appCtx = context.applicationContext
        val existingTask = activeTasks[id]
        if (existingTask != null && existingTask.running.get()) {
            return false
        }

        val record = DownloadStore.list(appCtx).firstOrNull { it.id == id }
        val url = existingTask?.url ?: record?.url.orEmpty().trim()
        val lower = url.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            toast(appCtx, "Este download não pode ser retomado.")
            return false
        }

        val filename = existingTask?.filename
            ?: record?.filename?.takeIf { it.isNotBlank() }
            ?: sanitizeFilename(URLUtil.guessFileName(url, null, record?.mimeType), record?.mimeType)
        val mime = existingTask?.mimeType
            ?: normalizeMime(record?.mimeType)
            ?: "application/octet-stream"

        val task = (existingTask ?: DownloadTask(
            id = id,
            url = url,
            filename = filename,
            mimeType = mime
        )).apply {
            pauseRequested.set(false)
            cancelRequested.set(false)
            if (!userAgent.isNullOrBlank()) this.userAgent = userAgent
            if (!referer.isNullOrBlank()) this.referer = referer
        }
        activeTasks[id] = task

        val offset = partFileFor(appCtx, id).let { if (it.exists()) it.length() else 0L }
        DownloadStore.updateProgress(
            ctx = appCtx,
            id = id,
            downloadedBytes = offset,
            totalBytes = record?.sizeBytes ?: -1L,
            status = DownloadStatus.RUNNING
        )
        toast(appCtx, if (offset > 0L) "Retomando: ${task.filename}" else "Baixando: ${task.filename}")
        emitProgress(
            appCtx,
            DownloadProgress(
                id = id,
                filename = task.filename,
                downloadedBytes = offset,
                totalBytes = record?.sizeBytes ?: -1L,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                status = DownloadStatus.RUNNING,
                canPauseResume = true,
                mimeType = task.mimeType
            )
        )

        launchDownloadWorker(appCtx, task, isResumeAttempt = offset > 0L)
        return true
    }

    /**
     * Cancela um download ativo ou pausado e remove o arquivo temporário parcial.
     */
    fun cancel(context: Context, id: Long): Boolean {
        val appCtx = context.applicationContext
        activeBlobSessions[id]?.let {
            abortBlobDownload(appCtx, id, "Download cancelado")
            return true
        }
        val task = activeTasks[id]
        val partFile = partFileFor(appCtx, id)

        if (task != null) {
            task.cancelRequested.set(true)
            task.pauseRequested.set(false)
            disconnectAsync(task)
            if (!task.running.get()) {
                runCatching { if (partFile.exists()) partFile.delete() }
                activeTasks.remove(id)
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = id,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    status = DownloadStatus.CANCELLED
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = id,
                        filename = task.filename,
                        downloadedBytes = 0L,
                        totalBytes = -1L,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        status = DownloadStatus.CANCELLED,
                        canPauseResume = false
                    )
                )
            }
            return true
        }

        if (partFile.exists()) {
            runCatching { partFile.delete() }
        }
        val cancelledName = DownloadStore.list(appCtx).firstOrNull { it.id == id }?.filename ?: "download"
        DownloadStore.updateProgress(
            ctx = appCtx,
            id = id,
            downloadedBytes = 0L,
            totalBytes = -1L,
            status = DownloadStatus.CANCELLED
        )
        emitProgress(
            appCtx,
            DownloadProgress(
                id = id,
                filename = cancelledName,
                downloadedBytes = 0L,
                totalBytes = -1L,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                status = DownloadStatus.CANCELLED,
                canPauseResume = false
            )
        )
        return true
    }

    fun isActive(id: Long): Boolean = activeTasks[id]?.running?.get() == true

    fun hasPartialFile(context: Context, id: Long): Boolean {
        val f = partFileFor(context.applicationContext, id)
        return f.exists() && f.length() > 0L
    }

    /**
     * Streaming chunked (384 KB por fatia) para `blob:` URIs de qualquer tamanho (incluindo > 15 MB).
     * Verifica primeiro `window.__atlasBlobCache` caso a página já tenha chamado `revokeObjectURL`.
     */
    fun buildBlobDownloadJs(
        blobUrl: String,
        suggestedFilename: String? = null,
        mimeType: String? = null,
        bridgeName: String = "AtlasBlobBridge"
    ): String {
        val safeUrl = jsQuote(blobUrl)
        val safeName = jsQuote(suggestedFilename.orEmpty())
        val safeMime = jsQuote(mimeType.orEmpty())
        val safeBridge = jsQuote(bridgeName)
        return """
            (function() {
              var bridge = window[$safeBridge];
              if (!bridge) { return; }
              var url = $safeUrl;
              var name = $safeName;
              var hintMime = $safeMime;
              function reportErr(msg) {
                if (typeof bridge.onBlobError === 'function') bridge.onBlobError(String(msg || 'Erro desconhecido'));
              }
              function bytesToBase64(bytes) {
                var binary = '';
                var chunk = 0x8000;
                for (var i = 0; i < bytes.length; i += chunk) {
                  binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
                }
                return btoa(binary);
              }
              function streamBlob(blob) {
                if (!blob) { reportErr('Blob vazio ou inacessível'); return; }
                var resolvedMime = blob.type || hintMime || 'application/octet-stream';
                if (typeof bridge.onBlobStart === 'function' &&
                    typeof bridge.onBlobChunk === 'function' &&
                    typeof bridge.onBlobEnd === 'function') {
                  var sessionId = bridge.onBlobStart(name, resolvedMime, blob.size || -1);
                  if (!sessionId || Number(sessionId) <= 0) {
                    reportErr('Não foi possível iniciar o arquivo de destino');
                    return;
                  }
                  var sliceSize = 384 * 1024;
                  var offset = 0;
                  function nextChunk() {
                    if (offset >= blob.size) {
                      bridge.onBlobEnd(sessionId);
                      return;
                    }
                    var end = Math.min(offset + sliceSize, blob.size);
                    blob.slice(offset, end).arrayBuffer().then(function(buf) {
                      var b64 = bytesToBase64(new Uint8Array(buf));
                      var ok = bridge.onBlobChunk(sessionId, b64);
                      if (!ok) {
                        reportErr('Falha ao gravar dados do blob');
                        return;
                      }
                      offset = end;
                      setTimeout(nextChunk, 0);
                    }).catch(function(e) {
                      if (typeof bridge.onBlobAbort === 'function') bridge.onBlobAbort(sessionId, String(e));
                      else reportErr(e);
                    });
                  }
                  nextChunk();
                } else if (typeof bridge.onBlobData === 'function') {
                  var reader = new FileReader();
                  reader.onloadend = function() {
                    bridge.onBlobData(reader.result || '', name, resolvedMime);
                  };
                  reader.onerror = function() { reportErr('Falha ao ler dados blob:'); };
                  reader.readAsDataURL(blob);
                }
              }
              var cached = (window.__atlasBlobCache && window.__atlasBlobCache[url]) ? window.__atlasBlobCache[url] : null;
              if (cached) {
                streamBlob(cached);
              } else {
                fetch(url)
                  .then(function(r) { return r.blob(); })
                  .then(streamBlob)
                  .catch(reportErr);
              }
            })();
        """.trimIndent()
    }

    fun beginBlobDownload(
        context: Context,
        suggestedFilename: String?,
        mimeType: String?,
        totalSize: Long
    ): Long {
        val appCtx = context.applicationContext
        val resolvedMime = normalizeMime(mimeType) ?: "application/octet-stream"
        val ext = extensionForMime(resolvedMime)
        val rawName = suggestedFilename?.trim()?.takeIf { it.isNotBlank() }
            ?: "download_${System.currentTimeMillis()}.$ext"
        val safeName = sanitizeFilename(ensureExtension(rawName, ext), resolvedMime)
        val downloadId = nextDownloadId()
        return try {
            val out = openFinalOutput(appCtx, safeName, resolvedMime)
            val session = BlobSession(
                id = downloadId,
                filename = safeName,
                mimeType = resolvedMime,
                totalExpected = totalSize,
                output = out
            )
            activeBlobSessions[downloadId] = session
            DownloadStore.record(
                appCtx,
                DownloadRecord(
                    id = downloadId,
                    filename = safeName,
                    url = "blob:$resolvedMime;stream",
                    mimeType = resolvedMime,
                    sizeBytes = if (totalSize > 0L) totalSize else -1L,
                    status = DownloadStatus.RUNNING,
                    timestamp = System.currentTimeMillis(),
                    downloadedBytes = 0L,
                    localUri = ""
                )
            )
            toast(appCtx, "Baixando: $safeName")
            emitProgress(
                appCtx,
                DownloadProgress(
                    id = downloadId,
                    filename = safeName,
                    downloadedBytes = 0L,
                    totalBytes = if (totalSize > 0L) totalSize else -1L,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    status = DownloadStatus.RUNNING,
                    canPauseResume = false,
                    mimeType = resolvedMime
                )
            )
            downloadId
        } catch (e: Exception) {
            toast(appCtx, "Erro ao iniciar blob: ${e.message ?: "falha de escrita"}")
            -1L
        }
    }

    fun appendBlobChunk(context: Context, sessionId: Long, base64Chunk: String): Boolean {
        val session = activeBlobSessions[sessionId] ?: return false
        if (session.closed) return false
        val appCtx = context.applicationContext
        return synchronized(session) {
            if (session.closed) return@synchronized false
            try {
                val bytes = Base64.decode(base64Chunk, Base64.DEFAULT)
                if (bytes.isNotEmpty()) {
                    session.output.stream.write(bytes)
                    session.writtenBytes += bytes.size.toLong()
                    val now = System.currentTimeMillis()
                    if (now - session.lastUpdateMs >= PROGRESS_INTERVAL_MS) {
                        val dtMs = (now - session.lastUpdateMs).coerceAtLeast(1L)
                        if (session.lastUpdateMs > 0L) {
                            val deltaBytes = (session.writtenBytes - session.lastSampleBytes).coerceAtLeast(0L)
                            val instantBps = (deltaBytes * 1000.0) / dtMs.toDouble()
                            session.smoothedSpeedBps = if (session.smoothedSpeedBps <= 0.0) {
                                instantBps
                            } else {
                                session.smoothedSpeedBps * 0.7 + instantBps * 0.3
                            }
                        }
                        session.lastUpdateMs = now
                        session.lastSampleBytes = session.writtenBytes
                        val total = if (session.totalExpected > 0L) session.totalExpected else -1L
                        val speed = session.smoothedSpeedBps.toLong()
                        val eta = computeEtaSeconds(session.writtenBytes, total, speed)
                        DownloadStore.updateProgress(
                            ctx = appCtx,
                            id = session.id,
                            downloadedBytes = session.writtenBytes,
                            totalBytes = total,
                            status = DownloadStatus.RUNNING
                        )
                        emitProgress(
                            appCtx,
                            DownloadProgress(
                                id = session.id,
                                filename = session.filename,
                                downloadedBytes = session.writtenBytes,
                                totalBytes = total,
                                speedBytesPerSec = speed,
                                etaSeconds = eta,
                                status = DownloadStatus.RUNNING,
                                canPauseResume = false,
                                mimeType = session.mimeType
                            )
                        )
                    }
                }
                true
            } catch (e: Exception) {
                abortBlobDownload(appCtx, sessionId, e.message)
                false
            }
        }
    }

    fun finishBlobDownload(context: Context, sessionId: Long): Boolean {
        val session = activeBlobSessions.remove(sessionId) ?: return false
        val appCtx = context.applicationContext
        return synchronized(session) {
            if (session.closed) return@synchronized false
            session.closed = true
            try {
                session.output.stream.flush()
                session.output.stream.close()
                finalizeMediaStoreEntry(appCtx, session.output.mediaUri)
                val size = session.writtenBytes
                val uriStr = session.output.uri.toString()
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = session.id,
                    downloadedBytes = size,
                    totalBytes = size,
                    status = DownloadStatus.COMPLETED,
                    localUri = uriStr,
                    mimeType = session.mimeType
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = session.id,
                        filename = session.filename,
                        downloadedBytes = size,
                        totalBytes = size,
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        status = DownloadStatus.COMPLETED,
                        canPauseResume = false,
                        localUri = uriStr,
                        mimeType = session.mimeType
                    )
                )
                notifyCompleted(
                    CompletedDownload(
                        id = session.id,
                        filename = session.filename,
                        mimeType = session.mimeType,
                        localUri = uriStr,
                        sizeBytes = size
                    )
                )
                true
            } catch (e: Exception) {
                cleanupOutput(appCtx, session.output.mediaUri, session.output.legacyFile)
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = session.id,
                    downloadedBytes = session.writtenBytes,
                    totalBytes = -1L,
                    status = DownloadStatus.FAILED
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = session.id,
                        filename = session.filename,
                        downloadedBytes = session.writtenBytes,
                        totalBytes = -1L,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        status = DownloadStatus.FAILED,
                        canPauseResume = false,
                        mimeType = session.mimeType
                    )
                )
                toast(appCtx, "Falha ao finalizar blob: ${e.message ?: "erro"}")
                false
            }
        }
    }

    fun abortBlobDownload(context: Context, sessionId: Long, reason: String? = null) {
        val session = activeBlobSessions.remove(sessionId) ?: return
        val appCtx = context.applicationContext
        synchronized(session) {
            if (session.closed) return
            session.closed = true
            runCatching { session.output.stream.close() }
            cleanupOutput(appCtx, session.output.mediaUri, session.output.legacyFile)
            val isUserCancel = reason == "Download cancelado"
            DownloadStore.updateProgress(
                ctx = appCtx,
                id = session.id,
                downloadedBytes = session.writtenBytes,
                totalBytes = -1L,
                status = if (isUserCancel) DownloadStatus.CANCELLED else DownloadStatus.FAILED
            )
            emitProgress(
                appCtx,
                DownloadProgress(
                    id = session.id,
                    filename = session.filename,
                    downloadedBytes = session.writtenBytes,
                    totalBytes = -1L,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    status = if (isUserCancel) DownloadStatus.CANCELLED else DownloadStatus.FAILED,
                    canPauseResume = false,
                    mimeType = session.mimeType
                )
            )
            if (!reason.isNullOrBlank()) {
                toast(appCtx, "Falha no download blob: $reason")
            }
        }
    }

    /**
     * Parser robusto de `Content-Disposition` (RFC 6266 / RFC 5987).
     * Suporta `filename*=UTF-8''...`, `filename="..."` (com escapes) e `filename=token`.
     */
    fun parseContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null

        // Prioridade 1: filename* (RFC 5987), ex.: filename*=UTF-8'pt-BR'relat%C3%B3rio%20final.pdf
        val extRegex = Regex("(?i)filename\\*\\s*=\\s*([^;]+)")
        val extMatch = extRegex.find(header)
        if (extMatch != null) {
            val rawValue = extMatch.groupValues[1].trim().trim('"')
            val decoded = decodeRfc5987Value(rawValue)
            if (!decoded.isNullOrBlank()) return decoded
        }

        // Prioridade 2: filename="..." com suporte a escapes \" e \\
        val quotedRegex = Regex("(?i)filename\\s*=\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        val quotedMatch = quotedRegex.find(header)
        if (quotedMatch != null) {
            val unescaped = quotedMatch.groupValues[1]
                .replace(Regex("\\\\(.)"), "$1")
                .trim()
            if (unescaped.isNotBlank()) return unescaped
        }

        // Prioridade 3: filename=token sem aspas
        val plainRegex = Regex("(?i)filename\\s*=\\s*([^;\\r\\n]+)")
        val plainMatch = plainRegex.find(header)
        if (plainMatch != null) {
            val token = plainMatch.groupValues[1].trim().trim('"')
            if (token.isNotBlank()) return token
        }

        return null
    }

    private fun decodeRfc5987Value(raw: String): String? {
        val firstQuote = raw.indexOf('\'')
        if (firstQuote < 0) return percentDecode(raw, StandardCharsets.UTF_8)
        val secondQuote = raw.indexOf('\'', firstQuote + 1)
        if (secondQuote < 0) return percentDecode(raw, StandardCharsets.UTF_8)

        val charsetName = raw.substring(0, firstQuote).trim()
        val encodedValue = raw.substring(secondQuote + 1).trim()
        val charset = runCatching {
            if (charsetName.isNotBlank()) Charset.forName(charsetName) else StandardCharsets.UTF_8
        }.getOrDefault(StandardCharsets.UTF_8)
        return percentDecode(encodedValue, charset)
    }

    private fun percentDecode(input: String, charset: Charset): String? {
        return runCatching {
            val out = ByteArrayOutputStream(input.length)
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                if (ch == '%' && i + 2 < input.length) {
                    val hi = Character.digit(input[i + 1], 16)
                    val lo = Character.digit(input[i + 2], 16)
                    if (hi >= 0 && lo >= 0) {
                        out.write((hi shl 4) + lo)
                        i += 3
                        continue
                    }
                }
                val bytes = ch.toString().toByteArray(charset)
                out.write(bytes)
                i++
            }
            String(out.toByteArray(), charset).trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    // -------------------------------------------------------------------------
    // Suporte a data: URIs
    // -------------------------------------------------------------------------

    private fun startDataUriDownload(
        appCtx: Context,
        dataUri: String,
        suggestedFilename: String?,
        hintedMime: String?,
        contentDisposition: String?
    ): Boolean {
        val commaIndex = dataUri.indexOf(',')
        if (commaIndex < 0) {
            toast(appCtx, "URI data: inválida (sem separador de dados)")
            return false
        }

        val header = dataUri.substring(5, commaIndex)
        val headerParts = header.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val isBase64 = headerParts.any { it.equals("base64", ignoreCase = true) }
        val headerMime = headerParts.firstOrNull { !it.contains('=') && !it.equals("base64", ignoreCase = true) }
        val resolvedMime = normalizeMime(headerMime)
            ?: normalizeMime(hintedMime)
            ?: if (isBase64) "application/octet-stream" else "text/plain"

        val ext = extensionForMime(resolvedMime)
        val cdName = parseContentDisposition(contentDisposition)
        val baseRaw = suggestedFilename?.trim()?.takeIf { it.isNotBlank() }
            ?: cdName
            ?: "download_${System.currentTimeMillis()}.$ext"
        val withExt = ensureExtension(baseRaw, ext)
        val safeName = sanitizeFilename(withExt, resolvedMime)
        val downloadId = nextDownloadId()

        val recordUrl = if (dataUri.length <= MAX_DATA_URI_RECORD_URL_LEN) {
            dataUri
        } else {
            "data:$resolvedMime;inline"
        }

        DownloadStore.record(
            appCtx,
            DownloadRecord(
                id = downloadId,
                filename = safeName,
                url = recordUrl,
                mimeType = resolvedMime,
                sizeBytes = -1L,
                status = DownloadStatus.RUNNING,
                timestamp = System.currentTimeMillis(),
                downloadedBytes = 0L,
                localUri = ""
            )
        )
        toast(appCtx, "Salvando: $safeName")

        downloadExecutor.execute {
            var mediaUri: Uri? = null
            var legacyFile: File? = null
            try {
                val parsed = decodeDataUri(dataUri)
                val bytes = parsed.bytes
                val (outStream, outUri, createdMediaUri, createdLegacyFile) =
                    openFinalOutput(appCtx, safeName, parsed.mimeType)
                mediaUri = createdMediaUri
                legacyFile = createdLegacyFile

                outStream.use { os ->
                    os.write(bytes)
                    os.flush()
                }
                finalizeMediaStoreEntry(appCtx, mediaUri)

                val size = bytes.size.toLong()
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = downloadId,
                    downloadedBytes = size,
                    totalBytes = size,
                    status = DownloadStatus.COMPLETED,
                    localUri = outUri.toString(),
                    mimeType = parsed.mimeType
                )
                notifyCompleted(
                    CompletedDownload(
                        id = downloadId,
                        filename = safeName,
                        mimeType = parsed.mimeType,
                        localUri = outUri.toString(),
                        sizeBytes = size
                    )
                )
            } catch (e: Exception) {
                cleanupOutput(appCtx, mediaUri, legacyFile)
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = downloadId,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    status = DownloadStatus.FAILED
                )
                val reason = e.message?.takeIf { it.isNotBlank() } ?: "Erro ao decodificar data:"
                toast(appCtx, "Falha no download: $reason")
            }
        }
        return true
    }

    private fun decodeDataUri(dataUri: String): ParsedDataUri {
        val commaIndex = dataUri.indexOf(',')
        if (commaIndex < 0) throw IllegalArgumentException("URI data: malformada")

        val meta = dataUri.substring(5, commaIndex)
        val payload = dataUri.substring(commaIndex + 1)
        val parts = meta.split(';').map { it.trim() }.filter { it.isNotEmpty() }

        val isBase64 = parts.any { it.equals("base64", ignoreCase = true) }
        val mime = parts.firstOrNull { !it.contains('=') && !it.equals("base64", ignoreCase = true) }
            ?.let { normalizeMime(it) }
            ?: if (isBase64) "application/octet-stream" else "text/plain"

        val charsetName = parts
            .firstOrNull { it.startsWith("charset=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim()
            ?.trim('"')
        val charset = runCatching {
            if (!charsetName.isNullOrBlank()) Charset.forName(charsetName) else StandardCharsets.UTF_8
        }.getOrDefault(StandardCharsets.UTF_8)

        val bytes = if (isBase64) {
            val sanitized = if (payload.contains('%')) {
                URLDecoder.decode(payload.replace("+", "%2B"), StandardCharsets.UTF_8.name())
            } else {
                payload
            }
            Base64.decode(sanitized.replace(Regex("\\s+"), ""), Base64.DEFAULT)
        } else {
            // Preserva '+' literal em payloads URL-encoded não-form
            val decoded = URLDecoder.decode(payload.replace("+", "%2B"), charset.name())
            decoded.toByteArray(charset)
        }

        return ParsedDataUri(mimeType = mime, bytes = bytes)
    }

    // -------------------------------------------------------------------------
    // Worker HTTP/HTTPS com Range, Pause/Resume, Cancel e Retry
    // -------------------------------------------------------------------------

    private fun launchDownloadWorker(appCtx: Context, task: DownloadTask, isResumeAttempt: Boolean) {
        if (!task.running.compareAndSet(false, true)) return
        downloadExecutor.execute {
            try {
                performHttpDownloadWithRetry(appCtx, task, isResumeAttempt)
            } finally {
                task.activeConn = null
                task.running.set(false)
            }
        }
    }

    private fun performHttpDownloadWithRetry(
        appCtx: Context,
        task: DownloadTask,
        initialResumeAttempt: Boolean
    ) {
        val partFile = partFileFor(appCtx, task.id)
        var attempt = 0
        var resumeAttempt = initialResumeAttempt

        while (true) {
            try {
                checkControlFlags(task)
                val currentOffset = if (partFile.exists()) partFile.length() else 0L
                val result = executeHttpTransfer(
                    appCtx = appCtx,
                    task = task,
                    partFile = partFile,
                    offset = currentOffset,
                    isResumeAttempt = resumeAttempt && currentOffset > 0L
                )

                // Move/copia o arquivo parcial completo para MediaStore/Downloads
                val (outStream, outUri, mediaUri, legacyFile) =
                    openFinalOutput(appCtx, task.filename, result.mimeType)
                try {
                    FileInputStream(partFile).use { input ->
                        outStream.use { output ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                    finalizeMediaStoreEntry(appCtx, mediaUri)
                } catch (copyErr: Exception) {
                    cleanupOutput(appCtx, mediaUri, legacyFile)
                    throw copyErr
                }

                val finalSize = if (result.writtenBytes > 0L) result.writtenBytes else result.totalBytes
                runCatching { if (partFile.exists()) partFile.delete() }
                activeTasks.remove(task.id)

                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = task.id,
                    downloadedBytes = finalSize,
                    totalBytes = finalSize,
                    status = DownloadStatus.COMPLETED,
                    localUri = outUri.toString(),
                    mimeType = result.mimeType
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = task.id,
                        filename = task.filename,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        status = DownloadStatus.COMPLETED,
                        canPauseResume = false,
                        localUri = outUri.toString(),
                        mimeType = result.mimeType
                    )
                )
                notifyCompleted(
                    CompletedDownload(
                        id = task.id,
                        filename = task.filename,
                        mimeType = result.mimeType,
                        localUri = outUri.toString(),
                        sizeBytes = finalSize
                    )
                )
                return
            } catch (_: DownloadPausedException) {
                val saved = if (partFile.exists()) partFile.length() else 0L
                val knownTotal = DownloadStore.list(appCtx).firstOrNull { it.id == task.id }?.sizeBytes ?: -1L
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = task.id,
                    downloadedBytes = saved,
                    totalBytes = knownTotal,
                    status = DownloadStatus.PAUSED
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = task.id,
                        filename = task.filename,
                        downloadedBytes = saved,
                        totalBytes = knownTotal,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        status = DownloadStatus.PAUSED,
                        canPauseResume = true,
                        mimeType = task.mimeType
                    )
                )
                toast(appCtx, "Download pausado: ${task.filename}")
                return
            } catch (_: DownloadCancelledException) {
                runCatching { if (partFile.exists()) partFile.delete() }
                activeTasks.remove(task.id)
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = task.id,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    status = DownloadStatus.CANCELLED
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = task.id,
                        filename = task.filename,
                        downloadedBytes = 0L,
                        totalBytes = -1L,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        status = DownloadStatus.CANCELLED,
                        canPauseResume = false,
                        mimeType = task.mimeType
                    )
                )
                toast(appCtx, "Download cancelado: ${task.filename}")
                return
            } catch (e: Exception) {
                if (task.pauseRequested.get()) {
                    val saved = if (partFile.exists()) partFile.length() else 0L
                    val knownTotal = DownloadStore.list(appCtx).firstOrNull { it.id == task.id }?.sizeBytes ?: -1L
                    DownloadStore.updateProgress(
                        ctx = appCtx,
                        id = task.id,
                        downloadedBytes = saved,
                        totalBytes = knownTotal,
                        status = DownloadStatus.PAUSED
                    )
                    emitProgress(
                        appCtx,
                        DownloadProgress(
                            id = task.id,
                            filename = task.filename,
                            downloadedBytes = saved,
                            totalBytes = knownTotal,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            status = DownloadStatus.PAUSED,
                            canPauseResume = true,
                            mimeType = task.mimeType
                        )
                    )
                    toast(appCtx, "Download pausado: ${task.filename}")
                    return
                }
                if (task.cancelRequested.get()) {
                    runCatching { if (partFile.exists()) partFile.delete() }
                    activeTasks.remove(task.id)
                    DownloadStore.updateProgress(
                        ctx = appCtx,
                        id = task.id,
                        downloadedBytes = 0L,
                        totalBytes = -1L,
                        status = DownloadStatus.CANCELLED
                    )
                    emitProgress(
                        appCtx,
                        DownloadProgress(
                            id = task.id,
                            filename = task.filename,
                            downloadedBytes = 0L,
                            totalBytes = -1L,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            status = DownloadStatus.CANCELLED,
                            canPauseResume = false,
                            mimeType = task.mimeType
                        )
                    )
                    toast(appCtx, "Download cancelado: ${task.filename}")
                    return
                }

                if (attempt < MAX_RETRIES && isRetryable(e)) {
                    val waitMs = RETRY_BACKOFF_MS.getOrElse(attempt) { 1_800L }
                    attempt++
                    resumeAttempt = partFile.exists() && partFile.length() > 0L
                    sleepInterruptibly(waitMs, task)
                    continue
                }

                val saved = if (partFile.exists()) partFile.length() else 0L
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = task.id,
                    downloadedBytes = saved,
                    totalBytes = -1L,
                    status = DownloadStatus.FAILED
                )
                emitProgress(
                    appCtx,
                    DownloadProgress(
                        id = task.id,
                        filename = task.filename,
                        downloadedBytes = saved,
                        totalBytes = -1L,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        status = DownloadStatus.FAILED,
                        canPauseResume = true,
                        mimeType = task.mimeType
                    )
                )
                val reason = e.message?.takeIf { it.isNotBlank() } ?: "Erro de rede"
                toast(appCtx, "Falha no download: $reason")
                return
            }
        }
    }

    private data class TransferResult(
        val writtenBytes: Long,
        val totalBytes: Long,
        val mimeType: String
    )

    private fun executeHttpTransfer(
        appCtx: Context,
        task: DownloadTask,
        partFile: File,
        offset: Long,
        isResumeAttempt: Boolean
    ): TransferResult {
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = task.url
            var redirects = 0
            var responseCode: Int

            while (true) {
                checkControlFlags(task)
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "identity")
                    val ua = task.userAgent?.trim().orEmpty()
                    if (ua.isNotEmpty()) setRequestProperty("User-Agent", ua)
                    val ref = task.referer?.trim().orEmpty()
                    if (ref.isNotEmpty()) setRequestProperty("Referer", ref)
                    val cookies = runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull()
                    if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                    if (offset > 0L) {
                        setRequestProperty("Range", "bytes=$offset-")
                    }
                }
                task.activeConn = c
                responseCode = c.responseCode

                runCatching {
                    val setCookies = c.headerFields["Set-Cookie"]
                    if (!setCookies.isNullOrEmpty()) {
                        val cm = CookieManager.getInstance()
                        for (sc in setCookies) {
                            cm.setCookie(currentUrl, sc)
                        }
                    }
                }
                if (responseCode in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    task.activeConn = null
                    if (loc.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                        throw IllegalStateException("Redirecionamento inválido ($responseCode)")
                    }
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    redirects++
                    continue
                }
                conn = c
                break
            }

            val activeConn = conn ?: throw IOException("Falha na conexão")

            // Caso especial 416: servidor diz que o offset já atingiu ou excedeu o tamanho total
            if (responseCode == 416 && offset > 0L) {
                val rangeTotal = parseContentRangeTotal(activeConn.getHeaderField("Content-Range"))
                if (rangeTotal != null && rangeTotal > 0L && offset == rangeTotal) {
                    return TransferResult(
                        writtenBytes = offset,
                        totalBytes = rangeTotal,
                        mimeType = task.mimeType
                    )
                }
                // Offset inválido: remove arquivo parcial e reinicia do zero
                runCatching { if (partFile.exists()) partFile.delete() }
                activeConn.disconnect()
                task.activeConn = null
                return executeHttpTransfer(appCtx, task, partFile, offset = 0L, isResumeAttempt = false)
            }

            if (responseCode == 429 || responseCode == 502 || responseCode == 503 || responseCode == 504) {
                throw RetryableHttpException(responseCode, "Servidor temporariamente indisponível ($responseCode)")
            }
            if (responseCode >= 400) {
                throw IllegalStateException("Erro HTTP $responseCode")
            }

            val serverMime = activeConn.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.let { normalizeMime(it) }
                ?.takeIf { it != "application/octet-stream" }
                ?: task.mimeType
            task.mimeType = serverMime

            // Se o servidor fornecer Content-Disposition mais rico, atualiza nome do arquivo
            val serverCd = activeConn.getHeaderField("Content-Disposition")
            val serverName = parseContentDisposition(serverCd)
            if (!serverName.isNullOrBlank() && task.contentDisposition.isNullOrBlank()) {
                task.contentDisposition = serverCd
                task.filename = sanitizeFilename(serverName, serverMime)
                DownloadStore.updateProgress(
                    ctx = appCtx,
                    id = task.id,
                    downloadedBytes = offset,
                    totalBytes = -1L,
                    status = DownloadStatus.RUNNING,
                    mimeType = serverMime,
                    filename = task.filename
                )
            }

            val isPartial = responseCode == HttpURLConnection.HTTP_PARTIAL && offset > 0L
            val appendMode = isPartial
            var written = if (appendMode) offset else 0L

            if (isResumeAttempt && !isPartial && responseCode == HttpURLConnection.HTTP_OK) {
                toast(appCtx, "Servidor não suporta retomada; reiniciando download")
            }

            val totalBytes = if (isPartial) {
                parseContentRangeTotal(activeConn.getHeaderField("Content-Range"))
                    ?: activeConn.contentLengthLong.takeIf { it > 0L }?.let { offset + it }
                    ?: -1L
            } else {
                activeConn.contentLengthLong.takeIf { it > 0L } ?: -1L
            }

            partFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            var lastUpdate = 0L
            var lastSampleBytes = written
            var smoothedSpeedBps = 0.0
            val buffer = ByteArray(BUFFER_SIZE)

            activeConn.inputStream.use { input ->
                FileOutputStream(partFile, appendMode).use { output ->
                    while (true) {
                        checkControlFlags(task)
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= PROGRESS_INTERVAL_MS) {
                            if (lastUpdate > 0L) {
                                val dtMs = (now - lastUpdate).coerceAtLeast(1L)
                                val deltaBytes = (written - lastSampleBytes).coerceAtLeast(0L)
                                val instantBps = (deltaBytes * 1000.0) / dtMs.toDouble()
                                smoothedSpeedBps = if (smoothedSpeedBps <= 0.0) {
                                    instantBps
                                } else {
                                    smoothedSpeedBps * 0.7 + instantBps * 0.3
                                }
                            }
                            lastUpdate = now
                            lastSampleBytes = written
                            val speedBps = smoothedSpeedBps.toLong()
                            val etaSec = computeEtaSeconds(written, totalBytes, speedBps)
                            DownloadStore.updateProgress(
                                ctx = appCtx,
                                id = task.id,
                                downloadedBytes = written,
                                totalBytes = totalBytes,
                                status = DownloadStatus.RUNNING,
                                mimeType = serverMime
                            )
                            emitProgress(
                                appCtx,
                                DownloadProgress(
                                    id = task.id,
                                    filename = task.filename,
                                    downloadedBytes = written,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speedBps,
                                    etaSeconds = etaSec,
                                    status = DownloadStatus.RUNNING,
                                    canPauseResume = true,
                                    mimeType = serverMime
                                )
                            )
                        }
                    }
                    output.flush()
                }
            }

            checkControlFlags(task)
            return TransferResult(
                writtenBytes = written,
                totalBytes = if (totalBytes > 0L) totalBytes else written,
                mimeType = serverMime
            )
        } catch (e: IOException) {
            if (task.pauseRequested.get()) throw DownloadPausedException()
            if (task.cancelRequested.get()) throw DownloadCancelledException()
            throw e
        } finally {
            runCatching { conn?.disconnect() }
            task.activeConn = null
        }
    }

    // -------------------------------------------------------------------------
    // Helpers de arquivo / MediaStore / sanitização
    // -------------------------------------------------------------------------

    private data class FinalOutput(
        val stream: OutputStream,
        val uri: Uri,
        val mediaUri: Uri?,
        val legacyFile: File?
    )

    private fun resolveMediaStoreMime(filename: String, requestedMime: String): String {
        val lower = filename.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".apk") -> "application/vnd.android.package-archive"
            lower.endsWith(".xapk") || lower.endsWith(".apkm") || lower.endsWith(".bin") -> "application/octet-stream"
            else -> requestedMime
        }
    }

    private fun openFinalOutput(appCtx: Context, filename: String, mimeType: String): FinalOutput {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val safeMime = resolveMediaStoreMime(filename, mimeType)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, safeMime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = appCtx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Não foi possível criar o arquivo em Downloads")
            val os = try {
                appCtx.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Não foi possível abrir o arquivo para escrita")
            } catch (e: Exception) {
                runCatching { appCtx.contentResolver.delete(uri, null, null) }
                throw e
            }
            FinalOutput(stream = os, uri = uri, mediaUri = uri, legacyFile = null)
        } else {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val outFile = uniqueFile(dir, filename)
            FinalOutput(
                stream = FileOutputStream(outFile),
                uri = FileProvider.getUriForFile(
                    appCtx,
                    "${appCtx.packageName}.fileprovider",
                    outFile
                ),
                mediaUri = null,
                legacyFile = outFile
            )
        }
    }

    private fun finalizeMediaStoreEntry(appCtx: Context, mediaUri: Uri?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            var updated = appCtx.contentResolver.update(mediaUri, doneValues, null, null)
            if (updated <= 0) {
                updated = runCatching {
                    appCtx.contentResolver.update(mediaUri, doneValues, null, null)
                }.getOrDefault(0)
            }
            if (updated <= 0) {
                throw IOException("Falha ao finalizar arquivo no MediaStore (IS_PENDING)")
            }
        }
    }

    fun cleanupPendingMediaStoreOrphans(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val appCtx = context.applicationContext
        Thread {
            runCatching {
                val cutoffSeconds = (System.currentTimeMillis() / 1000L) - 3600L
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val projection = arrayOf(MediaStore.Downloads._ID)
                val selection = "${MediaStore.Downloads.IS_PENDING} = 1 AND ${MediaStore.Downloads.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.Downloads.DATE_MODIFIED} < ?"
                val args = arrayOf(appCtx.packageName, cutoffSeconds.toString())
                appCtx.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val orphanUri = android.content.ContentUris.withAppendedId(collection, id)
                        runCatching { appCtx.contentResolver.delete(orphanUri, null, null) }
                    }
                }
            }
        }.start()
    }

    private fun cleanupOutput(appCtx: Context, mediaUri: Uri?, legacyFile: File?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
            runCatching { appCtx.contentResolver.delete(mediaUri, null, null) }
        }
        legacyFile?.let { runCatching { if (it.exists()) it.delete() } }
    }

    private fun partFileFor(appCtx: Context, id: Long): File {
        val dir = File(appCtx.cacheDir, PART_DIR_NAME)
        return File(dir, "dl_$id.part")
    }

    private fun sanitizeFilename(raw: String, fallbackMime: String? = null): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val noPath = normalized
            .replace('\\', '/')
            .substringAfterLast('/')
        val cleaned = noPath
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.')

        if (cleaned.isBlank()) {
            val ext = extensionForMime(fallbackMime)
            return "download_${System.currentTimeMillis()}.$ext"
        }

        if (cleaned.length <= MAX_FILENAME_LENGTH) return cleaned
        val dot = cleaned.lastIndexOf('.')
        return if (dot > 0 && cleaned.length - dot <= 12) {
            val ext = cleaned.substring(dot)
            val baseLimit = (MAX_FILENAME_LENGTH - ext.length).coerceAtLeast(1)
            cleaned.substring(0, baseLimit).trimEnd(' ', '.') + ext
        } else {
            cleaned.take(MAX_FILENAME_LENGTH).trimEnd(' ', '.')
        }
    }

    private fun ensureExtension(filename: String, ext: String): String {
        val clean = filename.trim()
        val dot = clean.lastIndexOf('.')
        if (dot > 0 && dot < clean.length - 1) return clean
        return if (ext.isNotBlank()) "$clean.$ext" else clean
    }

    private fun extensionForMime(mime: String?): String {
        val clean = normalizeMime(mime) ?: return "bin"
        MimeTypeMap.getSingleton().getExtensionFromMimeType(clean)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return when (clean) {
            "image/svg+xml" -> "svg"
            "image/webp" -> "webp"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "application/pdf" -> "pdf"
            "application/json" -> "json"
            "application/zip" -> "zip"
            "text/csv" -> "csv"
            "text/html" -> "html"
            "text/plain" -> "txt"
            "video/mp4" -> "mp4"
            "audio/mpeg" -> "mp3"
            else -> "bin"
        }
    }

    private fun normalizeMime(raw: String?): String? {
        return raw?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it.contains('/') }
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val totalPart = header.substringAfter('/', missingDelimiterValue = "").trim()
        if (totalPart.isBlank() || totalPart == "*") return null
        return totalPart.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun isHlsUrl(lowerUrl: String): Boolean {
        val path = lowerUrl.substringBefore('?').substringBefore('#')
        return path.endsWith(".m3u8") || lowerUrl.contains(".m3u8?")
    }

    private fun isDashUrl(lowerUrl: String): Boolean {
        val path = lowerUrl.substringBefore('?').substringBefore('#')
        return path.endsWith(".mpd") || lowerUrl.contains(".mpd?")
    }

    private fun isRetryable(e: Exception): Boolean {
        return e is RetryableHttpException ||
            e is SocketTimeoutException ||
            e is ConnectException ||
            e is UnknownHostException ||
            e is EOFException ||
            e is InterruptedIOException
    }

    private fun checkControlFlags(task: DownloadTask) {
        if (task.cancelRequested.get()) throw DownloadCancelledException()
        if (task.pauseRequested.get()) throw DownloadPausedException()
    }

    private fun sleepInterruptibly(durationMs: Long, task: DownloadTask) {
        var remaining = durationMs
        while (remaining > 0L) {
            checkControlFlags(task)
            val step = remaining.coerceAtMost(BACKOFF_POLL_MS)
            try {
                Thread.sleep(step)
            } catch (_: InterruptedException) {
                checkControlFlags(task)
                return
            }
            remaining -= step
        }
    }

    private fun disconnectAsync(task: DownloadTask) {
        val c = task.activeConn ?: return
        thread(name = "AtlasDlDisconnect-${task.id}", isDaemon = true) {
            runCatching { c.disconnect() }
        }
    }

    private fun nextDownloadId(): Long = idGenerator.incrementAndGet()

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

    private fun jsQuote(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
        return "'$escaped'"
    }

    private fun emitProgress(appCtx: Context, progress: DownloadProgress) {
        DownloadService.publish(appCtx, progress)
    }

    private fun computeEtaSeconds(downloaded: Long, total: Long, speedBps: Long): Long {
        if (total <= 0L || speedBps <= 0L) return -1L
        val remaining = (total - downloaded).coerceAtLeast(0L)
        return remaining / speedBps
    }

    private fun notifyCompleted(item: CompletedDownload) {
        val cb = onDownloadCompleted
        if (cb == null) {
            pendingCompleted = item
            return
        }
        mainHandler.post {
            val activeCb = onDownloadCompleted
            if (activeCb == null) {
                pendingCompleted = item
            } else {
                runCatching { activeCb(item) }
            }
        }
    }

    fun isInstallablePackage(filename: String, mimeType: String?): Boolean {
        val lowerName = filename.lowercase(Locale.ROOT)
        val lowerMime = mimeType.orEmpty().lowercase(Locale.ROOT)
        return lowerName.endsWith(".apk") ||
            lowerMime == "application/vnd.android.package-archive"
    }

    fun openOrInstall(context: Context, localUri: String, filename: String, mimeType: String? = null) {
        if (localUri.isBlank()) {
            toast(context, "Arquivo indisponível")
            return
        }
        val rawUri = runCatching { Uri.parse(localUri) }.getOrNull()
        if (rawUri == null) {
            toast(context, "URI inválida para abrir arquivo")
            return
        }
        val shareUri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
            val filePath = rawUri.path ?: run {
                toast(context, "Caminho de arquivo inválido")
                return
            }
            val file = File(filePath)
            if (!file.exists()) {
                toast(context, "Arquivo não encontrado")
                return
            }
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrElse { rawUri }
        } else {
            rawUri
        }

        val lowerName = filename.lowercase(Locale.ROOT)
        val isApk = lowerName.endsWith(".apk") ||
            mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)

        if (isApk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            toast(context, "Permita instalar apps desconhecidos pelo Atlas")
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(permIntent) }
            return
        }

        val cleanMime = mimeType?.substringBefore(';')?.trim()
        val resolvedMime = when {
            isApk -> "application/vnd.android.package-archive"
            !cleanMime.isNullOrBlank() && cleanMime != "application/octet-stream" -> cleanMime
            else -> {
                val ext = lowerName.substringAfterLast('.', missingDelimiterValue = "")
                val guessed = if (ext.isNotBlank()) MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) else null
                guessed ?: "*/*"
            }
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareUri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(viewIntent) }.isSuccess
        if (!opened && resolvedMime != "*/*") {
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(shareUri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(fallback) }.isFailure) {
                toast(context, "Nenhum app encontrado para abrir este arquivo")
            }
        }
    }

    private fun toast(context: Context, msg: String) {
        mainHandler.post {
            runCatching {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
