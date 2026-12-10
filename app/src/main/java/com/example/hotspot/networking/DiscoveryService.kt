package com.example.hotspot.networking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

/** Foreground anchor for user-enabled peer discovery/reconnect. It does not silently enable Wi-Fi. */
class DiscoveryService : Service() {
    override fun onCreate() { super.onCreate(); startForeground(NOTIFICATION_ID, notification()) }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null
    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Hotspot connection", NotificationManager.IMPORTANCE_LOW))
        return if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL).setContentTitle("Hotspot is active").setContentText("Keeping local peer connection available").setSmallIcon(android.R.drawable.stat_notify_sync_noanim).build()
        else @Suppress("DEPRECATION") Notification.Builder(this).setContentTitle("Hotspot is active").setSmallIcon(android.R.drawable.stat_notify_sync_noanim).build()
    }
    companion object { private const val CHANNEL = "hotspot_connection"; private const val NOTIFICATION_ID = 701 }
}
