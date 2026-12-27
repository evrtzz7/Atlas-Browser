package com.project.atlas.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.project.atlas.MainActivity
import com.project.atlas.R

/**
 * Mantém o processo do Atlas Browser vivo em segundo plano por até 5 minutos de inatividade
 * para evitar que as abas sejam descartadas ao alternar de app.
 * Após 5 minutos inativo, encerra o serviço automaticamente para economizar bateria.
 */
class KeepAliveService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val autoStopRunnable = Runnable {
        stopGracefully()
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopGracefully()
            return START_NOT_STICKY
        }

        val notif = buildNotification()
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            true
        }.getOrDefault(false)

        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Reinicia o cronômetro de 5 minutos de inatividade
        handler.removeCallbacks(autoStopRunnable)
        handler.postDelayed(autoStopRunnable, IDLE_TIMEOUT_MS)
        return START_NOT_STICKY
    }

    private fun stopGracefully() {
        handler.removeCallbacks(autoStopRunnable)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStopRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Segundo plano",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Mantém abas abertas por até 5 minutos após sair do navegador"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, KeepAliveService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_globe)
            .setContentTitle("Atlas Browser ativo em segundo plano")
            .setContentText("Mantendo abas abertas (encerra após 5 min inativo)")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_close, "Encerrar", stopPi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "atlas_keep_alive"
        private const val NOTIF_ID = 4401
        private const val ACTION_STOP = "com.project.atlas.action.STOP_KEEP_ALIVE"
        const val IDLE_TIMEOUT_MS = 5 * 60 * 1000L // 5 minutos

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context.applicationContext, KeepAliveService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(intent)
                } else {
                    context.applicationContext.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context.applicationContext, KeepAliveService::class.java)
                context.applicationContext.stopService(intent)
            }
        }
    }
}
