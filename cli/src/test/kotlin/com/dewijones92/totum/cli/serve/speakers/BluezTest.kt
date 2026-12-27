package com.dewijones92.totum.cli.serve.speakers

import com.dewijones92.totum.cli.serve.targets.LinkPresence
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TroubleKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class BluezTest {

    private class FakeShell(var sinks: String = "", var inputs: String = "") : Shell {
        val ran = mutableListOf<String>()
        var linksOnConnect = true
        var sinksAnswer = true
        override suspend fun run(args: List<String>): String? {
            val line = args.joinToString(" ")
            ran += line
            return when {
                line == "bluetoothctl devices Paired" ->
                    "Device 00:00:5E:00:53:A4 LG S99Z\nDevice AA:BB:CC:DD:EE:FF Pixel 7\n"
                line == "bluetoothctl info 00:00:5E:00:53:A4" ->
                    "Device 00:00:5E:00:53:A4 (public)\n\tAlias: Living room bar\n\tUUID: Audio Sink (0000110b)\n"
                line.startsWith("bluetoothctl info") -> "\tAlias: Pixel 7\n\tUUID: Audio Source (0000110a)\n"
                line.startsWith("bluetoothctl connect") -> {
                    if (linksOnConnect) sinks = "7\tbluez_sink.00_00_5E_00_53_A4.a2dp_sink\tmodule-bluez5-device.c\n"
                    "Connection successful"
                }
                line == "pactl list short sinks" -> sinks.takeIf { sinksAnswer }
                line == "pactl list short sink-inputs" -> inputs
                else -> ""
            }
        }
    }

    @Test
    fun `only paired devices that take audio are speakers, named by their alias`() = runBlocking {
        val found = BluezSpeakers(FakeShell()).find()
        assertEquals(listOf("Living room bar"), found.map { it.speaker.label })
        assertEquals("00005e0053a4", found.single().speaker.id)
    }

    @Test
    fun `a speaker Totum linked is unlinked when it is done, unless something else is playing on it`() = runBlocking {
        val shell = FakeShell()
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0)
        assertEquals("bluez_sink.00_00_5E_00_53_A4.a2dp_sink", link.connect())
        shell.inputs = "3\t7\t12\tprotocol-native.c\ts16le 2ch 44100Hz\n"
        link.release()
        assertFalse(shell.ran.any { it.startsWith("bluetoothctl disconnect") })
        shell.inputs = ""
        link.release()
        assertTrue(shell.ran.contains("bluetoothctl disconnect 00:00:5E:00:53:A4"))
    }

    @Test
    fun `a speaker link is one the deck checks while it holds it, and present means the pulse sink exists`() =
        runBlocking {
            val shell = FakeShell()
            val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0)

            assertTrue(link.checkedWhileHeld)
            assertEquals(
                "bluez may say connected but there is no sink",
                LinkPresence.Gone,
                link.presence(),
            )
            link.connect()
            assertEquals(LinkPresence.Present, link.presence())
            shell.sinks = ""
            assertEquals("the sink going is the link going", LinkPresence.Gone, link.presence())
        }

    @Test
    fun `a pactl that does not answer is an unknown presence, never a gone one`() = runBlocking {
        val shell = FakeShell(sinks = "7\tbluez_sink.00_00_5E_00_53_A4.a2dp_sink\tx\n")
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0)
        shell.sinksAnswer = false

        val presence = link.presence()

        assertTrue(presence.toString(), presence is LinkPresence.Unknown)
        assertTrue((presence as LinkPresence.Unknown).why.isNotBlank())
        shell.sinksAnswer = true
        assertEquals(LinkPresence.Present, link.presence())
    }

    @Test
    fun `a speaker already linked is used and left linked, and one that never links says so`() = runBlocking {
        val shell = FakeShell(sinks = "7\tbluez_sink.00_00_5E_00_53_A4.a2dp_sink\tx\n")
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0)
        assertEquals("bluez_sink.00_00_5E_00_53_A4.a2dp_sink", link.connect())
        link.release()
        assertFalse(shell.ran.any { it.startsWith("bluetoothctl connect") || it.startsWith("bluetoothctl disconnect") })
        val off = FakeShell().apply { linksOnConnect = false }
        assertNull(BluezLink("00:00:5E:00:53:A4", off, pollMs = 0, tries = 2).connect())
    }

    @Test
    fun `a speaker that never links is not connected, and one switched on by hand says so`() = runBlocking {
        val off = FakeShell().apply { linksOnConnect = false }
        val link = BluezLink("00:00:5E:00:53:A4", off, pollMs = 0, tries = 2)
        assertNull(link.unreachable)

        link.connect()

        assertEquals(TroubleKind.NOT_CONNECTED, link.unreachable?.kind)
        val byHand = BluezLink("00:00:5E:00:53:A4", off, pollMs = 0, tries = 2, switchedOnByHand = true)
        byHand.connect()
        assertEquals(TroubleKind.SWITCH_ON, byHand.unreachable?.kind)
    }

    @Test
    fun `a link that works clears the reason, and says how long it waited for the sink`() = runBlocking {
        val shell = FakeShell()
        var now = 1_000L
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, clock = { now.also { now += 250 } })

        link.connect()

        assertNull(link.unreachable)
        assertTrue("waited ${link.sinkWaitMs}ms", link.sinkWaitMs >= 250)
    }

    @Test
    fun `a speaker that is kept awake stays linked when Totum is done, even if Totum linked it`() = runBlocking {
        val shell = FakeShell()
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, keepAwake = true)
        link.connect()

        link.release()

        assertFalse(shell.ran.any { it.startsWith("bluetoothctl disconnect") })
    }

    @Test
    fun `keeping awake relinks a dropped speaker, and says when it will not come back`() = runBlocking {
        val shell = FakeShell()
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, keepAwake = true)
        assertFalse(link.linked())

        assertEquals(Reconnect.LINKED, link.reconnect())

        assertTrue(link.linked())
        assertTrue(shell.ran.contains("bluetoothctl connect 00:00:5E:00:53:A4"))
        val off = FakeShell().apply { linksOnConnect = false }
        assertEquals(Reconnect.FAILED, BluezLink("00:00:5E:00:53:A4", off, pollMs = 0).reconnect())
        assertNull("a keep-awake retry must not change what a play is told", link.unreachable)
    }

    @Test
    fun `a reconnect that fails with Host is down says so, even though the command exited non-zero`() = runBlocking {
        val shell = object : Shell {
            override suspend fun run(args: List<String>): String? = if (args.firstOrNull() == "pactl") "" else null

            override suspend fun runKeepingFailure(args: List<String>): ShellOutcome =
                if (args.firstOrNull() == "bluetoothctl") {
                    ShellOutcome(null, "Failed to connect: org.bluez.Error.Failed\nconnect error: Host is down (112)")
                } else {
                    ShellOutcome(run(args))
                }
        }

        val answer = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, keepAwake = true).reconnect()

        assertEquals(Reconnect.HOST_DOWN, answer)
    }

    @Test
    fun `finding the same speakers again, minute after minute, is logged once`() = runBlocking {
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            val speakers = BluezSpeakers(FakeShell())

            repeat(5) { speakers.find() }

            assertEquals(1, logged.count { "found 1 speaker(s)" in it })
            assertEquals(1, logged.count { "is not a speaker" in it })
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }
    }

    @Test
    fun `the keep-awake signal is two seconds of the chosen source on the speaker's own sink`() = runBlocking {
        val shell = FakeShell(sinks = "7\tbluez_sink.00_00_5E_00_53_A4.a2dp_sink\tx\n")
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, keepAwake = true, mpv = "mpv")

        assertTrue(link.sendSignal(KeepAwakeSignal.SILENCE))

        val sent = shell.ran.last()
        assertTrue(sent, sent.startsWith("mpv "))
        assertTrue(sent, "--audio-device=pulse/bluez_sink.00_00_5E_00_53_A4.a2dp_sink" in sent)
        assertTrue(sent, "--length=2" in sent)
        assertTrue(sent, sent.endsWith("av://lavfi:anullsrc=channel_layout=stereo:sample_rate=44100"))
    }

    @Test
    fun `a speaker switched on by hand is off while it has no sink, and on once it links`() = runBlocking {
        val shell = FakeShell()
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, switchedOnByHand = true)
        assertTrue(link.switchedOnByHand)
        assertNull("not looked at yet, so nothing is claimed", link.power)

        link.look()
        assertEquals(TargetPower.ASLEEP, link.power)

        shell.sinks = "7\tbluez_sink.00_00_5E_00_53_A4.a2dp_sink\tx\n"
        link.look()
        assertEquals(TargetPower.ON, link.power)
    }

    @Test
    fun `a pactl that does not answer leaves a speaker switched on by hand looking as it did, never asleep`() =
        runBlocking {
            val shell = FakeShell(sinks = "7\tbluez_sink.00_00_5E_00_53_A4.a2dp_sink\tx\n")
            val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0, switchedOnByHand = true)
            shell.sinksAnswer = false

            link.look()
            assertNull("no answer yet and nothing known before, so nothing is claimed", link.power)

            shell.sinksAnswer = true
            link.look()
            assertEquals(TargetPower.ON, link.power)

            shell.sinksAnswer = false
            link.look()
            assertEquals("a failed pactl is not a speaker going to sleep", TargetPower.ON, link.power)

            shell.sinksAnswer = true
            shell.sinks = ""
            link.look()
            assertEquals(TargetPower.ASLEEP, link.power)

            shell.sinksAnswer = false
            link.look()
            assertEquals("a failed pactl is not a speaker waking either", TargetPower.ASLEEP, link.power)
        }

    @Test
    fun `a speaker Totum can link itself never claims to be off, and does not run a shell to look`() = runBlocking {
        val shell = FakeShell()
        val link = BluezLink("00:00:5E:00:53:A4", shell, pollMs = 0)

        link.look()

        assertFalse(link.switchedOnByHand)
        assertNull(link.power)
        assertTrue(shell.ran.isEmpty())
    }

    @Test
    fun `only the speakers named as switched on by hand carry the flag, by id or by name`() = runBlocking {
        val source = SpeakerSource(FakeShell(), java.io.File("."), switchedOnByHand = setOf("living room bar"))
        val other = SpeakerSource(FakeShell(), java.io.File("."), switchedOnByHand = setOf("00005e0053a4"))
        val none = SpeakerSource(FakeShell(), java.io.File("."))

        assertTrue(source.find(false).single().kit().link.switchedOnByHand)
        assertTrue(other.find(false).single().kit().link.switchedOnByHand)
        assertFalse(none.find(false).single().kit().link.switchedOnByHand)
    }
}
