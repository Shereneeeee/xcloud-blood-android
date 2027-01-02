package com.xcloudsuite.blood

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Foreground service ringan untuk Android 14+ (API 34) agar AudioPlaybackCapture
 * (hanya audio internal game xCloud Suite Blood, tanpa mikrofon) berjalan stabil.
 */
class CloudRecordService : Service() {

    companion object {
        private const val CHANNEL_ID = "xcloud_cloud_record"
        private const val NOTIF_ID = 4108

        fun start(context: Context, title: String) {
            val intent = Intent(context, CloudRecordService::class.java).apply {
                putExtra("title", title)
            }
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, CloudRecordService::class.java))
            } catch (_: Exception) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val gameTitle = intent?.getStringExtra("title").orEmpty().ifBlank { "xCloud" }
        ensureChannel()
        val notif = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Merekam Stream Cloud")
                .setContentText("$gameTitle (video cloud + audio internal)")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Merekam Stream Cloud")
                .setContentText("$gameTitle")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setOngoing(true)
                .build()
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            AppLogger.w("CloudRecord", "startForeground warn: ${e.message}")
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Rekam Stream Cloud",
                    NotificationManager.IMPORTANCE_LOW
                )
                mgr.createNotificationChannel(ch)
            }
        }
    }
}
