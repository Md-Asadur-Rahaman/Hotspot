package com.example.hotspot.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.hotspotStore by preferencesDataStore(name = "hotspot_settings")

data class HotspotSettings(
    val username: String = "Guest",
    val avatar: String = "🙂",
    val avatarImagePath: String? = null,
    val darkTheme: Boolean = false,
    val autoDeleteSeconds: Int = 0,
    val lockEnabled: Boolean = false,
    val autoReconnect: Boolean = true,
    val notifications: Boolean = true,
    /** Last saved connection role: host, client, or manual. */
    val preferredRole: String = "client",
    /** Keep an unfinished chat draft when the app is closed or recreated. */
    val chatDraft: String = ""
)

class HotspotSettingsStore(private val context: Context) {
    private object Keys {
        val username = stringPreferencesKey("username")
        val avatar = stringPreferencesKey("avatar")
        val avatarImagePath = stringPreferencesKey("avatar_image_path")
        val dark = booleanPreferencesKey("dark_theme")
        val expiry = intPreferencesKey("auto_delete_seconds")
        val lock = booleanPreferencesKey("lock_enabled")
        val reconnect = booleanPreferencesKey("auto_reconnect")
        val notifications = booleanPreferencesKey("notifications")
        val role = stringPreferencesKey("preferred_role")
        val chatDraft = stringPreferencesKey("chat_draft")
    }

    val settings: Flow<HotspotSettings> = context.hotspotStore.data.map { prefs ->
        HotspotSettings(
            username = prefs[Keys.username] ?: "Guest",
            avatar = prefs[Keys.avatar] ?: "🙂",
            avatarImagePath = prefs[Keys.avatarImagePath],
            darkTheme = prefs[Keys.dark] ?: false,
            autoDeleteSeconds = prefs[Keys.expiry] ?: 0,
            lockEnabled = prefs[Keys.lock] ?: false,
            autoReconnect = prefs[Keys.reconnect] ?: true,
            notifications = prefs[Keys.notifications] ?: true,
            preferredRole = prefs[Keys.role] ?: "client",
            chatDraft = prefs[Keys.chatDraft] ?: ""
        )
    }

    suspend fun update(transform: (HotspotSettings) -> HotspotSettings) {
        context.hotspotStore.edit { prefs ->
            val old = HotspotSettings(
                username = prefs[Keys.username] ?: "Guest",
                avatar = prefs[Keys.avatar] ?: "🙂",
                avatarImagePath = prefs[Keys.avatarImagePath],
                darkTheme = prefs[Keys.dark] ?: false,
                autoDeleteSeconds = prefs[Keys.expiry] ?: 0,
                lockEnabled = prefs[Keys.lock] ?: false,
                autoReconnect = prefs[Keys.reconnect] ?: true,
                notifications = prefs[Keys.notifications] ?: true,
                preferredRole = prefs[Keys.role] ?: "client",
                chatDraft = prefs[Keys.chatDraft] ?: ""
            )
            val next = transform(old)

            prefs[Keys.username] = next.username.trim().take(32).ifBlank { "Guest" }
            prefs[Keys.avatar] = next.avatar.take(8)
            if (next.avatarImagePath.isNullOrBlank()) {
                prefs.remove(Keys.avatarImagePath)
            } else {
                prefs[Keys.avatarImagePath] = next.avatarImagePath.take(512)
            }
            prefs[Keys.dark] = next.darkTheme
            prefs[Keys.expiry] = next.autoDeleteSeconds.coerceIn(-1, 86_400)
            prefs[Keys.lock] = next.lockEnabled
            prefs[Keys.reconnect] = next.autoReconnect
            prefs[Keys.notifications] = next.notifications
            prefs[Keys.role] = next.preferredRole.take(16)
            prefs[Keys.chatDraft] = next.chatDraft.take(20_000)
        }
    }
}
