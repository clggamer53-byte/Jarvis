package com.jarvis.ai.tools

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager

/** Phone health, volume, torch and call control. Uses official Android features only. */
class DeviceTools(private val context: Context) {

    private fun has(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** A plain-text health report that the AI reads to find problems. */
    fun status(): String {
        val lines = mutableListOf<String>()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (battery != null) {
            val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
            val health = when (battery.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "good"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEATING"
                BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over voltage"
                else -> "unknown"
            }
            val charging = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0).let {
                it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL
            }
            lines.add("Battery: $level%, ${if (charging) "charging" else "not charging"}, ${"%.1f".format(temp)} C, health $health")
        }
        val power = context.getSystemService(PowerManager::class.java)
        lines.add("Battery saver: ${if (power.isPowerSaveMode) "ON" else "off"}")

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / 1e9
        val totalGb = stat.totalBytes / 1e9
        lines.add("Storage: ${"%.1f".format(freeGb)} GB free of ${"%.0f".format(totalGb)} GB" + if (freeGb < 2) " (LOW)" else "")

        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        lines.add("RAM: ${info.availMem / 1_000_000} MB free of ${info.totalMem / 1_000_000} MB" + if (info.lowMemory) " (LOW)" else "")

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        lines.add(
            "Internet: " + when {
                caps == null -> "NOT connected"
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "connected but no working internet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi, working"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data, working"
                else -> "working"
            }
        )
        lines.add("Data saver: " + if (cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED) "off" else "ON")
        lines.add("Airplane mode: " + if (Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) "ON" else "off")
        lines.add("Location: " + if (context.getSystemService(LocationManager::class.java).isLocationEnabled) "on" else "off")

        val audio = context.getSystemService(AudioManager::class.java)
        fun vol(stream: Int) = audio.getStreamVolume(stream) * 100 / maxOf(1, audio.getStreamMaxVolume(stream))
        val ringer = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "SILENT"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate only"
            else -> "normal"
        }
        lines.add("Sound: ringer $ringer, ring ${vol(AudioManager.STREAM_RING)}%, media ${vol(AudioManager.STREAM_MUSIC)}%, alarm ${vol(AudioManager.STREAM_ALARM)}%")
        val dnd = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
        lines.add("Do Not Disturb: " + if (dnd == NotificationManager.INTERRUPTION_FILTER_ALL) "off" else "ON")
        val brightness = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        if (brightness >= 0) lines.add("Brightness: ${brightness * 100 / 255}%")

        lines.add("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, on for ${SystemClock.elapsedRealtime() / 3_600_000} hours since restart")
        return lines.joinToString("\n")
    }

    fun setVolume(kind: String, percent: Int): String {
        val stream = when (kind.lowercase()) {
            "ring", "ringtone" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val audio = context.getSystemService(AudioManager::class.java)
        val target = (audio.getStreamMaxVolume(stream) * percent.coerceIn(0, 100) / 100.0).toInt()
        return try {
            audio.setStreamVolume(stream, target, 0)
            "Volume set to ${percent.coerceIn(0, 100)}%."
        } catch (e: SecurityException) {
            "Android would not let me change that volume. Do Not Disturb may be on."
        }
    }

    fun flashlight(on: Boolean): String = try {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "This phone has no flashlight."
        manager.setTorchMode(id, on)
        if (on) "Flashlight is on." else "Flashlight is off."
    } catch (e: Exception) {
        "The flashlight could not be changed."
    }

    private val emergency = setOf("100", "101", "102", "108", "112", "911", "999")

    /** Starts a call with no screen tap. The AI only calls this after the user said yes. */
    fun placeCall(contact: Contact): String {
        val digits = contact.number.filter { it.isDigit() || it == '+' }
        if (digits in emergency) return "I do not place emergency calls. Please dial $digits yourself."
        if (!has(Manifest.permission.CALL_PHONE)) return "I need the Phone permission. Open JARVIS, turn on hands-free once and allow Phone."
        return try {
            context.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", contact.number, null), Bundle())
            "Calling ${contact.name}."
        } catch (e: Exception) {
            "The call could not be started."
        }
    }

    fun answerCall(): String {
        if (!has(Manifest.permission.ANSWER_PHONE_CALLS)) return "I need the permission to answer calls. Open JARVIS and allow it."
        return try {
            context.getSystemService(TelecomManager::class.java).acceptRingingCall()
            "Answered."
        } catch (e: Exception) {
            "There is no ringing call to answer."
        }
    }

    fun endCall(): String {
        if (!has(Manifest.permission.ANSWER_PHONE_CALLS)) return "I need the permission to end calls. Open JARVIS and allow it."
        return try {
            @Suppress("DEPRECATION")
            if (context.getSystemService(TelecomManager::class.java).endCall()) "Call ended." else "There is no call to end."
        } catch (e: Exception) {
            "The call could not be ended."
        }
    }

    /** Hold, add call, merge, speaker or mute, by pressing the button on the call screen. Not guaranteed on every phone. */
    fun callScreen(action: String): String {
        val labels = when (action.lowercase()) {
            "hold" -> listOf("Hold", "Put on hold")
            "add_call", "add" -> listOf("Add call", "Add a call")
            "merge" -> listOf("Merge", "Merge calls")
            "speaker" -> listOf("Speaker")
            "mute" -> listOf("Mute")
            else -> return "I can do: hold, add_call, merge, speaker or mute."
        }
        if (JarvisAccess.instance == null) {
            return "The JARVIS accessibility helper is off. Turn it on in the Settings tab, then try again."
        }
        return if (JarvisAccess.pressOnScreen(labels)) "Pressed ${action.replace('_', ' ')} on the call screen."
        else "I could not find a ${action.replace('_', ' ')} button on the screen. Android does not let apps do this in any other way."
    }
}
