package com.example.hotspot.data

import android.content.Context
import java.io.File
import androidx.room.Room
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Removes messages whose local expiry timestamp has elapsed. */
class MessageExpiryWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val db = try {
            Room.databaseBuilder(
                applicationContext,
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return Result.retry()
        }

        return try {
            val expiredFiles = db.dao().expiredAttachmentPaths()
            db.dao().deleteExpired()
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                expiredFiles.forEach { path -> runCatching { File(path).delete() } }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        } finally {
            db.close()
        }
    }
}
