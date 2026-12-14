package com.example.hotspot.data

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val deviceId: String,
    val username: String,
    val host: String,
    val publicKey: String,
    val lastSeen: Long,
    val port: Int = 8988,
    @ColumnInfo(defaultValue = "NULL") val avatarImagePath: String? = null
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["peerId", "createdAt"]),
        Index(value = ["expiresAt"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val senderId: String,
    val body: String,
    val kind: String = "text",
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long? = null,
    val status: String = "sent",
    val deletedForEveryone: Boolean = false,
    val replyTo: String? = null,
    val reaction: String? = null,
    val deleteAfterRead: Boolean = false,
    val attachmentPath: String? = null
)

@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val eventId: String,
    val frame: String,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val awaitReceipt: Boolean = false
)

@Dao
interface HotspotDao {
    @Query("SELECT * FROM peers ORDER BY username COLLATE NOCASE")
    fun peers(): Flow<List<PeerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePeer(peer: PeerEntity)

    @Query("SELECT * FROM peers WHERE deviceId = :deviceId LIMIT 1")
    suspend fun findPeer(deviceId: String): PeerEntity?

    @Query("DELETE FROM peers WHERE host = :host AND deviceId != :deviceId")
    suspend fun removeDuplicateEndpoint(host: String, deviceId: String)

    @Query("SELECT * FROM messages WHERE peerId = :peerId AND deletedForEveryone = 0 ORDER BY createdAt")
    fun messages(peerId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMessage(message: MessageEntity)

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun findMessage(id: String): MessageEntity?

    @Query("SELECT attachmentPath FROM messages WHERE expiresAt IS NOT NULL AND expiresAt <= :now AND attachmentPath IS NOT NULL")
    suspend fun expiredAttachmentPaths(now: Long = System.currentTimeMillis()): List<String>

    @Query("DELETE FROM messages WHERE expiresAt IS NOT NULL AND expiresAt <= :now")
    suspend fun deleteExpired(now: Long = System.currentTimeMillis())

    @Query("SELECT attachmentPath FROM messages WHERE id IN (:ids) AND attachmentPath IS NOT NULL")
    suspend fun attachmentPathsForIds(ids: List<String>): List<String>

    @Query("DELETE FROM messages WHERE id IN (:ids)")
    suspend fun deleteForMe(ids: List<String>)

    @Query("UPDATE messages SET deletedForEveryone = 1, body = 'This message was deleted', attachmentPath = NULL WHERE id IN (:ids)")
    suspend fun markDeletedForEveryone(ids: List<String>)

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE messages SET reaction = :emoji WHERE id = :id")
    suspend fun setReaction(id: String, emoji: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(event: OutboxEntity)

    @Query("SELECT * FROM outbox ORDER BY createdAt ASC LIMIT 500")
    suspend fun pendingOutbox(): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun pendingOutboxCount(): Int

    @Query("DELETE FROM outbox WHERE eventId = :eventId")
    suspend fun removeOutbox(eventId: String)

    @Query("DELETE FROM outbox WHERE createdAt < :cutoff")
    suspend fun pruneOutbox(cutoff: Long)
}

@Database(
    entities = [PeerEntity::class, MessageEntity::class, OutboxEntity::class],
    version = 6,
    exportSchema = false
)
abstract class HotspotDatabase : RoomDatabase() {
    abstract fun dao(): HotspotDao
}

/** Explicit forward migrations preserve existing peers, chats and queued messages. */
object HotspotDatabaseMigrations {
    val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `outbox` (`eventId` TEXT NOT NULL, `frame` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`eventId`))"
            )
        }
    }

    val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `outbox` ADD COLUMN `awaitReceipt` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `peers` ADD COLUMN `avatarImagePath` TEXT DEFAULT NULL")
        }
    }

    val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_messages_peerId_createdAt` ON `messages` (`peerId`, `createdAt`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_messages_expiresAt` ON `messages` (`expiresAt`)"
            )
        }
    }
}
