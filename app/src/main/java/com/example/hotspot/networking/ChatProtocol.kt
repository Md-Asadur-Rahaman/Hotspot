package com.example.hotspot.networking

import org.json.JSONObject

/** Typed application events carried inside the encrypted TCP channel. */
sealed class ChatEvent {
    data class Text(val id: String, val text: String, val replyTo: String? = null, val expiresAt: Long? = null, val deleteAfterRead: Boolean = false) : ChatEvent()
    data class Typing(val active: Boolean) : ChatEvent()
    data class Receipt(val messageId: String, val state: State) : ChatEvent() { enum class State { DELIVERED, SEEN } }
    data class Reaction(val messageId: String, val emoji: String) : ChatEvent()
    data class Delete(val messageIds: List<String>, val everyone: Boolean) : ChatEvent()
    data class Profile(val deviceId: String, val username: String, val avatar: String, val avatarImageBase64: String? = null) : ChatEvent()
    data class Attachment(val id: String, val name: String, val mimeType: String, val size: Long, val sha256: String) : ChatEvent()
    data class FileStart(val id: String, val name: String, val mimeType: String, val size: Long, val sha256: String) : ChatEvent()
    data class FileChunk(val id: String, val sequence: Int, val base64: String) : ChatEvent()
    data class FileEnd(val id: String) : ChatEvent()
}

object ChatProtocolCodec {
    fun decode(raw: String): ChatEvent? = runCatching {
        require(raw.length <= 1_400_000) { "Event too large" }
        val o = JSONObject(raw)
        when (o.getString("type")) {
            "text" -> ChatEvent.Text(o.getString("id").also { require(it.length in 8..64) }, o.getString("text").also { require(it.length in 1..100_000) }, o.optString("replyTo").takeIf { it.isNotBlank() && it != "null" && it.length <= 64 }, o.optLong("expiresAt").takeIf { it > 0 }, o.optBoolean("deleteAfterRead"))
            "typing" -> ChatEvent.Typing(o.optBoolean("active"))
            "receipt" -> ChatEvent.Receipt(o.getString("id"), ChatEvent.Receipt.State.valueOf(o.getString("state")))
            "reaction" -> ChatEvent.Reaction(o.getString("id").also { require(it.length in 8..64) }, o.getString("emoji").also { require(it.length in 1..16) })
            "delete" -> ChatEvent.Delete((0 until o.getJSONArray("ids").length()).also { require(it.count() in 1..100) }.map { o.getJSONArray("ids").getString(it).also { id -> require(id.length in 8..64) } }, o.optBoolean("everyone"))
            "profile" -> ChatEvent.Profile(
                o.getString("device").also { require(it.length in 1..128) },
                o.getString("username").also { require(it.length in 1..32) },
                o.optString("avatar", "🙂").take(8),
                o.optString("avatarImage", "").takeIf { it.isNotBlank() && it != "null" }?.also { require(it.length <= 80_000) }
            )
            "attachment" -> ChatEvent.Attachment(o.getString("id"), o.getString("name"), o.getString("mime"), o.getLong("size"), o.getString("sha256"))
            "file_start" -> ChatEvent.FileStart(o.getString("id"), o.getString("name"), o.getString("mime"), o.getLong("size"), o.getString("sha256"))
            "file_chunk" -> ChatEvent.FileChunk(o.getString("id").also { require(it.length in 8..64) }, o.getInt("seq").also { require(it in 0 until 10_000) }, o.getString("data").also { require(it.length in 1..420_000) })
            "file_end" -> ChatEvent.FileEnd(o.getString("id"))
            else -> null
        }
    }.getOrNull()

    fun encode(event: ChatEvent): String = when (event) {
        is ChatEvent.Text -> JSONObject().put("type", "text").put("id", event.id).put("text", event.text).put("replyTo", event.replyTo).put("expiresAt", event.expiresAt).put("deleteAfterRead", event.deleteAfterRead).toString()
        is ChatEvent.Typing -> JSONObject().put("type", "typing").put("active", event.active).toString()
        is ChatEvent.Receipt -> JSONObject().put("type", "receipt").put("id", event.messageId).put("state", event.state.name).toString()
        is ChatEvent.Reaction -> JSONObject().put("type", "reaction").put("id", event.messageId).put("emoji", event.emoji).toString()
        is ChatEvent.Delete -> JSONObject().put("type", "delete").put("ids", org.json.JSONArray(event.messageIds)).put("everyone", event.everyone).toString()
        is ChatEvent.Profile -> JSONObject().put("type", "profile").put("device", event.deviceId).put("username", event.username).put("avatar", event.avatar).put("avatarImage", event.avatarImageBase64).toString()
        is ChatEvent.Attachment -> JSONObject().put("type", "attachment").put("id", event.id).put("name", event.name).put("mime", event.mimeType).put("size", event.size).put("sha256", event.sha256).toString()
        is ChatEvent.FileStart -> JSONObject().put("type", "file_start").put("id", event.id).put("name", event.name).put("mime", event.mimeType).put("size", event.size).put("sha256", event.sha256).toString()
        is ChatEvent.FileChunk -> JSONObject().put("type", "file_chunk").put("id", event.id).put("seq", event.sequence).put("data", event.base64).toString()
        is ChatEvent.FileEnd -> JSONObject().put("type", "file_end").put("id", event.id).toString()
    }
}
