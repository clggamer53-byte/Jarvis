package com.jarvis.ai.data

import android.content.Context
import org.json.JSONArray

/** Facts you asked JARVIS to remember. Saved encrypted, and you can view and delete them. */
class MemoryStore(context: Context) {
    private val store = SecureFile(context, "memory.bin")

    fun all(): List<String> {
        val bytes = store.read() ?: return emptyList()
        return try {
            val array = JSONArray(String(bytes))
            List(array.length()) { array.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(items: List<String>) {
        if (items.isEmpty()) store.delete()
        else store.write(JSONArray(items).toString().toByteArray())
    }

    fun add(fact: String) {
        val clean = fact.trim().take(300)
        if (clean.isEmpty()) return
        val items = all().filter { !it.equals(clean, ignoreCase = true) }
        save((items + clean).takeLast(50))
    }

    fun remove(index: Int) {
        val items = all().toMutableList()
        if (index in items.indices) items.removeAt(index)
        save(items)
    }

    fun clear() = store.delete()
}
