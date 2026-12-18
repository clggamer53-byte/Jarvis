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
                "${command.url} khol raha hoon."
            }
            is Command.Alarm -> setAlarm(command.hour, command.minute)
            Command.ShowAlarms -> {
                start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
                "Alarm list khol di. Time ke saath likho, jaise: subah 7:30 alarm lagao."
            }
            is Command.Reminder -> remind(command.minutes, command.message)
            Command.Battery -> battery()
            Command.Camera -> {
                start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                "Camera khol raha hoon."
            }
            is Command.Settings -> {
                start(Intent(action(command.page)))
                "Settings khol di. Change aapko khud karna hoga."
            }
            // These need confirmation or a file picker, so the screen handles them.
            is Command.Call, is Command.Dial, is Command.WhatsApp, is Command.Share ->
                error("Handled in JarvisApp")
            Command.Refused -> "Theek hai, maine kuch nahi kiya."
            Command.Unknown -> "Ye abhi samajh nahi aaya. Try karo: battery, camera kholo, " +
                "open youtube, wifi settings, 10 minute baad chai yaad dilana."
        }
    } catch (e: Exception) {
        "Ye kaam nahi ho paya. Is phone par iske liye app nahi mila."
    }

    private fun start(intent: Intent) = launch?.invoke(intent) ?: context.startActivity(intent)

    private fun openApp(name: String): String {
        val manager = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = manager.queryIntentActivities(launcher, 0).map {
            it.loadLabel(manager).toString() to it.activityInfo.packageName
        }
        fun simple(s: String) = s.lowercase().replace(" ", "")
        val wanted = simple(name)
        val exact = apps.filter { simple(it.first) == wanted }
        val matches = exact.ifEmpty { apps.filter { wanted.length >= 3 && wanted in simple(it.first) } }
            .distinctBy { it.second }
        if (matches.isEmpty()) return "\"$name\" naam ka app nahi mila."
        if (matches.size > 1) {
            return "Kaunsa app? " + matches.joinToString { it.first } + ". Poora naam likho."
        }
        val intent = manager.getLaunchIntentForPackage(matches[0].second)
            ?: return "${matches[0].first} khul nahi sakta."
        start(intent)
        return "${matches[0].first} khol raha hoon."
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
        return "Clock app ko $time (24-ghante wala time) ka alarm bheja. Clock mein ek baar check kar lo."
    }

    private fun remind(minutes: Int, message: String): String {
        val intent = Intent(context, ReminderReceiver::class.java)
            .putExtra(ReminderReceiver.MESSAGE, message)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + minutes * 60_000L, pending
        )
        return "Reminder set: $minutes minute baad \"$message\". Thoda late ho sakta hai, " +
            "aur phone restart hua to mit jayega."
    }

    private fun battery(): String {
        val manager = context.getSystemService(BatteryManager::class.java)
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = if (manager.isCharging) "charging ho rahi hai" else "charging nahi ho rahi"
        return "Battery $level% hai, $charging."
    }

    private fun action(page: Page) = when (page) {
        Page.MAIN -> Settings.ACTION_SETTINGS
        Page.WIFI -> Settings.ACTION_WIFI_SETTINGS
        Page.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        Page.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
        Page.SOUND -> Settings.ACTION_SOUND_SETTINGS
        Page.BATTERY -> Intent.ACTION_POWER_USAGE_SUMMARY
    }
}
