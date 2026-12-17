package com.gojo.app.data

import android.content.Context
import com.gojo.app.domain.ChatMessage
import com.gojo.app.domain.Conversation
import com.gojo.app.domain.Role
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saves conversations as a small JSON file in app-private storage, plus the last chosen model. */
class ChatRepository(context: Context) {

    private val file = File(context.filesDir, "conversations.json")
    private val prefs = context.getSharedPreferences("gojo_prefs", Context.MODE_PRIVATE)

    var selectedModel: String?
        get() = prefs.getString("model", null)
        set(value) {
            prefs.edit().putString("model", value).apply()
        }

    @Synchronized
    fun load(): List<Conversation> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val c = arr.getJSONObject(i)
                val msgs = c.getJSONArray("messages")
                Conversation(
                    id = c.getString("id"),
                    title = c.optString("title", "New chat"),
                    messages = (0 until msgs.length()).map { j ->
                        val m = msgs.getJSONObject(j)
                        ChatMessage(
                            id = m.getString("id"),
                            role = if (m.getString("role") == Role.USER.name) Role.USER else Role.ASSISTANT,
                            text = m.optString("text", ""),
                        )
                    },
                )
            }
        } catch (e: Exception) {
            // Keep the unreadable file instead of silently overwriting it.
            file.renameTo(File(file.parentFile, "conversations.corrupt.json"))
            emptyList()
        }
    }

    @Synchronized
    fun save(conversations: List<Conversation>) {
        val arr = JSONArray()
        conversations.forEach { c ->
            val msgs = JSONArray()
            c.messages.forEach { m ->
                msgs.put(
                    JSONObject().put("id", m.id).put("role", m.role.name).put("text", m.text)
                )
            }
            arr.put(JSONObject().put("id", c.id).put("title", c.title).put("messages", msgs))
        }
        val tmp = File(file.parentFile, "conversations.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
