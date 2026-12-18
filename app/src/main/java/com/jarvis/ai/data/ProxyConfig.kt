package com.jarvis.ai.data

import android.content.Context
import org.json.JSONObject

/** Where the AI proxy lives and the app's access token. Saved encrypted. The Claude API key is NOT here. */
class ProxyConfig(context: Context) {
    data class Config(val url: String, val token: String, val smart: Boolean)

    private val store = SecureFile(context, "proxy.bin")

    fun load(): Config? {
        val bytes = store.read() ?: return null
        return try {
            val json = JSONObject(String(bytes))
            Config(json.getString("url"), json.getString("token"), json.optBoolean("smart"))
        } catch (e: Exception) {
            null
        }
    }

    /** An empty token keeps the saved one. Returns an error text, or null if saved. */
    fun save(url: String, token: String, smart: Boolean): String? {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://")) return "The address must start with https://"
        val cleanToken = token.trim().ifEmpty { load()?.token.orEmpty() }
        if (cleanToken.isEmpty()) return "Enter the access token."
        store.write(
            JSONObject().put("url", cleanUrl).put("token", cleanToken).put("smart", smart).toString().toByteArray()
        )
        return null
    }

    fun clear() = store.delete()
}
