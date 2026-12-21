package com.jarvis.ai.tools

import android.app.Notification
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lets JARVIS read out your recent notifications when you ask. They are kept in memory only
 * (never written to storage) and are gone when the service stops or the phone restarts.
 */
class JarvisNotifications : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (e: Exception) {
            sbn.packageName
        }
        synchronized(recent) {
            recent.addFirst(Item(app, title, text.take(300), sbn.postTime))
            while (recent.size > 40) recent.removeLast()
        }
    }

    data class Item(val app: String, val title: String, val text: String, val time: Long)

    companion object {
        private val recent = java.util.ArrayDeque<Item>()

        fun enabled(context: Context): Boolean =
            (Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: "").contains(context.packageName)

        /** Newest first, optionally only for an app whose name contains [app]. */
        fun report(context: Context, app: String): String {
            if (!enabled(context)) return "Notification access is off. Turn it on in the JARVIS Settings tab first."
            val format = SimpleDateFormat("h:mm a", Locale.getDefault())
            val items = synchronized(recent) { recent.toList() }
                .filter { app.isBlank() || it.app.lowercase().contains(app.lowercase()) }.take(10)
            if (items.isEmpty()) return "No recent notifications" + (if (app.isNotBlank()) " from $app" else "") +
                ". (I only see ones that arrived after notification access was turned on.)"
            return items.joinToString("\n") { "[${format.format(Date(it.time))}] ${it.app}: ${it.title} - ${it.text}" }
        }
    }
}
