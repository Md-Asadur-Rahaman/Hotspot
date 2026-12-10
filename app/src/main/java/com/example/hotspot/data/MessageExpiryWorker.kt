package com.example.hotspot.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.room.Room

/** Periodically removes messages whose local expiry timestamp has elapsed. */
class MessageExpiryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val db = Room.databaseBuilder(applicationContext, HotspotDatabase::class.java, "hotspot.db")
            .addMigrations(HotspotDatabaseMigrations.MIGRATION_2_3, HotspotDatabaseMigrations.MIGRATION_3_4, HotspotDatabaseMigrations.MIGRATION_4_5)
            .build()
        try { db.dao().deleteExpired() } finally { db.close() }
        Result.success()
    } catch (_: Exception) { Result.retry() }
}
