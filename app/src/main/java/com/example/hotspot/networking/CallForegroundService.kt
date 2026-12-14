package com.example.hotspot.networking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.example.hotspot.MainActivity

/**
 * Keeps an active user-started local audio/video call alive while the app is backgrounded.
 * The service never starts by itself; MainActivity starts it only after runtime permissions
 * are granted and the user accepts/places a call.
 */
class CallForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCallService()
            return START_NOT_STICKY
        }

        val video = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true
        createNotificationChannel()
        val notification = buildNotification(video)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (video) serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireCallWakeLock()
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Hotspot calls",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps an active Hotspot audio or video call connected."
                    setShowBadge(false)
                }
            )
        }
    }

    private fun buildNotification(video: Boolean): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (video) "Hotspot video call" else "Hotspot audio call"
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(title)
            .setContentText("Call in progress · Tap to return to Hotspot")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .build()
    }

    private fun acquireCallWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = wakeLock ?: powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Hotspot:ActiveCall"
        ).also { wakeLock = it }
        if (!lock.isHeld) {
            // Four-hour safety timeout; the normal hang-up path releases it immediately.
            lock.acquire(4L * 60L * 60L * 1000L)
        }
    }

    private fun stopCallService() {
        releaseCallWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseCallWakeLock() {
        runCatching {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseCallWakeLock()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.hotspot.action.STOP_CALL_SERVICE"
        const val EXTRA_VIDEO = "com.example.hotspot.extra.VIDEO_CALL"
        private const val CHANNEL_ID = "hotspot_active_call"
        private const val NOTIFICATION_ID = 702
    }
}
