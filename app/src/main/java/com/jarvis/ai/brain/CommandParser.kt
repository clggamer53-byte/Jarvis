package com.jarvis.ai.brain

/** Everything JARVIS can do without Claude. */
sealed interface Command {
    /** Opens a ready-made screen (used by the AI for WhatsApp). [result] is what the AI is told. */
    data class OpenIntent(val intent: android.content.Intent, val result: String) : Command
    data class OpenApp(val name: String) : Command
    data class Website(val url: String) : Command
    data class Alarm(val hour: Int, val minute: Int) : Command
    data object ShowAlarms : Command
    data class Reminder(val minutes: Int, val message: String) : Command
    data object Battery : Command
    data object Camera : Command
    data class Settings(val page: Page) : Command
    data class Call(val name: String) : Command
    data class Dial(val number: String) : Command
    data class WhatsApp(val name: String, val message: String) : Command
    data class Share(val kind: Media) : Command
    data class YouTube(val title: String, val description: String) : Command
    data class Spotify(val query: String) : Command
    data object Refused : Command
    data object Unknown : Command
}

enum class Media { PHOTO, VIDEO, ANY }

enum class Page {
    MAIN, WIFI, BLUETOOTH, DISPLAY, SOUND, BATTERY,
    STORAGE, APPS, LOCATION, DATA, AIRPLANE, ACCESSIBILITY, SECURITY, LANGUAGE, DATE, NFC, BATTERY_SAVER
}

/** Simple keyword rules for English and Hinglish. Claude replaces this later. */
object CommandParser {
    private val negation = Regex("""\b(mat|don'?t|do not|nahi|nahin)\b""")
    private val duration = Regex("""(\d{1,4})\s*(minutes|minute|mins|min|ghante|ghanta|hours|hour|hr)\b""")
    private val clock = Regex("""\b(\d{1,2})(?:[:.](\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?(?![\w])""")
    private val website = Regex("""\b((?:https?://)?(?:[a-z0-9-]+\.)+(?:com|in|org|net|io|ai)(?:/\S*)?)(?![\w.])""")
    private val openBefore = Regex("""^(?:please )?(?:open|launch|start) (.+)$""")
    private val openAfter = Regex("""^(.+?) (?:kholo|khol do|kholdo|khol|open karo|open kar do|chalao|chalu karo)$""")
    private val reminderWords =
        Regex("""\b(remind me|reminder|remind|yaad dilana|yaad dila do|yaad dilao|set|lagao|karo|in|to|baad|mein|me|after|ka|ki|ke)\b""")

    private val messageHindi = Regex(
        """^(?:whatsapp (?:pe|par) )?(.+?) ko (?:whatsapp|message|msg)(?: (?:pe|par))?(?: (?:message|msg))?""" +
            """(?: (?:karo|kar do|kardo|bhejo|bhej do|likho))?(?: (?:ki|that))?(?: (.*))?$""",
        RegexOption.IGNORE_CASE
    )
    private val messageEnglish = Regex(
        """^(?:send )?(?:a )?(?:whatsapp|message)(?: message)? to (.+?)(?: (?:saying|that|ki) (.*))?$""",
        RegexOption.IGNORE_CASE
    )
    private val callHindi =
        Regex("""^(.+?) ko (?:call|phone)(?: (?:karo|kar do|kardo|lagao|laga do|kijiye))?$""")
    private val callEnglish = Regex("""^(?:please )?(?:call|phone|dial) (.+)$""")

    /** Calls, messages and sharing. Returns null when the text is about something else. */
    private fun comms(original: String): Command? {
        val lower = original.lowercase()
        // Words after "ki" or "that" are the message itself, which may contain "nahi".
        val head = lower.split(Regex(""" (?:ki|that|saying) """))[0]
        if ("remind" in head || "yaad dila" in head) return null
        val refused = negation.containsMatchIn(head)

        if ("whatsapp" in lower && Regex("""\bcall\b""").containsMatchIn(head)) {
            val name = Regex("""^(?:whatsapp (?:pe|par) )?(.+?) ko """).find(lower)?.groupValues?.get(1)
            if (name != null) return if (refused) Command.Refused else Command.WhatsApp(name, "")
        }
        (messageHindi.find(original) ?: messageEnglish.find(original))?.let {
            if (refused) return Command.Refused
            return Command.WhatsApp(it.groupValues[1].lowercase().trim(), it.groupValues[2].trim())
        }
        val isShare = Regex("""\b(share|bhejo|bhej do|send)\b""").containsMatchIn(lower)
        val photo = Regex("""\b(photo|photos|image|pic)\b""").containsMatchIn(lower)
        val video = Regex("""\bvideo\b""").containsMatchIn(lower)
        if (isShare && (photo || video)) {
            if (refused) return Command.Refused
            return Command.Share(if (photo && video) Media.ANY else if (video) Media.VIDEO else Media.PHOTO)
        }
        (callHindi.find(lower) ?: callEnglish.find(lower))?.let {
            if (refused) return Command.Refused
            val who = it.groupValues[1].trim()
            val digits = who.replace(" ", "").replace("-", "")
            return if (Regex("""\+?\d{3,15}""").matches(digits)) Command.Dial(digits) else Command.Call(who)
        }
        return null
    }

    fun parse(input: String): Command {
        val text = input.lowercase().trim().trimEnd('.', '!', '?').replace(Regex("""\s+"""), " ")

        // Reminders come first when a time is given: "call mom in 2 hours" is not a call now.
        val original = input.trim().trimEnd('.', '!', '?').replace(Regex("""\s+"""), " ")
        if (!(duration.containsMatchIn(text) && "remind" in text)) comms(original)?.let { return it }

        // "alarm mat lagao" must never set an alarm.
        if (negation.containsMatchIn(text)) return Command.Refused

        val wait = duration.find(text)
        val wantsReminder = "remind" in text || "yaad dila" in text ||
            (wait != null && ("alarm" in text || "timer" in text))
        if (wantsReminder) return reminder(text, wait)

        if ("alarm" in text) return alarm(text)

        song(text)?.let { return it }

        website.find(text)?.let {
            val address = it.groupValues[1]
            return Command.Website(if (address.startsWith("http")) address else "https://$address")
        }

        settingsPage(text)?.let { return Command.Settings(it) }
        if ("battery" in text) return Command.Battery
        if (Regex("""\bcamera\b""").containsMatchIn(text)) return Command.Camera

        val app = openBefore.find(text) ?: openAfter.find(text)
        if (app != null) return Command.OpenApp(app.groupValues[1].removeSuffix(" app").trim())
        return Command.Unknown
    }

    private val playVerb = Regex("""\b(play|chalao|chala do|chalado|bajao|baja do|bajado|laga do|lagao|lagado|sunao|suna do)\b""")
    private val songCue = Regex("""\b(spotify|song|songs|gana|gaana|gaane|music)\b""")
    private val songFiller = Regex("""\b(spotify|song|songs|gana|gaana|gaane|music|please|ka|ki|ke|wala|wali|mera|mujhe|hey|jarvis|on|in|par|pe|mein|se)\b""")

    /** "Play Kesariya", "Kesariya song chalao", "play Tum Hi Ho on Spotify". */
    private fun song(text: String): Command? {
        if (!playVerb.containsMatchIn(text)) return null
        if (!songCue.containsMatchIn(text) && !text.startsWith("play ")) return null
        val query = songFiller.replace(playVerb.replace(text, " "), " ").replace(Regex("\\s+"), " ").trim()
        return Command.Spotify(query)
    }

    private fun settingsPage(text: String): Page? {
        val asked = "setting" in text
        return when {
            "wifi" in text || "wi-fi" in text -> Page.WIFI
            "bluetooth" in text -> Page.BLUETOOTH
            "brightness" in text || (asked && "display" in text) -> Page.DISPLAY
            "volume" in text || (asked && "sound" in text) -> Page.SOUND
            asked && "battery" in text -> Page.BATTERY
            asked -> Page.MAIN
            else -> null
        }
    }

    private fun reminder(text: String, wait: MatchResult?): Command {
        if (wait == null) return Command.Unknown
        val number = wait.groupValues[1].toInt()
        val unit = wait.groupValues[2]
        val minutes = if (unit.startsWith("h") || unit.startsWith("g")) number * 60 else number
        if (minutes !in 1..10080) return Command.Unknown
        val message = text.replace(wait.value, " ")
            .replace(reminderWords, " ")
            .replace(Regex("""\b(alarm|timer|lagana|dena)\b"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        return Command.Reminder(minutes, message.ifEmpty { "Reminder" })
    }

    private fun alarm(text: String): Command {
        if (Regex("""\b(band|cancel|delete|hatao|off|dikhao|show)\b""").containsMatchIn(text)) {
            return Command.ShowAlarms
        }
        val match = clock.find(text) ?: return Command.ShowAlarms
        var hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].ifEmpty { "0" }.toInt()
        val half = match.groupValues[3].replace(".", "")
        val morning = half == "am" || "subah" in text || "morning" in text
        val night = "raat" in text || "night" in text
        val later = half == "pm" || night ||
            listOf("shaam", "sham", "dopahar", "evening", "afternoon").any { it in text }

        if (hour > 23 || minute > 59) return Command.Unknown
        if (hour == 12 && (half == "am" || night)) hour = 0
        else if (later && !morning && hour in 1..11) {
            // "raat 2 baje" means 2 AM, not 2 PM.
            if (!(night && half.isEmpty() && hour <= 4)) hour += 12
        }
        return Command.Alarm(hour, minute)
    }
}
