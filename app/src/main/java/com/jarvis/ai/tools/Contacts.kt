package com.jarvis.ai.tools

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone

data class Contact(val name: String, val number: String)

/** Searches the phone's contacts. Nothing is copied, stored or sent anywhere. */
object Contacts {
    /** The saved name for an incoming number, or null. */
    fun nameFor(context: Context, number: String): String? = try {
        context.contentResolver.query(
            android.net.Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(number)),
            arrayOf(android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    fun find(context: Context, wanted: String): List<Contact> {
        val all = mutableListOf<Contact>()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            null, null, Phone.DISPLAY_NAME
        )?.use { rows ->
            while (rows.moveToNext()) {
                val name = rows.getString(0) ?: continue
                val number = rows.getString(1) ?: continue
                all.add(Contact(name, number))
            }
        }
        val target = wanted.lowercase().trim()
        // Best kind of match first: whole name, then a whole word, then part of the name.
        val matches = all.filter { it.name.lowercase() == target }
            .ifEmpty { all.filter { target in it.name.lowercase().split(" ") } }
            .ifEmpty { all.filter { target.length >= 3 && target in it.name.lowercase() } }
        // The same number is often saved twice (with and without +91).
        return matches.distinctBy { it.number.filter(Char::isDigit).takeLast(10) }.take(6)
    }
}
