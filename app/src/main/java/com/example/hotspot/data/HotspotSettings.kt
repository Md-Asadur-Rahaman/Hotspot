package com.example.hotspot.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * A corruption handler prevents a damaged preferences file from crashing the app
 * during startup. A normal settings update never clears existing preferences.
 */
private val Context.hotspotStore by preferencesDataStore(
    name = "hotspot_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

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

    private fun Preferences.toHotspotSettings(): HotspotSettings = HotspotSettings(
        username = this[Keys.username] ?: "Guest",
        avatar = this[Keys.avatar] ?: "🙂",
        avatarImagePath = this[Keys.avatarImagePath],
        darkTheme = this[Keys.dark] ?: false,
        autoDeleteSeconds = this[Keys.expiry] ?: 0,
        lockEnabled = this[Keys.lock] ?: false,
        autoReconnect = this[Keys.reconnect] ?: true,
        notifications = this[Keys.notifications] ?: true,
        preferredRole = this[Keys.role] ?: "client",
        chatDraft = this[Keys.chatDraft] ?: ""
    )

    /** Emits safe defaults if the preferences file is temporarily unreadable. */
    val settings: Flow<HotspotSettings> = context.hotspotStore.data
        .catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }
        .map { it.toHotspotSettings() }

    /** Atomic DataStore edit; callers handle storage exceptions without crashing the UI. */
    suspend fun update(transform: (HotspotSettings) -> HotspotSettings) {
        context.hotspotStore.edit { prefs ->
            val next = transform(prefs.toHotspotSettings())

            prefs[Keys.username] = next.username.trim().take(32).ifBlank { "Guest" }
            prefs[Keys.avatar] = next.avatar.take(8).ifBlank { "🙂" }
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
            prefs[Keys.role] = next.preferredRole.take(16).ifBlank { "client" }
            prefs[Keys.chatDraft] = next.chatDraft.take(20_000)
        }
    }
}
