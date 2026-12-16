package com.jarvis.ai.tools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.ai.R

/** Android calls this when a reminder's time arrives. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        val notification = Notification.Builder(context, "reminders")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("JARVIS reminder")
            .setContentText(intent.getStringExtra(MESSAGE) ?: "Reminder")
            .setAutoCancel(true)
            .build()
        manager.notify(System.currentTimeMillis().toInt(), notification)
    }

    companion object {
        const val MESSAGE = "message"
    }
}
