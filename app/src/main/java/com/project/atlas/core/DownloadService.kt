package com.project.atlas.core

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.project.atlas.DownloadsActivity
import com.project.atlas.R
import com.project.atlas.data.DownloadStatus
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight Foreground Service (dataSync) for background download progress notifications.
 * Supports progress bar, smoothed speed (KB/s or MB/s), ETA, and Pause/Resume/Cancel actions.
 * Designed for low RAM overhead (no extra dependencies).
 */
class DownloadService : Service() {

    private lateinit var notificationManager: NotificationManager
    private val trackedStates = ConcurrentHashMap<Long, AtlasDownloader.DownloadProgress>()
    private var foregroundDownloadId: Long = -1L
    private var isForeground: Boolean = false

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)

        when (intent?.action) {
            ACTION_PAUSE -> {
                val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0L) {
                    AtlasDownloader.pause(applicationContext, id)
                }
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0L) {
                    AtlasDownloader.resume(applicationContext, id)
                }
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0L) {
                    AtlasDownloader.cancel(applicationContext, id)
                    trackedStates.remove(id)
                    cancelNotification(id)
                    rebalanceForegroundOrStop()
                }
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0L) {
                    val state = AtlasDownloader.DownloadProgress(
                        id = id,
                        filename = intent.getStringExtra(EXTRA_FILENAME).orEmpty().ifBlank { "download" },
                        downloadedBytes = intent.getLongExtra(EXTRA_DOWNLOADED, 0L),
                        totalBytes = intent.getLongExtra(EXTRA_TOTAL, -1L),
                        speedBytesPerSec = intent.getLongExtra(EXTRA_SPEED_BPS, 0L),
                        etaSeconds = intent.getLongExtra(EXTRA_ETA_SEC, -1L),
                        status = DownloadStatus.fromString(intent.getStringExtra(EXTRA_STATUS)),
                        canPauseResume = intent.getBooleanExtra(EXTRA_CAN_PAUSE, true),
                        localUri = intent.getStringExtra(EXTRA_LOCAL_URI),
                        mimeType = intent.getStringExtra(EXTRA_MIME_TYPE)
                    )
                    handleStateUpdate(state)
                } else {
                    rebalanceForegroundOrStop()
                }
                return START_NOT_STICKY
            }
            ACTION_STOP_IF_IDLE -> {
                rebalanceForegroundOrStop()
                return START_NOT_STICKY
            }
            else -> {
                rebalanceForegroundOrStop()
                return START_NOT_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ dataSync FGS timeout safeguard (targetSdk 37)
        if (isForeground) {
            runCatching { stopForeground(STOP_FOREGROUND_DETACH) }
            isForeground = false
            foregroundDownloadId = -1L
        }
        stopSelf(startId)
    }

    override fun onDestroy() {
        isForeground = false
        foregroundDownloadId = -1L
        trackedStates.clear()
        super.onDestroy()
    }

    private fun handleStateUpdate(state: AtlasDownloader.DownloadProgress) {
        when (state.status) {
            DownloadStatus.PENDING, DownloadStatus.RUNNING -> {
                trackedStates[state.id] = state
                val notif = buildProgressNotification(state)
                if (!isForeground) {
                    promoteToForeground(state.id, notif)
                } else if (canPostNotifications(this)) {
                    runCatching { notificationManager.notify(notifIdFor(state.id), notif) }
                }
            }
            DownloadStatus.PAUSED -> {
                trackedStates.remove(state.id)
                val pausedNotif = buildPausedNotification(state)
                if (foregroundDownloadId == state.id) {
                    detachOrSwapForeground(state.id, pausedNotif)
                } else if (canPostNotifications(this)) {
                    runCatching { notificationManager.notify(notifIdFor(state.id), pausedNotif) }
                }
                rebalanceForegroundOrStop()
            }
            DownloadStatus.COMPLETED, DownloadStatus.CANCELLED, DownloadStatus.FAILED -> {
                trackedStates.remove(state.id)
                if (foregroundDownloadId == state.id) {
                    val replacement = trackedStates.values.firstOrNull()
                    if (replacement != null) {
                        promoteToForeground(replacement.id, buildProgressNotification(replacement))
                        cancelNotification(state.id)
                    } else {
                        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                        isForeground = false
                        foregroundDownloadId = -1L
                    }
                } else {
                    cancelNotification(state.id)
                }
                if (state.status == DownloadStatus.FAILED && canPostNotifications(this)) {
                    runCatching { notificationManager.notify(notifIdFor(state.id), buildFailedNotification(state)) }
                }
                // Evita notificação duplicada quando o app está aberto (MainActivity exibe o banner único).
                if (state.status == DownloadStatus.COMPLETED && AtlasDownloader.onDownloadCompleted == null && canPostNotifications(this)) {
                    runCatching { notificationManager.notify(notifIdFor(state.id), buildCompletedNotification(state)) }
                }
                rebalanceForegroundOrStop()
            }
        }
    }

    private fun detachOrSwapForeground(pausedId: Long, pausedNotif: Notification) {
        val nextActive = trackedStates.values.firstOrNull()
        if (nextActive != null) {
            promoteToForeground(nextActive.id, buildProgressNotification(nextActive))
            if (canPostNotifications(this)) {
                runCatching { notificationManager.notify(notifIdFor(pausedId), pausedNotif) }
            }
        } else {
            runCatching { stopForeground(STOP_FOREGROUND_DETACH) }
            isForeground = false
            foregroundDownloadId = -1L
            if (canPostNotifications(this)) {
                runCatching { notificationManager.notify(notifIdFor(pausedId), pausedNotif) }
            }
        }
    }

    private fun rebalanceForegroundOrStop() {
        val active = trackedStates.values.firstOrNull()
        if (active != null) {
            if (!isForeground || !trackedStates.containsKey(foregroundDownloadId)) {
                promoteToForeground(active.id, buildProgressNotification(active))
            }
            return
        }
        if (isForeground) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForeground = false
            foregroundDownloadId = -1L
        }
        stopSelf()
    }

    private fun promoteToForeground(downloadId: Long, notification: Notification) {
        val notifId = notifIdFor(downloadId)
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(notifId, notification)
            }
        }.isSuccess
        if (ok) {
            isForeground = true
            foregroundDownloadId = downloadId
        }
    }

    private fun cancelNotification(downloadId: Long) {
        runCatching { notificationManager.cancel(notifIdFor(downloadId)) }
    }

    private fun buildProgressNotification(state: AtlasDownloader.DownloadProgress): Notification {
        val total = state.totalBytes
        val downloaded = state.downloadedBytes.coerceAtLeast(0L)
        val hasTotal = total > 0L
        val pct = if (hasTotal) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0

        val contentText = buildString {
            if (hasTotal) {
                append("$pct% · ${formatBytes(downloaded)} / ${formatBytes(total)}")
            } else if (downloaded > 0L) {
                append(formatBytes(downloaded))
            } else {
                append("Conectando…")
            }
            if (state.speedBytesPerSec > 0L) {
                append(" · ${formatSpeed(state.speedBytesPerSec)}")
            }
            if (state.etaSeconds >= 0L && hasTotal) {
                append(" · ${formatEta(state.etaSeconds)}")
            }
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(state.filename)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openDownloadsPendingIntent(state.id))
            .setProgress(100, pct, !hasTotal)

        if (state.canPauseResume) {
            builder.addAction(
                0,
                "Pausar",
                serviceActionPendingIntent(ACTION_PAUSE, state.id, 1)
            )
        }
        builder.addAction(
            0,
            "Cancelar",
            serviceActionPendingIntent(ACTION_CANCEL, state.id, 2)
        )
        return builder.build()
    }

    private fun buildPausedNotification(state: AtlasDownloader.DownloadProgress): Notification {
        val text = if (state.totalBytes > 0L) {
            val pct = ((state.downloadedBytes * 100L) / state.totalBytes).toInt().coerceIn(0, 100)
            "Pausado · $pct% (${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)})"
        } else {
            "Pausado · ${formatBytes(state.downloadedBytes)}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(state.filename)
            .setContentText(text)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openDownloadsPendingIntent(state.id))
            .addAction(
                0,
                "Retomar",
                serviceActionPendingIntent(ACTION_RESUME, state.id, 3)
            )
            .addAction(
                0,
                "Cancelar",
                serviceActionPendingIntent(ACTION_CANCEL, state.id, 2)
            )
            .build()
    }

    private fun buildCompletedNotification(state: AtlasDownloader.DownloadProgress): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Download concluído")
            .setContentText(state.filename)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openDownloadsPendingIntent(state.id))
            .build()
    }

    private fun buildFailedNotification(state: AtlasDownloader.DownloadProgress): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Falha no download")
            .setContentText(state.filename)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openDownloadsPendingIntent(state.id))

        if (state.canPauseResume) {
            builder.addAction(
                0,
                "Retomar",
                serviceActionPendingIntent(ACTION_RESUME, state.id, 3)
            )
        }
        return builder.build()
    }

    private fun openDownloadsPendingIntent(downloadId: Long): PendingIntent {
        val intent = Intent(this, DownloadsActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val reqCode = ((downloadId and 0x0FFFFFFFL) * 10L + 9L).toInt()
        return PendingIntent.getActivity(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun serviceActionPendingIntent(action: String, downloadId: Long, salt: Int): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).apply {
            this.action = action
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        val reqCode = ((downloadId and 0x0FFFFFFFL) * 10L + salt.toLong()).toInt()
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_ID = "atlas_downloads_channel"
        const val ACTION_UPDATE = "com.project.atlas.action.DOWNLOAD_UPDATE"
        const val ACTION_PAUSE = "com.project.atlas.action.DOWNLOAD_PAUSE"
        const val ACTION_RESUME = "com.project.atlas.action.DOWNLOAD_RESUME"
        const val ACTION_CANCEL = "com.project.atlas.action.DOWNLOAD_CANCEL"
        const val ACTION_STOP_IF_IDLE = "com.project.atlas.action.DOWNLOAD_STOP_IF_IDLE"

        private const val EXTRA_DOWNLOAD_ID = "extra_dl_id"
        private const val EXTRA_FILENAME = "extra_dl_filename"
        private const val EXTRA_DOWNLOADED = "extra_dl_downloaded"
        private const val EXTRA_TOTAL = "extra_dl_total"
        private const val EXTRA_SPEED_BPS = "extra_dl_speed_bps"
        private const val EXTRA_ETA_SEC = "extra_dl_eta_sec"
        private const val EXTRA_STATUS = "extra_dl_status"
        private const val EXTRA_CAN_PAUSE = "extra_dl_can_pause"
        private const val EXTRA_LOCAL_URI = "extra_dl_local_uri"
        private const val EXTRA_MIME_TYPE = "extra_dl_mime_type"

        private const val NOTIF_BASE_ID = 4100

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Progresso e controles de downloads em segundo plano"
                        setShowBadge(false)
                        enableVibration(false)
                        enableLights(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun canPostNotifications(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun publish(context: Context, progress: AtlasDownloader.DownloadProgress) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, DownloadService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_DOWNLOAD_ID, progress.id)
                putExtra(EXTRA_FILENAME, progress.filename)
                putExtra(EXTRA_DOWNLOADED, progress.downloadedBytes)
                putExtra(EXTRA_TOTAL, progress.totalBytes)
                putExtra(EXTRA_SPEED_BPS, progress.speedBytesPerSec)
                putExtra(EXTRA_ETA_SEC, progress.etaSeconds)
                putExtra(EXTRA_STATUS, progress.status.name)
                putExtra(EXTRA_CAN_PAUSE, progress.canPauseResume)
                putExtra(EXTRA_LOCAL_URI, progress.localUri)
                putExtra(EXTRA_MIME_TYPE, progress.mimeType)
            }

            val wantsForeground = progress.status == DownloadStatus.RUNNING ||
                progress.status == DownloadStatus.PENDING

            runCatching {
                if (wantsForeground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appCtx, intent)
                } else {
                    appCtx.startService(intent)
                }
            }.onFailure {
                // Fallback seguro caso o sistema restrinja startForegroundService em background
                runCatching { appCtx.startService(intent) }
            }
        }

        private fun notifIdFor(downloadId: Long): Int =
            NOTIF_BASE_ID + ((downloadId and 0x7FFFFFFFL) % 1000L).toInt()

        fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", safe / (1024.0 * 1024.0 * 1024.0))
                safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
                safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
                else -> "$safe B"
            }
        }

        fun formatSpeed(bytesPerSec: Long): String {
            val safe = bytesPerSec.coerceAtLeast(0L)
            return when {
                safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB/s", safe / (1024.0 * 1024.0))
                safe >= 1024L -> String.format(Locale.US, "%.0f KB/s", safe / 1024.0)
                else -> "$safe B/s"
            }
        }

        fun formatEta(seconds: Long): String {
            if (seconds < 0L) return ""
            val h = seconds / 3600L
            val m = (seconds % 3600L) / 60L
            val s = seconds % 60L
            return when {
                h > 0L -> String.format(Locale.US, "~%dh %02dm", h, m)
                m > 0L -> String.format(Locale.US, "~%dm %02ds", m, s)
                else -> "~${s.coerceAtLeast(1L)}s"
            }
        }
    }
}
