package com.jarvis.ai

import com.jarvis.ai.brain.Command
import com.jarvis.ai.brain.CommandParser.parse
import com.jarvis.ai.brain.Page
import org.junit.Assert.assertEquals
import org.junit.Test

class CommandParserTest {
    @Test fun alarms() {
        assertEquals(Command.Alarm(7, 0), parse("Subah 7 baje alarm lagao"))
        assertEquals(Command.Alarm(18, 30), parse("shaam 6:30 ka alarm"))
        assertEquals(Command.Alarm(21, 0), parse("set alarm for 9 pm"))
        assertEquals(Command.Alarm(0, 0), parse("raat 12 baje alarm"))
        assertEquals(Command.Alarm(2, 0), parse("raat 2 baje alarm"))
        assertEquals(Command.ShowAlarms, parse("alarm band karo"))
        assertEquals(Command.Refused, parse("alarm mat lagao"))
    }

    @Test fun reminders() {
        assertEquals(Command.Reminder(10, "chai"), parse("10 minute baad chai yaad dilana"))
        assertEquals(Command.Reminder(120, "call mom"), parse("remind me to call mom in 2 hours"))
    }

    @Test fun phone() {
        assertEquals(Command.Battery, parse("battery kitni hai?"))
        assertEquals(Command.Camera, parse("Camera kholo"))
        assertEquals(Command.Settings(Page.WIFI), parse("wifi on karo"))
        assertEquals(Command.Website("https://google.com"), parse("google.com kholo"))
        assertEquals(Command.OpenApp("youtube"), parse("YouTube kholo"))
        assertEquals(Command.OpenApp("whatsapp"), parse("open WhatsApp"))
        assertEquals(Command.Unknown, parse("kahani sunao"))
    }
}
