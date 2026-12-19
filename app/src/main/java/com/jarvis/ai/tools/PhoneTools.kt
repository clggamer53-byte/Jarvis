package com.jarvis.ai.tools

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.jarvis.ai.brain.Command
import com.jarvis.ai.brain.Page
import java.util.Locale

/** Runs a command using official Android features, and says what really happened. */
class PhoneTools(
    private val context: Context,
    /** Where screens are opened. The wake word service replaces this, because Android blocks it in the background. */
    private val launch: ((Intent) -> Unit)? = null
) {

    fun run(command: Command): String = try {
        when (command) {
            is Command.OpenApp -> openApp(command.name)
            is Command.Website -> {
                start(Intent(Intent.ACTION_VIEW, Uri.parse(command.url)))
                "Opening ${command.url}."
            }
            is Command.Alarm -> setAlarm(command.hour, command.minute)
            Command.ShowAlarms -> {
                start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
                "Opened the alarm list. To set one, include a time, like: alarm at 7:30 am."
            }
            is Command.Reminder -> remind(command.minutes, command.message)
            Command.Battery -> battery()
            Command.Camera -> {
                start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                "Opening the camera."
            }
            is Command.Settings -> {
                start(Intent(action(command.page)))
                "Opened the settings page. You need to make the change yourself."
            }
            is Command.Spotify -> playSong(command.query)
            is Command.OpenIntent -> {
                start(command.intent)
                command.result
            }
            // These need confirmation or a file picker, so the screen handles them.
            is Command.Call, is Command.Dial, is Command.WhatsApp, is Command.Share, is Command.YouTube ->
                error("Handled in JarvisApp")
            Command.Refused -> "OK, I did nothing."
            Command.Unknown -> "I did not understand that. Try: battery, open camera, open youtube, wifi settings, remind me in 10 minutes. " +
                "Connect Claude in the Apps tab for full conversations."
        }
    } catch (e: Exception) {
        "That could not be done. No app on this phone can handle it."
    }

    private fun playSong(query: String): String {
        val manager = context.packageManager
        val launcher = manager.getLaunchIntentForPackage("com.spotify.music")
            ?: return "Spotify is not installed on this phone. Install it from the Play Store, then ask again."
        if (query.isBlank()) {
            start(launcher)
            return "Opening Spotify. Say the song name to play it."
        }
        start(
            Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .setPackage("com.spotify.music")
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .putExtra(android.app.SearchManager.QUERY, query)
        )
        return "Asking Spotify to play \"$query\". If Spotify only shows search results, tap the song, because the free Spotify plan limits what other apps can start."
    }

    private fun start(intent: Intent) = launch?.invoke(intent) ?: context.startActivity(intent)

    private fun openApp(name: String): String {
        val manager = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = manager.queryIntentActivities(launcher, 0).map {
            it.loadLabel(manager).toString() to it.activityInfo.packageName
        }
        fun simple(s: String) = s.lowercase().replace(" ", "")
        val aliases = mapOf("insta" to "instagram", "yt" to "youtube", "fb" to "facebook", "gpay" to "googlepay",
            "ig" to "instagram", "snap" to "snapchat", "wa" to "whatsapp")
        val wanted = simple(name).let { aliases[it] ?: it }
        val exact = apps.filter { simple(it.first) == wanted }
        val matches = exact.ifEmpty { apps.filter { wanted.length >= 3 && wanted in simple(it.first) } }
            .distinctBy { it.second }
        if (matches.isEmpty()) return "I could not find an app named \"$name\"."
        if (matches.size > 1) {
            return "Which app? " + matches.joinToString { it.first } + ". Please say the full name."
        }
        val intent = manager.getLaunchIntentForPackage(matches[0].second)
            ?: return "${matches[0].first} cannot be opened."
        start(intent)
        return "Opening ${matches[0].first}."
    }

    private fun setAlarm(hour: Int, minute: Int): String {
        start(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        val time = String.format(Locale.US, "%02d:%02d", hour, minute)
        return "Sent an alarm for $time (24-hour time) to the Clock app. Please check it in Clock."
    }

    private fun remind(minutes: Int, message: String): String {
        val intent = Intent(context, ReminderReceiver::class.java)
            .putExtra(ReminderReceiver.MESSAGE, message)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + minutes * 60_000L, pending
        )
        return "Reminder set for $minutes minutes from now: \"$message\". It may arrive a little late, and it is lost if the phone restarts."
    }

    private fun battery(): String {
        val manager = context.getSystemService(BatteryManager::class.java)
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = if (manager.isCharging) "charging" else "not charging"
        return "Battery is at $level%, $charging."
    }

    private fun action(page: Page) = when (page) {
        Page.MAIN -> Settings.ACTION_SETTINGS
        Page.WIFI -> Settings.ACTION_WIFI_SETTINGS
        Page.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        Page.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
        Page.SOUND -> Settings.ACTION_SOUND_SETTINGS
        Page.BATTERY -> Intent.ACTION_POWER_USAGE_SUMMARY
        Page.STORAGE -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
        Page.APPS -> Settings.ACTION_APPLICATION_SETTINGS
        Page.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        Page.DATA -> Settings.ACTION_DATA_USAGE_SETTINGS
        Page.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
        Page.ACCESSIBILITY -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        Page.SECURITY -> Settings.ACTION_SECURITY_SETTINGS
        Page.LANGUAGE -> Settings.ACTION_LOCALE_SETTINGS
        Page.DATE -> Settings.ACTION_DATE_SETTINGS
        Page.NFC -> Settings.ACTION_NFC_SETTINGS
        Page.BATTERY_SAVER -> Settings.ACTION_BATTERY_SAVER_SETTINGS
    }
}
