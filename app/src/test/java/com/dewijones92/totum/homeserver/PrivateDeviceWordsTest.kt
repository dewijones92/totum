package com.dewijones92.totum.homeserver

import com.dewijones92.totum.diagnostics.reportRedactorFor
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivateDeviceWordsTest {

    private fun PrivateDeviceWords.takenOutOf(text: String): String =
        reportRedactorFor("", "", "", builtInBase = "", devices = all).redact(text)

    @Test
    fun `a label of everyday words leaves a report as it was`() {
        val words = PrivateDeviceWords { setOf("TV", "Tab", "Tablet", "Chromecast", "My old phone", "broken", "🎧") }
        val report = """{"kind":"TV","title":"Tab","said":"🎧 Tablet: My old phone, Chromecast, a broken stream"}"""

        assertEquals(report, words.takenOutOf(report))
    }

    @Test
    fun `a label that tells something goes, a short one only where it is told as a name`() {
        val words = PrivateDeviceWords { setOf("Playroom", "Zebedee's tablet", "Wren", "on the shelf") }

        assertEquals(
            "<secret>, <secret> <secret>, title=<secret>, \"<secret>\", a Wren sang on a tablet",
            words.takenOutOf("Playroom, Zebedee's tablet on the shelf, title=Wren, \"Wren\", a Wren sang on a tablet"),
        )
    }

    @Test
    fun `a report still says what this device is, and not which one of the devices`() {
        val words = PrivateDeviceWords(model = setOf("Phone 5", "Acme Phone 5"))
        words.add(listOf("acme Phone 5", "Acme Phone 5", "Phone 5", "Acme Phone 5 (a3f9)"))

        assertEquals(
            "Device: Acme Phone 5, not <secret>",
            words.takenOutOf("Device: Acme Phone 5, not Acme Phone 5 (a3f9)"),
        )
    }
}
