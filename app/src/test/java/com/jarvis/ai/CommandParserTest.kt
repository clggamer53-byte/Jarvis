package com.jarvis.ai

import com.jarvis.ai.brain.Command
import com.jarvis.ai.brain.Media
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

    @Test fun callsAndMessages() {
        assertEquals(Command.Call("papa"), parse("Papa ko call karo"))
        assertEquals(Command.Call("rahul sharma"), parse("call Rahul Sharma"))
        assertEquals(Command.Dial("9876543210"), parse("dial 98765 43210"))
        assertEquals(Command.Refused, parse("Papa ko call mat karo"))
        assertEquals(
            Command.WhatsApp("papa", "main late aaunga"),
            parse("Papa ko WhatsApp karo ki main late aaunga")
        )
        assertEquals(
            Command.WhatsApp("mummy", "aaj nahi aaunga"),
            parse("Mummy ko message bhejo ki aaj nahi aaunga")
        )
        assertEquals(Command.Refused, parse("Papa ko message mat bhejo"))
        assertEquals(Command.WhatsApp("papa", ""), parse("Papa ko WhatsApp video call karo"))
        assertEquals(Command.Share(Media.PHOTO), parse("photo share karo"))
        assertEquals(Command.OpenApp("whatsapp"), parse("WhatsApp kholo"))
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

    @Test fun songs() {
        assertEquals(Command.Spotify("kesariya"), parse("play kesariya"))
        assertEquals(Command.Spotify("tum hi ho"), parse("Play Tum Hi Ho on Spotify"))
        assertEquals(Command.Spotify("kesariya"), parse("kesariya song chalao"))
        assertEquals(Command.Spotify(""), parse("spotify chalao"))
    }
}
