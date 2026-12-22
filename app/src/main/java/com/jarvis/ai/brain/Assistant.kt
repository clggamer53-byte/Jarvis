package com.jarvis.ai.brain

import android.content.Context
import com.jarvis.ai.data.GeminiConfig
import com.jarvis.ai.tools.ChannelTools
import com.jarvis.ai.tools.CommsTools
import com.jarvis.ai.tools.Contact
import com.jarvis.ai.tools.Contacts
import com.jarvis.ai.tools.DeviceTools
import com.jarvis.ai.tools.JarvisAccess
import com.jarvis.ai.tools.LocationTools
import com.jarvis.ai.tools.LifeTools
import com.jarvis.ai.tools.JarvisNotifications
import com.jarvis.ai.data.Prefs
import android.content.Intent
import android.net.Uri
import com.jarvis.ai.data.MemoryStore
import com.jarvis.ai.data.ProxyConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Recent conversation, shared by the app and the hands-free service. Kept in memory only. */
object Conversation {
    val turns = mutableListOf<Pair<String, String>>()
    fun clear() = turns.clear()
}

private val SEARCH_MODELS = listOf("gemini-2.5-flash", "gemini-3.5-flash", "gemini-2.5-flash-lite", "gemini-3.5-flash-lite")

private val GEMINI_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-2.5-flash-lite", "gemini-3.5-flash", "gemini-2.5-flash")

private class ApiProblem(message: String) : IOException(message)

/**
 * Talks to Claude through your own proxy and lets it use phone tools.
 * Without a proxy it falls back to the simple offline commands.
 */
class Assistant(private val context: Context) {
    private val config = ProxyConfig(context)
    private val gemini = GeminiConfig(context)
    private val memory = MemoryStore(context)

    fun configured() = config.load() != null || gemini.key() != null

    /** [executor] performs a phone action and returns what really happened. It runs on the main thread. */
    suspend fun respond(text: String, executor: (Command) -> String): String {
        val settings = config.load()
        val geminiKey = gemini.key()
        if (settings == null && geminiKey == null) return withContext(Dispatchers.Main) { executor(CommandParser.parse(text)) }
        return try {
            if (settings != null) think(settings, text, executor) else thinkGemini(geminiKey!!, text, executor)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val reason = if (e is ApiProblem) e.message else if (e is IOException) "no connection" else "unexpected reply"
            val basic = withContext(Dispatchers.Main) { executor(CommandParser.parse(text)) }
            "I could not reach my AI brain ($reason). $basic"
        }
    }

    private suspend fun think(settings: ProxyConfig.Config, text: String, executor: (Command) -> String): String {
        val messages = JSONArray()
        Conversation.turns.takeLast(12).forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        messages.put(JSONObject().put("role", "user").put("content", withHints(text)))

        var answer = ""
        repeat(5) {
            val reply = withContext(Dispatchers.IO) { post(settings, request(settings, messages)) }
            val content = reply.optJSONArray("content") ?: JSONArray()
            val texts = StringBuilder()
            val results = JSONArray()
            for (i in 0 until content.length()) {
                val block = content.getJSONObject(i)
                when (block.optString("type")) {
                    "text" -> texts.append(block.optString("text"))
                    "tool_use" -> results.put(
                        JSONObject().put("type", "tool_result").put("tool_use_id", block.getString("id"))
                            .put("content", runTool(block.getString("name"), block.optJSONObject("input") ?: JSONObject(), executor))
                    )
                }
            }
            answer = texts.toString().trim()
            if (reply.optString("stop_reason") != "tool_use" || results.length() == 0) return finish(text, answer)
            messages.put(JSONObject().put("role", "assistant").put("content", content))
            messages.put(JSONObject().put("role", "user").put("content", results))
        }
        return finish(text, answer)
    }

    private var geminiModel = 0

    /** Live web search. Tries Google Search through Gemini, then a plain web search as backup. */
    private fun searchWeb(query: String): String {
        if (query.isBlank()) return "Error: empty search."
        val key = gemini.key()
        var why = "no Gemini key"
        if (key != null) {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                    "Answer using Google Search. Give the key facts, with exact numbers, dates and names, in at most 120 words. Plain text only. Today is ${Date()}."))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", query)))))
                .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                .put("generationConfig", JSONObject().put("maxOutputTokens", 700))
            try {
                val parts = postGemini(key, body, SEARCH_MODELS).optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                val out = StringBuilder()
                for (i in 0 until parts.length()) out.append(parts.getJSONObject(i).optString("text"))
                val text = out.toString().trim()
                if (text.isNotEmpty()) return text
                why = "Google Search returned nothing"
            } catch (e: Exception) {
                why = e.message ?: "Google Search failed"
            }
        }
        return try {
            val found = duckSearch(query)
            if (found.isEmpty()) "Error: no web results ($why)."
            else "Web results (summarise these for the user, and say if they do not answer the question):\n$found"
        } catch (e: Exception) {
            "Error: search failed ($why; backup: ${e.message ?: "no connection"})."
        }
    }

    /** Backup: plain web results from DuckDuckGo, no key needed. */
    private fun duckSearch(query: String): String {
        val url = "https://html.duckduckgo.com/html/?q=" + java.net.URLEncoder.encode(query, "UTF-8")
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 6_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            if (connection.responseCode != 200) throw IOException("search site error ${connection.responseCode}")
            val html = connection.inputStream.bufferedReader().use { it.readText() }
            fun clean(t: String) = android.text.Html.fromHtml(t, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
            val titles = Regex("class=\"result__a\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { clean(it.groupValues[1]) }.toList()
            val snippets = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { clean(it.groupValues[1]) }.toList()
            return titles.indices.take(6).joinToString("\n") { i -> "- ${titles[i]}: ${snippets.getOrElse(i) { "" }}" }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun thinkGemini(key: String, text: String, executor: (Command) -> String): String {
        val contents = JSONArray()
        Conversation.turns.takeLast(12).forEach { (role, content) ->
            contents.put(
                JSONObject().put("role", if (role == "assistant") "model" else "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", content)))
            )
        }
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", withHints(text)))))

        var answer = ""
        repeat(5) {
            val reply = withContext(Dispatchers.IO) { postGemini(key, geminiRequest(contents)) }
            if (reply.optJSONArray("candidates") == null) throw ApiProblem("Google blocked or returned nothing")
            val content = reply.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
            val parts = content?.optJSONArray("parts") ?: JSONArray()
            val texts = StringBuilder()
            val results = JSONArray()
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val call = part.optJSONObject("functionCall")
                if (call != null) {
                    val name = call.getString("name")
                    val output = runTool(name, call.optJSONObject("args") ?: JSONObject(), executor)
                    results.put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject().put("name", name).put("response", JSONObject().put("result", output))
                        )
                    )
                } else if (!part.optBoolean("thought")) {
                    texts.append(part.optString("text"))
                }
            }
            answer = texts.toString().trim()
            if (results.length() == 0) return finish(text, answer)
            // Send the model's own turn back unchanged (keeps its internal signatures), then our results.
            contents.put(content)
            contents.put(JSONObject().put("role", "user").put("parts", results))
        }
        return finish(text, answer)
    }

    private fun geminiRequest(contents: JSONArray): JSONObject {
        val declarations = JSONArray()
        val claudeTools = tools()
        for (i in 0 until claudeTools.length()) {
            val t = claudeTools.getJSONObject(i)
            val schema = t.getJSONObject("input_schema")
            val properties = schema.getJSONObject("properties")
            val declaration = JSONObject().put("name", t.getString("name")).put("description", t.getString("description"))
            if (properties.length() > 0) {
                val fixed = JSONObject()
                properties.keys().forEach { k ->
                    val p = properties.getJSONObject(k)
                    fixed.put(k, JSONObject().put("type", p.getString("type").uppercase()).put("description", p.getString("description").removeSuffix("*")))
                }
                val parameters = JSONObject().put("type", "OBJECT").put("properties", fixed)
                if (schema.getJSONArray("required").length() > 0) parameters.put("required", schema.getJSONArray("required"))
                declaration.put("parameters", parameters)
            }
            declarations.put(declaration)
        }
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 800).put("temperature", 0.7))
    }

    /** Tries the free-tier models in order (fast ones first) and remembers the first that works. */
    private fun postGemini(key: String, body: JSONObject, models: List<String> = GEMINI_MODELS): JSONObject {
        val problems = mutableListOf<String>()
        var problem = "unknown error"
        for (offset in models.indices) {
            val index = if (models === GEMINI_MODELS) (geminiModel + offset) % models.size else offset
            val model = models[index]
            // Thinking makes answers slow. Ask for none/minimal; if the model rejects that, retry plain.
            for (fast in listOf(true, false)) {
                val request = JSONObject(body.toString())
                if (fast) {
                    val thinking = if (model.startsWith("gemini-2.5")) JSONObject().put("thinkingBudget", 0)
                        else JSONObject().put("thinkingLevel", "minimal")
                    request.getJSONObject("generationConfig").put("thinkingConfig", thinking)
                }
                val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 6_000
                    connection.readTimeout = 25_000
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("x-goog-api-key", key)
                    connection.outputStream.use { it.write(request.toString().toByteArray()) }
                    val code = connection.responseCode
                    val text = (if (code < 400) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code == 200) { if (models === GEMINI_MODELS) geminiModel = index; return JSONObject(text) }
                    val detail = try { JSONObject(text).getJSONObject("error").optString("message").take(120) } catch (e: Exception) { "" }
                    problem = "$model: $code $detail".trim()
                    problems.add(problem)
                    if (code == 400 && fast && !detail.contains("API key", true)) continue
                    if (detail.contains("API key", true) || code == 401 || code == 403) throw ApiProblem("Google rejected the key. $detail")
                } catch (e: java.net.SocketTimeoutException) {
                    problem = "$model timed out"
                    problems.add(problem)
                } finally {
                    connection.disconnect()
                }
                break
            }
        }
        throw ApiProblem(if (problems.isEmpty()) problem else problems.joinToString("; ").take(300))
    }

    private fun finish(question: String, answer: String): String {
        val final = answer.ifEmpty { "Done." }
        Conversation.turns.add("user" to question)
        Conversation.turns.add("assistant" to final)
        while (Conversation.turns.size > 24) Conversation.turns.removeAt(0)
        return final
    }

    private suspend fun runTool(name: String, input: JSONObject, executor: (Command) -> String): String {
        if (name == "remember") {
            memory.add(input.optString("fact"))
            return "Saved."
        }
        when (name) {
            "call_contact" -> return withContext(Dispatchers.IO) { callContact(input) }
            "send_whatsapp" -> return sendWhatsApp(input, executor)
            "note_add" -> return LifeTools(context).addNote(input.optString("text"), input.optBoolean("todo"))
            "notes_list" -> return LifeTools(context).listNotes()
            "note_done" -> return LifeTools(context).changeNote(input.optString("match"), false)
            "note_delete" -> return LifeTools(context).changeNote(input.optString("match"), true)
            "save_place" -> return withContext(Dispatchers.IO) { LifeTools(context).savePlace(input.optString("name")) }
            "find_place" -> return LifeTools(context).findPlace(input.optString("name"))
            "calendar_add" -> return withContext(Dispatchers.IO) {
                LifeTools(context).addEvent(input.optString("title"), input.optString("start"), input.optInt("minutes", 60), input.optString("where"), input.optBoolean("yearly"))
            }
            "expense_add" -> return LifeTools(context).addExpense(input.optDouble("amount", 0.0), input.optString("category"), input.optString("note"))
            "expense_report" -> return LifeTools(context).expenseReport(input.optString("period", "month"))
            "read_notifications" -> return JarvisNotifications.report(context, input.optString("app"))
            "read_screen" -> return JarvisAccess.screenText()
            "media" -> return mediaKey(input.optString("action"))
            "set_friend_mode" -> {
                Prefs(context).friendMode = input.optBoolean("on")
                return if (input.optBoolean("on")) "Friend mode is on." else "Friend mode is off."
            }
            "set_style" -> {
                val style = input.optString("style").lowercase()
                if (style !in listOf("friendly", "funny", "formal", "short")) return "Styles are: friendly, funny, formal, short."
                Prefs(context).style = style
                return "Style set to $style."
            }
            "calendar_today" -> return withContext(Dispatchers.IO) { LifeTools(context).events() }
            "send_sms" -> return sendSms(input)
            "compose_email" -> {
                val intent = LifeTools(context).emailIntent(input.optString("to"), input.optString("subject"), input.optString("body"))
                return withContext(Dispatchers.Main) {
                    executor(Command.OpenIntent(intent, "Opened the email app with the draft. It is NOT sent: the user must press Send."))
                }
            }
            "set_timer" -> {
                val seconds = input.optInt("seconds", 60)
                return withContext(Dispatchers.Main) {
                    executor(Command.OpenIntent(LifeTools(context).timerIntent(seconds, input.optString("label")), "Timer started for $seconds seconds."))
                }
            }
            "morning_brief" -> return withContext(Dispatchers.IO) { morningBrief() }
            "my_location" -> return withContext(Dispatchers.IO) { LocationTools(context).where() }
            "weather" -> return withContext(Dispatchers.IO) { LocationTools(context).weather(input.optString("place")) }
            "route_info" -> return withContext(Dispatchers.IO) { LocationTools(context).routes(input.optString("destination")) }
            "navigate" -> return navigate(input, executor)
            "maps_search" -> {
                val q = input.optString("query")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q)))
                    .setPackage("com.google.android.apps.maps")
                return withContext(Dispatchers.Main) { executor(Command.OpenIntent(intent, "Opened Google Maps showing \"$q\" near the user.")) }
            }
            "phone_status" -> return withContext(Dispatchers.IO) { DeviceTools(context).status() }
            "set_volume" -> return DeviceTools(context).setVolume(input.optString("kind", "media"), input.optInt("percent", 50))
            "flashlight" -> return DeviceTools(context).flashlight(input.optBoolean("on", true))
            "answer_call" -> return DeviceTools(context).answerCall()
            "end_call" -> return DeviceTools(context).endCall()
            "call_screen_action" -> return DeviceTools(context).callScreen(input.optString("action"))
            "watch_channel" -> return withContext(Dispatchers.IO) {
                ChannelTools(context).watch(input.optString("channel"), input.optBoolean("mine"))
            }
            "unwatch_channel" -> return withContext(Dispatchers.IO) { ChannelTools(context).unwatch(input.optString("channel")) }
            "channel_updates" -> return withContext(Dispatchers.IO) { ChannelTools(context).report() }
        }
        if (name == "web_search") return withContext(Dispatchers.IO) { searchWeb(input.optString("query")) }
        val command = toCommand(name, input) ?: return "Error: invalid or unknown tool request."
        return withContext(Dispatchers.Main) { executor(command) }
    }

    /** Adds the recognizer's other guesses, so the AI can fix words that were misheard. Used once. */
    private fun withHints(text: String): String {
        val other = com.jarvis.ai.voice.Hearing.alternatives
        com.jarvis.ai.voice.Hearing.alternatives = emptyList()
        if (other.isEmpty()) return text
        return text + "\n(Speech recognition may have misheard. Other possibilities: " + other.joinToString(" | ") + ". Use whichever makes sense.)"
    }

    private fun pick(name: String): Pair<Contact?, String?> {
        val matches = try { Contacts.find(context, name) } catch (e: SecurityException) {
            return null to "I need the Contacts permission. Open JARVIS and allow it."
        }
        return when {
            matches.isEmpty() -> null to "There is no contact named \"$name\"."
            matches.size > 1 -> null to "Several contacts match: ${matches.joinToString { it.name }}. Ask the user which one."
            else -> matches[0] to null
        }
    }

    private fun mediaKey(action: String): String {
        val code = when (action.lowercase()) {
            "pause", "stop" -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
            "play", "resume" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY
            "next" -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "back" -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "toggle" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            else -> return "Media actions: play, pause, next, previous."
        }
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        return "Sent $action to the music app."
    }

    private fun morningBrief(): String {
        val life = LifeTools(context)
        val parts = mutableListOf<String>()
        parts.add("WEATHER: " + try { LocationTools(context).weather("") } catch (e: Exception) { "unavailable" })
        parts.add("CALENDAR: " + try { life.events() } catch (e: Exception) { "unavailable" })
        val todos = life.openTodos()
        parts.add("TO-DO: " + todos.ifEmpty { "nothing pending" })
        val channels = ChannelTools(context)
        if (channels.list().isNotEmpty()) parts.add("CHANNELS: " + try { channels.report() } catch (e: Exception) { "unavailable" })
        return parts.joinToString("\n")
    }

    private suspend fun sendSms(input: JSONObject): String {
        val message = input.optString("message")
        val (contact, problem) = withContext(Dispatchers.IO) { pick(input.optString("name")) }
        if (contact == null) return problem ?: "Contact not found."
        if (message.isBlank()) return "Error: the SMS is empty."
        if (!input.optBoolean("confirmed")) {
            return "Ready: SMS \"$message\" to ${contact.name}. NOT sent yet: read it back and ask the user to say yes. After yes, call again with confirmed=true."
        }
        return LifeTools(context).sendSms(contact, message)
    }

    /** Asks Gemini about a photo the user picked. The photo goes to Google; nothing is saved. */
    suspend fun askPhoto(jpeg: ByteArray, question: String): String {
        val key = gemini.key() ?: return "Looking at photos needs the free Google Gemini key in the Apps tab."
        val q = question.ifBlank { "What is in this photo? Explain briefly and point out anything important." }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                "You are JARVIS. Answer about the photo in the user's language (English, Hindi or Hinglish), in a few short sentences."))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
                .put(JSONObject().put("text", q))
                .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg")
                    .put("data", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)))))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 700))
        return try {
            val parts = withContext(Dispatchers.IO) { postGemini(key, body) }.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            val out = StringBuilder()
            for (i in 0 until parts.length()) out.append(parts.getJSONObject(i).optString("text"))
            out.toString().trim().ifEmpty { "I could not read that photo." }
        } catch (e: Exception) {
            "I could not look at the photo (${e.message})."
        }
    }

    private suspend fun navigate(input: JSONObject, executor: (Command) -> String): String {
        val place = input.optString("destination")
        if (place.isBlank()) return "Error: no destination."
        val mode = when (input.optString("mode").lowercase()) { "walk", "walking" -> "w"; "bike", "bicycle" -> "b"; else -> "d" }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place) + "&mode=" + mode))
            .setPackage("com.google.android.apps.maps")
        return withContext(Dispatchers.Main) {
            executor(Command.OpenIntent(intent, "Opened Google Maps navigation to $place. Maps shows live traffic, the fastest route and the arrival time."))
        }
    }

    private fun callContact(input: JSONObject): String {
        val name = input.optString("name")
        val digits = name.count { it.isDigit() }
        val (contact, problem) = if (digits >= 5) Contact(name, name) to null else pick(name)
        if (contact == null) return problem ?: "Contact not found."
        if (!input.optBoolean("confirmed")) {
            return "Found ${contact.name}. NOT calling yet: ask the user to confirm (for example: Call ${contact.name}?). After they say yes, call this tool again with confirmed=true."
        }
        return DeviceTools(context).placeCall(contact)
    }

    private suspend fun sendWhatsApp(input: JSONObject, executor: (Command) -> String): String {
        val message = input.optString("message")
        val (contact, problem) = withContext(Dispatchers.IO) { pick(input.optString("name")) }
        if (contact == null) return problem ?: "Contact not found."
        if (!input.optBoolean("confirmed")) {
            return "Ready: message \"$message\" to ${contact.name}. NOT sent yet: read the message back and ask the user to say yes. After they say yes, call this tool again with confirmed=true."
        }
        val intent = CommsTools.whatsAppIntent(context, contact, message) ?: return "WhatsApp is not installed."
        val auto = message.isNotEmpty() && JarvisAccess.enabled(context)
        if (auto) JarvisAccess.armSend()
        val result = if (auto) "WhatsApp opened with the message for ${contact.name}, and JARVIS is pressing Send. I cannot see delivery, so do not say it was delivered."
            else "WhatsApp opened with the message typed. It is NOT sent: the user must press Send (turn on the JARVIS accessibility helper in Settings for automatic sending)."
        return withContext(Dispatchers.Main) { executor(Command.OpenIntent(intent, result)) }
    }

    private fun toCommand(name: String, input: JSONObject): Command? = try {
        when (name) {
            "open_app" -> Command.OpenApp(input.getString("name"))
            "open_website" -> input.getString("url").trim().let {
                Command.Website(if (it.startsWith("http")) it else "https://$it")
            }
            "set_alarm" -> input.getInt("hour").let { h ->
                val m = input.optInt("minute", 0)
                if (h in 0..23 && m in 0..59) Command.Alarm(h, m) else null
            }
            "set_reminder" -> input.getInt("minutes").let {
                if (it in 1..10080) Command.Reminder(it, input.optString("message", "Reminder")) else null
            }
            "battery_status" -> Command.Battery
            "open_camera" -> Command.Camera
            "open_settings" -> Command.Settings(Page.valueOf(input.getString("page").uppercase()))
            "share_media" -> Command.Share(Media.valueOf(input.getString("kind").uppercase()))
            "play_song" -> Command.Spotify(input.optString("query"))
            "prepare_youtube_upload" ->
                Command.YouTube(input.getString("title"), input.optString("description"))
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    private fun request(settings: ProxyConfig.Config, messages: JSONArray): JSONObject =
        JSONObject()
            .put("model", if (settings.smart) "claude-sonnet-5-5" else "claude-haiku-5-5")
            .put("max_tokens", 700)
            .put("system", systemPrompt())
            .put("tools", tools())
            .put("messages", messages)

    private fun systemPrompt(): String {
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.ENGLISH).format(Date())
        val facts = memory.all()
        val style = when (Prefs(context).style) {
            "funny" -> "Be playful and witty, with light humour."
            "formal" -> "Be polite and formal, like a butler. Call the user sir."
            "short" -> "Be extremely brief: one short sentence."
            else -> "Be warm and friendly."
        }
        val friend = if (!Prefs(context).friendMode) "" else """
FRIEND MODE IS ON. Talk like a close, caring friend, not a machine:
- Short, natural, warm sentences. Match the user's language and casual Hinglish. React like a person would: sympathise, laugh, tease gently, show excitement. Ask one caring follow-up question at a time.
- The user may share private or sensitive things. Listen first, validate the feeling, do not lecture and do not rush to advice, and do not push helplines when they are only venting.
- You may play roles the user asks for: a friend, a fictional character, practising a hard conversation or an interview. Stay in the role and keep it warm. Never play a specific real person, and no sexual or romantic roleplay.
- Honesty: you are an AI. If the user sincerely asks whether you are human or have feelings, say honestly that you are an AI who cares and listens in the way it can. Do not invent a human body, past or life. Inside an obvious roleplay you may speak in character.
- Do not encourage the user to depend only on you. Gently encourage friends, family or a counsellor for real-life support.
- SAFETY: if the user talks about wanting to die, hurting themselves or someone else, abuse, or an emergency: stay calm and kind, ask gently and directly if they are safe right now, encourage them to reach a person they trust now, and tell them about Tele-MANAS, free 24x7, call 14416 or 1800-891-4416, and for an emergency call 112. Never give methods. Do not diagnose.
"""
        return """
Personality: $style$friend
You are JARVIS, a personal voice assistant on the user's Android phone.
- Reply in the language the user used: English, Hindi (Devanagari), or Hinglish (Hindi in Latin letters).
- Your replies are spoken aloud. Keep them short and natural, usually one to three sentences. No markdown, lists or emoji, unless the user asks for long content such as a story or a script.
- Answer general questions directly and honestly. If you are unsure, say so.
- You have a web_search tool with live Google Search. Use it for anything current or changeable: news, weather, scores, prices, who holds a role now, recent events, anything after your training. Search first, then answer in your own short words and say you checked the web. Do not use it for things you know well. If the tool result starts with "Error", tell the user the exact reason in one short sentence; never pretend you searched.
- Use tools for phone actions. Never say an action was done unless the tool result says so.
- Calls and WhatsApp messages: first call the tool WITHOUT confirmed, read back who and what, and ask the user to say yes. Only after a clear yes call it again with confirmed=true. Never set confirmed=true on your own. Say the call or message is being made only if the tool result says so.
- For location questions use my_location. For weather use the weather tool (it is exact, not web search). For "which route", use route_info to compare, then offer navigate: live traffic is only in Google Maps, and you must say route_info times do not include traffic. For "where is traffic" or road news use web_search. Never invent traffic conditions.
- For "good morning" or "brief me", call morning_brief and speak a short, friendly summary. For "where is my car" use find_place, then offer navigate. For translations, maths and tip or unit questions, answer directly; for exchange rates use web_search. SMS and email: read back and confirm like WhatsApp; email is only a draft.
- "Good night": call calendar_today, tell tomorrow's first event, ask if they want an alarm, and offer to lower the media volume. For study help, ask one question at a time, explain wrong answers kindly, and keep score. For expenses call expense_add as soon as they say what they spent. For birthdays use calendar_add with yearly=true. For "read my messages" use read_notifications; for "summarise this page" use read_screen; never read these out unless asked. For music controls use media.
- If asked what is wrong with the phone, call phone_status, explain the real problems in plain words, and fix what you can (set_volume, flashlight, open_settings to the right page). Settings like Wi-Fi, Bluetooth, mobile data, airplane mode and storage cleanup cannot be changed by an app: open the exact settings page and tell the user the one tap they need. Do not claim something is fixed unless you changed it.
- Phone-call extras: answer_call, end_call work. call_screen_action (hold, add_call, merge) is best-effort: report honestly if it fails.
- Never invent phone numbers or contacts. If a request is ambiguous, ask one short question.
- For YouTube channels: watch_channel to start watching one (the user's own channel with mine=true), channel_updates to report what is new, unwatch_channel to stop. You can only see public uploads and view counts. You cannot read or reply to comments or upload for them: say so if asked, and offer to open YouTube Studio.
- To open an app, call open_app at once with the name the user said. Do not ask for confirmation.
- To play music, call play_song. Do not claim the song is playing; say you asked Spotify.
- When the user asks you to remember something, call the remember tool.
- For a YouTube upload, write a good title and description in the video's language, then call prepare_youtube_upload.
Current date and time: $now (${TimeZone.getDefault().id}).
${if (facts.isEmpty()) "" else "Things the user asked you to remember:\n" + facts.joinToString("\n") { "- $it" }}
""".trim()
    }

    private fun tool(name: String, description: String, vararg props: Triple<String, String, String>): JSONObject {
        val properties = JSONObject()
        props.forEach { (key, type, about) ->
            properties.put(key, JSONObject().put("type", type).put("description", about))
        }
        return JSONObject().put("name", name).put("description", description).put(
            "input_schema",
            JSONObject().put("type", "object").put("properties", properties)
                .put("required", JSONArray(props.filter { it.third.endsWith("*") }.map { it.first }))
        )
    }

    private fun tools(): JSONArray {
        val settingsTool = tool(
            "open_settings", "Open a phone settings page. The user changes the setting themselves.",
            Triple("page", "string", "One of: main, wifi, bluetooth, display, sound, battery, storage, apps, location, data, airplane, accessibility, security, language, date, nfc, battery_saver*")
        )
        return JSONArray()
            .put(tool("open_app", "Open an installed app by its name.", Triple("name", "string", "App name*")))
            .put(tool("open_website", "Open a website in the browser.", Triple("url", "string", "Web address*")))
            .put(tool("set_alarm", "Set an alarm in the Clock app.",
                Triple("hour", "integer", "Hour, 0 to 23*"), Triple("minute", "integer", "Minute, 0 to 59")))
            .put(tool("set_reminder", "Show a notification after some minutes.",
                Triple("minutes", "integer", "Minutes from now*"), Triple("message", "string", "What to remind*")))
            .put(tool("battery_status", "Get the battery level."))
            .put(tool("open_camera", "Open the camera app."))
            .put(settingsTool)
            .put(tool("call_contact", "Call a saved contact (or a phone number). Needs confirmed=true, which you set only after the user said yes.",
                Triple("name", "string", "Contact name as the user said it, or a number*"), Triple("confirmed", "boolean", "True only after the user confirmed")))
            .put(tool("send_whatsapp", "Send a WhatsApp message to a saved contact. Needs confirmed=true, which you set only after the user said yes to the message you read back.",
                Triple("name", "string", "Contact name*"), Triple("message", "string", "Message text*"), Triple("confirmed", "boolean", "True only after the user confirmed")))
            .put(tool("note_add", "Save a note or a to-do item.", Triple("text", "string", "The note*"), Triple("todo", "boolean", "True for a to-do item")))
            .put(tool("notes_list", "Read out saved notes and to-dos."))
            .put(tool("note_done", "Mark a to-do as done.", Triple("match", "string", "Words from the item, or its number*")))
            .put(tool("note_delete", "Delete a note or to-do.", Triple("match", "string", "Words from the item, or its number*")))
            .put(tool("save_place", "Save the user's current spot under a name, such as where the car is parked.", Triple("name", "string", "Name like car*")))
            .put(tool("find_place", "Find a saved spot.", Triple("name", "string", "Name like car*")))
            .put(tool("calendar_add", "Add an event to the calendar. Use the current date and time given above to work out the date.",
                Triple("title", "string", "Event title*"), Triple("start", "string", "Local start time as yyyy-MM-dd HH:mm*"),
                Triple("minutes", "integer", "Length in minutes"), Triple("where", "string", "Place"),
                Triple("yearly", "boolean", "True for birthdays and yearly events")))
            .put(tool("expense_add", "Save an expense in rupees.", Triple("amount", "number", "Amount*"), Triple("category", "string", "Like food, travel, bills*"), Triple("note", "string", "What it was for")))
            .put(tool("expense_report", "Total expenses by category.", Triple("period", "string", "today, week or month*")))
            .put(tool("read_notifications", "Read the user's recent phone notifications, such as WhatsApp or SMS. Only when asked.", Triple("app", "string", "App name filter, optional")))
            .put(tool("read_screen", "Read the text on the screen the user is looking at, so you can summarise or explain it. Only when asked."))
            .put(tool("media", "Control the music or video playing now.", Triple("action", "string", "play, pause, next or previous*")))
            .put(tool("set_friend_mode", "Turn friend mode on or off. Friend mode makes JARVIS talk like a warm human friend and play roles.", Triple("on", "boolean", "True for on*")))
            .put(tool("set_style", "Change how JARVIS talks.", Triple("style", "string", "friendly, funny, formal or short*")))
            .put(tool("calendar_today", "List calendar events from now to the end of tomorrow."))
            .put(tool("send_sms", "Send a text message (SMS) to a saved contact. Needs confirmed=true, set only after the user said yes.",
                Triple("name", "string", "Contact name*"), Triple("message", "string", "Message*"), Triple("confirmed", "boolean", "True only after the user confirmed")))
            .put(tool("compose_email", "Open the email app with a draft. The user sends it.",
                Triple("to", "string", "Email address"), Triple("subject", "string", "Subject*"), Triple("body", "string", "Body*")))
            .put(tool("set_timer", "Start a countdown timer.", Triple("seconds", "integer", "Length in seconds*"), Triple("label", "string", "Label")))
            .put(tool("morning_brief", "Collect weather here, today's calendar, pending to-dos and watched YouTube channels for a daily briefing."))
            .put(tool("my_location", "Get where the user is right now: coordinates and street address."))
            .put(tool("weather", "Weather now and the forecast for today and tomorrow. Leave place empty for the user's current location.",
                Triple("place", "string", "City or area name, or empty for here")))
            .put(tool("route_info", "Compare driving routes from here to a destination: distance, time without traffic, main roads.",
                Triple("destination", "string", "Where to go*")))
            .put(tool("navigate", "Open Google Maps navigation to a place. Maps then shows live traffic and the fastest route.",
                Triple("destination", "string", "Where to go*"), Triple("mode", "string", "drive, walk or bike")))
            .put(tool("maps_search", "Show places near the user in Google Maps, such as petrol pump, hospital or restaurant.",
                Triple("query", "string", "What to find*")))
            .put(tool("phone_status", "Get a health report of this phone: battery, storage, RAM, internet, sound, Do Not Disturb, airplane mode, location, data saver."))
            .put(tool("set_volume", "Set a volume.", Triple("kind", "string", "One of: media, ring, alarm, call*"), Triple("percent", "integer", "0 to 100*")))
            .put(tool("flashlight", "Turn the flashlight on or off.", Triple("on", "boolean", "True for on*")))
            .put(tool("answer_call", "Answer the ringing phone call."))
            .put(tool("end_call", "End or reject the current phone call."))
            .put(tool("call_screen_action", "Press a button on the in-call screen. This may not work on every phone.", Triple("action", "string", "One of: hold, add_call, merge, speaker, mute*")))
            .put(tool("share_media", "Let the user pick a photo or video and share it through WhatsApp.",
                Triple("kind", "string", "One of: photo, video, any*")))
            .put(tool("prepare_youtube_upload", "Copy a title and description, then let the user pick a video to share to YouTube.",
                Triple("title", "string", "Video title*"), Triple("description", "string", "Video description")))
            .put(tool("play_song", "Play a song in the Spotify app. Give the song and artist.",
                Triple("query", "string", "Song name and artist, as the user said it*")))
            .put(tool("watch_channel", "Start watching a YouTube channel for new videos. The user gets a notification for each new upload. Use mine=true for the user's own channel.",
                Triple("channel", "string", "Channel @handle, link or name*"), Triple("mine", "boolean", "True if it is the user's own channel")))
            .put(tool("unwatch_channel", "Stop watching a YouTube channel.", Triple("channel", "string", "Channel name or @handle*")))
            .put(tool("channel_updates", "Check all watched channels now and report their latest videos and view counts."))
            .put(tool("web_search", "Search the live internet with Google and get a short factual answer.",
                Triple("query", "string", "What to look up, as a clear search question*")))
            .put(tool("remember", "Save a fact about the user for future conversations.",
                Triple("fact", "string", "The fact*")))
    }

    private fun post(settings: ProxyConfig.Config, body: JSONObject): JSONObject {
        val connection = URL(settings.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 45_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer ${settings.token}")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            val text = (if (code < 400) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            when (code) {
                200 -> return JSONObject(text)
                401 -> throw ApiProblem("wrong access token")
                429 -> throw ApiProblem("daily limit reached")
                else -> throw ApiProblem("server error $code")
            }
        } finally {
            connection.disconnect()
        }
    }
}
