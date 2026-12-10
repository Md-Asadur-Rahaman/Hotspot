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
data class HotspotSettings(val username: String = "Guest", val avatar: String = "🙂", val avatarImagePath: String? = null, val darkTheme: Boolean = false, val autoDeleteSeconds: Int = 0, val lockEnabled: Boolean = false, val autoReconnect: Boolean = true, val notifications: Boolean = true, val preferredRole: String = "client")

class HotspotSettingsStore(private val context: Context) {
    private object Keys {
        val username = stringPreferencesKey("username"); val avatar = stringPreferencesKey("avatar"); val avatarImagePath = stringPreferencesKey("avatar_image_path"); val dark = booleanPreferencesKey("dark_theme")
        val expiry = intPreferencesKey("auto_delete_seconds"); val lock = booleanPreferencesKey("lock_enabled"); val reconnect = booleanPreferencesKey("auto_reconnect")
        val notifications = booleanPreferencesKey("notifications"); val role = stringPreferencesKey("preferred_role")
    }
    val settings: Flow<HotspotSettings> = context.hotspotStore.data.map { p -> HotspotSettings(p[Keys.username] ?: "Guest", p[Keys.avatar] ?: "🙂", p[Keys.avatarImagePath], p[Keys.dark] ?: false, p[Keys.expiry] ?: 0, p[Keys.lock] ?: false, p[Keys.reconnect] ?: true, p[Keys.notifications] ?: true, p[Keys.role] ?: "client") }
    suspend fun update(transform: (HotspotSettings) -> HotspotSettings) {
        context.hotspotStore.edit { p ->
            val old = HotspotSettings(p[Keys.username] ?: "Guest", p[Keys.avatar] ?: "🙂", p[Keys.avatarImagePath], p[Keys.dark] ?: false, p[Keys.expiry] ?: 0, p[Keys.lock] ?: false, p[Keys.reconnect] ?: true, p[Keys.notifications] ?: true, p[Keys.role] ?: "client")
            val n = transform(old); p[Keys.username] = n.username.take(32); p[Keys.avatar] = n.avatar.take(8); if (n.avatarImagePath == null) p.remove(Keys.avatarImagePath) else p[Keys.avatarImagePath] = n.avatarImagePath.take(512); p[Keys.dark] = n.darkTheme; p[Keys.expiry] = n.autoDeleteSeconds.coerceIn(-1, 86_400); p[Keys.lock] = n.lockEnabled; p[Keys.reconnect] = n.autoReconnect; p[Keys.notifications] = n.notifications; p[Keys.role] = n.preferredRole
        }
    }
}
