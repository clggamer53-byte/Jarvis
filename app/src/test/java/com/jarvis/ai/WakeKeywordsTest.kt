package com.jarvis.ai

import com.jarvis.ai.voice.WakeKeywords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeKeywordsTest {
    private val vocab = setOf("▁HE", "Y", "▁JA", "R", "VI", "S", "V", "IS", "▁O", "K")

    @Test fun splitsPhrase() {
        assertEquals("▁HE Y ▁JA R VI S @HEY_JARVIS", WakeKeywords.line("Hey Jarvis", vocab))
        assertEquals("▁O K @OK", WakeKeywords.line("ok", vocab))
    }

    @Test fun addsAlternativeSpellingForDefaultPhrase() {
        val all = WakeKeywords.all("hey jarvis", vocab)!!
        assertEquals(2, all.split("/").distinct().size)
    }

    @Test fun rejectsUnknownOrEmpty() {
        assertNull(WakeKeywords.line("zzz", vocab))
        assertNull(WakeKeywords.line("नमस्ते", vocab))
        assertNull(WakeKeywords.line("  ", vocab))
    }
}
