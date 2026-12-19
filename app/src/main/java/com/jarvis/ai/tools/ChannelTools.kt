package com.jarvis.ai.tools

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Html
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jarvis.ai.R
import com.jarvis.ai.data.SecureFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

data class Watched(val id: String, val name: String, val lastVideo: String, val mine: Boolean)
data class Video(val id: String, val title: String, val published: String, val views: Long)

/**
 * Watches YouTube channels (yours and other people's) through their public RSS feeds.
 * No sign-in and no key are needed. It sees only public uploads and public view counts.
 */
class ChannelTools(private val context: Context) {
    private val store = SecureFile(context, "channels.bin")

    fun list(): List<Watched> = try {
        val array = JSONArray(String(store.read() ?: "[]".toByteArray()))
        (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Watched(o.getString("id"), o.getString("name"), o.optString("last"), o.optBoolean("mine"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(items: List<Watched>) {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("last", it.lastVideo).put("mine", it.mine))
        }
        store.write(array.toString().toByteArray())
        if (items.isEmpty()) WorkManager.getInstance(context).cancelUniqueWork(WORK)
        else schedule(context)
    }

    /** Adds a channel from a @handle, a link or a name. Returns what happened. */
    fun watch(input: String, mine: Boolean): String {
        val id = resolve(input) ?: return "I could not find a YouTube channel for \"$input\". Try its @handle or link."
        val feed = feed(id) ?: return "I found the channel but could not read its videos right now."
        if (list().any { it.id == id }) return "Already watching ${feed.first}."
        save(list() + Watched(id, feed.first, feed.second.firstOrNull()?.id.orEmpty(), mine))
        return "Now watching ${feed.first}" + (if (mine) " as your channel" else "") +
            ". You get a notification when a new video appears. The latest video is \"${feed.second.firstOrNull()?.title ?: "none yet"}\"."
    }

    fun unwatch(input: String): String {
        val key = input.lowercase().trim().removePrefix("@")
        val items = list()
        val gone = items.filter { it.name.lowercase().contains(key) || it.id == input.trim() }
        if (gone.isEmpty()) return "I am not watching a channel called \"$input\"."
        save(items - gone.toSet())
        return "Stopped watching ${gone.joinToString { it.name }}."
    }

    /** A plain report of every watched channel's latest videos. Also refreshes the saved baseline. */
    fun report(): String {
        val items = list()
        if (items.isEmpty()) return "No channels are being watched yet."
        val updated = mutableListOf<Watched>()
        val lines = items.map { w ->
            val feed = feed(w.id)
            if (feed == null) {
                updated.add(w)
                "${w.name}: could not be checked right now."
            } else {
                val videos = feed.second
                updated.add(w.copy(lastVideo = videos.firstOrNull()?.id ?: w.lastVideo))
                val fresh = if (w.lastVideo.isNotEmpty() && videos.firstOrNull()?.id != w.lastVideo) " NEW since last check." else ""
                val top = videos.take(3).joinToString("; ") { "\"${it.title}\" (${it.published.take(10)}, ${it.views} views)" }
                "${if (w.mine) "Your channel " else ""}${w.name}:$fresh ${top.ifEmpty { "no videos" }}"
            }
        }
        save(updated)
        return lines.joinToString("\n")
    }

    /** Background check: a notification for each new video. */
    fun checkAndNotify() {
        val items = list()
        val updated = items.map { w ->
            val videos = feed(w.id)?.second ?: return@map w
            val newest = videos.firstOrNull() ?: return@map w
            if (w.lastVideo.isNotEmpty() && newest.id != w.lastVideo) {
                val fresh = videos.takeWhile { it.id != w.lastVideo }.take(3)
                fresh.forEach { notify(w, it) }
            }
            w.copy(lastVideo = newest.id)
        }
        if (updated != items) save(updated)
    }

    private fun notify(channel: Watched, video: Video) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("channels", "Channel updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, video.id.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${video.id}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            video.id.hashCode(),
            android.app.Notification.Builder(context, "channels")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("New video on ${channel.name}")
                .setContentText(video.title)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun get(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            connection.setRequestProperty("Accept-Language", "en")
            connection.setRequestProperty("Cookie", "CONSENT=YES+1")
            if (connection.responseCode == 200) connection.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private val idPattern = Regex("""UC[\w-]{22}""")

    private fun resolve(input: String): String? {
        val text = input.trim()
        idPattern.find(text)?.let { if (text.contains("/channel/") || text == it.value) return it.value }
        val handle = Regex("""@[\w.\-]+""").find(text)?.value
        val page = when {
            text.startsWith("http") -> text
            handle != null -> "https://www.youtube.com/$handle"
            !text.contains(" ") -> "https://www.youtube.com/@$text"
            else -> null
        }
        if (page != null) {
            val html = get(page)
            if (html != null) {
                val patterns = listOf(
                    Regex("""rel="canonical" href="https://www\.youtube\.com/channel/(UC[\w-]{22})"""),
                    Regex(""""externalId":"(UC[\w-]{22})""""),
                    Regex(""""channelId":"(UC[\w-]{22})"""")
                )
                patterns.forEach { p -> p.find(html)?.let { return it.groupValues[1] } }
            }
        }
        // Last try: search for the channel by name.
        val results = get("https://www.youtube.com/results?sp=EgIQAg%253D%253D&search_query=" + URLEncoder.encode(text.removePrefix("@"), "UTF-8"))
        return results?.let { Regex(""""channelId":"(UC[\w-]{22})"""").find(it)?.groupValues?.get(1) }
    }

    /** Channel name and its newest videos, or null if the feed cannot be read. */
    private fun feed(id: String): Pair<String, List<Video>>? {
        val xml = get("https://www.youtube.com/feeds/videos.xml?channel_id=$id") ?: return null
        fun clean(t: String) = Html.fromHtml(t, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        val name = Regex("<title>(.*?)</title>").find(xml)?.groupValues?.get(1)?.let(::clean) ?: return null
        val videos = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val body = m.groupValues[1]
            Video(
                Regex("<yt:videoId>(.*?)</yt:videoId>").find(body)?.groupValues?.get(1) ?: return@mapNotNull null,
                Regex("<title>(.*?)</title>").find(body)?.groupValues?.get(1)?.let(::clean).orEmpty(),
                Regex("<published>(.*?)</published>").find(body)?.groupValues?.get(1).orEmpty(),
                Regex("""<media:statistics views="(\d+)"""").find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            )
        }.toList()
        return name to videos
    }

    companion object {
        private const val WORK = "channel-watch"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ChannelWorker>(30, TimeUnit.MINUTES).build()
            )
        }
    }
}

class ChannelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ChannelTools(applicationContext).checkAndNotify()
        return Result.success()
    }
}
