package com.jarvis.ai.tools

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jarvis.ai.R
import com.jarvis.ai.data.Prefs
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** A notification every morning with weather, today's events and your to-dos. */
class BriefWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val hour = Prefs(context).briefHour
        if (hour < 0) return Result.success()
        val parts = mutableListOf<String>()
        val weather = try { LocationTools(context).weather("") } catch (e: Exception) { "" }
        if (weather.startsWith("Weather for")) {
            parts.add(weather)
            val rain = Regex("Today:.*?chance of rain (\\d+)%").find(weather)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (rain >= 50) parts.add("Rain is likely today ($rain%). Take an umbrella.")
        }
        val life = LifeTools(context)
        val events = try { life.events() } catch (e: Exception) { "" }
        if (events.isNotBlank() && !events.startsWith("I need") && !events.startsWith("No events")) parts.add("Calendar:\n$events")
        val todos = life.openTodos()
        if (todos.isNotBlank()) parts.add("To-do: $todos")
        if (parts.isEmpty()) parts.add("Good morning! Nothing on your list today.")
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("brief", "Morning brief", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            7001,
            android.app.Notification.Builder(context, "brief")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Good morning from JARVIS")
                .setContentText(parts.first().take(80))
                .setStyle(android.app.Notification.BigTextStyle().bigText(parts.joinToString("\n\n")))
                .setAutoCancel(true)
                .build()
        )
        schedule(context)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            val hour = Prefs(context).briefHour
            if (hour < 0) {
                work.cancelUniqueWork("brief")
                return
            }
            val next = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis() + 60_000) add(Calendar.DAY_OF_YEAR, 1)
            }
            work.enqueueUniqueWork(
                "brief", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<BriefWorker>()
                    .setInitialDelay(next.timeInMillis - System.currentTimeMillis(), TimeUnit.MILLISECONDS).build()
            )
        }
    }
}
