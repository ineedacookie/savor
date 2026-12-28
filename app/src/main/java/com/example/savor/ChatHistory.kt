package com.example.savor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local, text-only chat transcript storage. Image bytes are deliberately never persisted. */
class ChatHistory(context: Context) {
    private val prefs = context.getSharedPreferences("savor_chat", Context.MODE_PRIVATE)

    fun load(): List<ChatMessage> {
        val entries = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrNull() ?: return emptyList()
        return (0 until entries.length()).mapNotNull { index ->
            val item = entries.optJSONObject(index) ?: return@mapNotNull null
            val role = item.optString("role")
            val text = item.optString("text")
            if (role !in setOf("user", "model") || text.isBlank()) null
            else {
                val hasPhoto = item.optBoolean("photoAttached")
                val savedAttachments = item.optJSONArray("attachments").toStrings()
                val badges = if (savedAttachments.isEmpty() && hasPhoto) listOf("Photo(s)") else savedAttachments
                ChatMessage(role, text.take(MAX_MESSAGE_CHARS), photoAttached = hasPhoto, attachments = badges)
            }
        }.takeLast(MAX_MESSAGES)
    }

    fun save(messages: List<ChatMessage>) {
        val json = JSONArray(messages.takeLast(MAX_MESSAGES).map { message ->
            JSONObject().put("role", message.role).put("text", message.text.take(MAX_MESSAGE_CHARS))
                .put("photoAttached", message.photoAttached)
                .put("attachments", JSONArray(message.attachments))
        })
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    companion object {
        private const val KEY = "messages"
        const val MAX_MESSAGES = 40
        private const val MAX_MESSAGE_CHARS = 4000
    }
}
