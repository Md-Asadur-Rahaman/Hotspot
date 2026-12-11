package com.example.hotspot.data

import android.content.Context
import androidx.room.Room
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Removes messages whose local expiry timestamp has elapsed. */
class MessageExpiryWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        val db = Room.databaseBuilder(
            applicationCaontext,
            HotspotDatabase::class.java,
            "hotspot.db"
        )
            .addMigrations(
                HotspotDatabaseMigrations.MIGRATION_2_3,
                HotspotDatabaseMigrations.MIGRATION_3_4,
                HotspotDatabaseMigrations.MIGRATION_4_5,
                HotspotDatabaseMigrations.MIGRATION_5_6
            )
            .build()

        try {
            db.dao().deleteExpired()
        } finally {
            db.close()
        }

        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}
