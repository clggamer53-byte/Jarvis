package com.jarvis.ai.tools

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.telephony.SmsManager
import com.jarvis.ai.data.SecureFile
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/** Notes, to-dos, saved places, calendar, SMS, email and timers. Notes and places stay encrypted on the phone. */
class LifeTools(private val context: Context) {
    private val notes = SecureFile(context, "notes.bin")
    private val places = SecureFile(context, "places.bin")

    private fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // ---- Notes and to-dos
    private fun loadNotes(): JSONArray = try { JSONArray(String(notes.read() ?: "[]".toByteArray())) } catch (e: Exception) { JSONArray() }

    fun addNote(text: String, todo: Boolean): String {
        if (text.isBlank()) return "Error: nothing to note."
        val all = loadNotes()
        all.put(JSONObject().put("t", text.trim()).put("todo", todo).put("done", false))
        notes.write(all.toString().toByteArray())
        return if (todo) "Added to your to-do list: ${text.trim()}." else "Noted: ${text.trim()}."
    }

    fun listNotes(): String {
        val all = loadNotes()
        if (all.length() == 0) return "Nothing saved yet."
        return (0 until all.length()).joinToString("\n") { i ->
            val o = all.getJSONObject(i)
            val mark = if (o.getBoolean("todo")) (if (o.getBoolean("done")) "[done] " else "[to-do] ") else "[note] "
            "${i + 1}. $mark${o.getString("t")}"
        }
    }

    /** Marks done or deletes the first item that contains [match]. */
    fun changeNote(match: String, delete: Boolean): String {
        val all = loadNotes()
        val key = match.lowercase().trim()
        val index = (0 until all.length()).firstOrNull { all.getJSONObject(it).getString("t").lowercase().contains(key) || key == "${it + 1}" }
            ?: return "I could not find a note or to-do with \"$match\"."
        val text = all.getJSONObject(index).getString("t")
        if (delete) all.remove(index) else all.getJSONObject(index).put("done", true)
        notes.write(all.toString().toByteArray())
        return if (delete) "Deleted: $text." else "Marked done: $text."
    }

    fun openTodos(): String = (0 until loadNotes().length()).map { loadNotes().getJSONObject(it) }
        .filter { it.getBoolean("todo") && !it.getBoolean("done") }.joinToString("; ") { it.getString("t") }

    // ---- Saved places (like where the car is parked)
    fun savePlace(name: String): String {
        if (name.isBlank()) return "Error: give the place a name."
        val (loc, why) = LocationTools(context).position()
        if (loc == null) return why
        val map = try { JSONObject(String(places.read() ?: "{}".toByteArray())) } catch (e: Exception) { JSONObject() }
        map.put(name.lowercase().trim(), JSONObject().put("lat", loc.latitude).put("lon", loc.longitude))
        places.write(map.toString().toByteArray())
        return "Saved this spot as \"$name\"."
    }

    fun findPlace(name: String): String {
        val map = try { JSONObject(String(places.read() ?: "{}".toByteArray())) } catch (e: Exception) { return "No saved places." }
        val key = map.keys().asSequence().firstOrNull { it.contains(name.lowercase().trim()) || name.lowercase().contains(it) }
            ?: return "I have no saved place called \"$name\". Saved: ${map.keys().asSequence().joinToString().ifEmpty { "none" }}."
        val o = map.getJSONObject(key)
        return "\"$key\" is at ${o.getDouble("lat")},${o.getDouble("lon")}. To walk there, use navigate with destination ${o.getDouble("lat")},${o.getDouble("lon")} and mode walk."
    }

    // ---- Expenses
    private val expenses = SecureFile(context, "expenses.bin")

    private fun loadExpenses(): JSONArray = try { JSONArray(String(expenses.read() ?: "[]".toByteArray())) } catch (e: Exception) { JSONArray() }

    fun addExpense(amount: Double, category: String, note: String): String {
        if (amount <= 0) return "Error: the amount must be above zero."
        val all = loadExpenses()
        all.put(JSONObject().put("a", amount).put("c", category.lowercase().ifBlank { "other" }).put("n", note).put("t", System.currentTimeMillis()))
        expenses.write(all.toString().toByteArray())
        return "Saved: $amount rupees on ${category.ifBlank { "other" }}."
    }

    /** Totals by category for today, this week or this month. */
    fun expenseReport(period: String): String {
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        when (period.lowercase()) {
            "week" -> cal.add(Calendar.DAY_OF_YEAR, -6)
            "month" -> cal.set(Calendar.DAY_OF_MONTH, 1)
        }
        val from = cal.timeInMillis
        val all = loadExpenses()
        val totals = linkedMapOf<String, Double>()
        for (i in 0 until all.length()) {
            val o = all.getJSONObject(i)
            if (o.getLong("t") >= from) totals[o.getString("c")] = (totals[o.getString("c")] ?: 0.0) + o.getDouble("a")
        }
        if (totals.isEmpty()) return "No expenses saved for this period."
        return "Total ${"%.0f".format(totals.values.sum())} rupees. " + totals.entries.sortedByDescending { it.value }
            .joinToString(", ") { "${it.key} ${"%.0f".format(it.value)}" }
    }

    // ---- Calendar
    fun addEvent(title: String, start: String, minutes: Int, where: String, yearly: Boolean = false): String {
        if (!has(Manifest.permission.WRITE_CALENDAR)) return "I need Calendar permission. Open JARVIS, turn on hands-free once and allow Calendar."
        val begin = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(start)?.time ?: return "Error: bad time."
        } catch (e: Exception) {
            return "Error: the time must look like 2026-12-21 17:00."
        }
        val resolver = context.contentResolver
        var calendarId: Long? = null
        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.VISIBLE} = 1",
            arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${CalendarContract.Calendars.IS_PRIMARY} DESC"
        )?.use { if (it.moveToFirst()) calendarId = it.getLong(0) }
        val id = calendarId ?: return "No calendar that I can write to was found on this phone."
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, id)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, begin)
            if (yearly) {
                put(CalendarContract.Events.RRULE, "FREQ=YEARLY")
                put(CalendarContract.Events.DURATION, "PT1H")
            } else {
                put(CalendarContract.Events.DTEND, begin + minutes.coerceAtLeast(5) * 60_000L)
            }
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            if (where.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, where)
            put(CalendarContract.Events.HAS_ALARM, 1)
        }
        val uri = resolver.insert(CalendarContract.Events.CONTENT_URI, values) ?: return "The event could not be saved."
        try {
            resolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, uri.lastPathSegment?.toLong() ?: return@apply)
                put(CalendarContract.Reminders.MINUTES, 10)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            })
        } catch (e: Exception) { /* the event is saved even if the reminder is not */ }
        return "Added \"$title\" to your calendar at $start, with a reminder 10 minutes before."
    }

    /** Events from now to the end of tomorrow. */
    fun events(): String {
        if (!has(Manifest.permission.READ_CALENDAR)) return "I need Calendar permission. Open JARVIS, turn on hands-free once and allow Calendar."
        val from = System.currentTimeMillis()
        val to = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59)
        }.timeInMillis
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(from.toString()).appendPath(to.toString()).build()
        val format = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())
        val lines = mutableListOf<String>()
        context.contentResolver.query(
            uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { while (it.moveToNext() && lines.size < 15) lines.add("${format.format(Date(it.getLong(1)))}: ${it.getString(0)}") }
        return if (lines.isEmpty()) "No events today or tomorrow." else lines.joinToString("\n")
    }

    // ---- SMS, email, timer
    fun sendSms(contact: Contact, message: String): String {
        if (!has(Manifest.permission.SEND_SMS)) return "I need SMS permission. Open JARVIS, turn on hands-free once and allow SMS."
        return try {
            val sms = context.getSystemService(SmsManager::class.java)
            sms.sendMultipartTextMessage(contact.number, null, sms.divideMessage(message), null, null)
            "SMS handed to the network for ${contact.name}. I cannot see delivery, and your plan may charge for it."
        } catch (e: Exception) {
            "The SMS could not be sent."
        }
    }

    fun emailIntent(to: String, subject: String, body: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }

    fun timerIntent(seconds: Int, label: String): Intent =
        Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86_400))
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
}
