package com.jarvis.ai.voice

/** Turns a wake phrase such as "hey jarvis" into the token format the wake word model needs. */
object WakeKeywords {
    /** Longest-piece-first split of one word. Null if the model has no pieces for it. */
    private fun split(word: String, vocab: Set<String>): List<String>? {
        val text = "▁$word"
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val end = (text.length downTo i + 1).firstOrNull { text.substring(i, it) in vocab } ?: return null
            out.add(text.substring(i, end))
            i = end
        }
        return out
    }

    /** One keyword line, or null if the phrase has letters the model cannot write. */
    fun line(phrase: String, vocab: Set<String>): String? {
        val words = phrase.uppercase().replace(Regex("[^A-Z' ]"), "").trim().split(Regex(" +"))
            .filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 4) return null
        val pieces = words.flatMap { split(it, vocab) ?: return null }
        return pieces.joinToString(" ") + " @" + words.joinToString("_")
    }

    /** All spellings to try. The model may have been trained with a different split of "jarvis". */
    fun all(phrase: String, vocab: Set<String>): String? {
        val main = line(phrase, vocab) ?: return null
        val extra = if (phrase.lowercase().trim() == "hey jarvis")
            listOf(
                "▁HE Y ▁JA R V IS @HEY_JARVIS", "▁HE Y ▁JAR V IS @HEY_JARVIS",
                "▁HE Y ▁J AR V IS @HEY_JARVIS", "▁HE Y ▁JA R VI S @HEY_JARVIS",
                "▁HI ▁JA R VI S @HEY_JARVIS", "▁HE Y ▁JA R V I S @HEY_JARVIS"
            )
                .filter { l -> l.substringBefore(" @").split(" ").all { it in vocab } }
        else emptyList()
        return (listOf(main) + extra).joinToString("/")
    }
}
