package com.dewijones92.totum.targets

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.targets.OnDevice
import com.dewijones92.totum.data.targets.OnDeviceState
import com.dewijones92.totum.data.targets.PlayOn
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.deviceStateWords
import com.dewijones92.totum.ui.common.reachedWords
import com.dewijones92.totum.ui.common.remoteHeadingWords
import com.dewijones92.totum.ui.common.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMarksTest {

    private val lg = Target("lg-tv", "LG TV", TargetKind.TV)
    private val bar = Target("bar", "Soundbar", TargetKind.SPEAKER)
    private val atHome = listOf(PlayOnOption(PlayOn.phone), PlayOnOption(lg), PlayOnOption(bar))
    private val colours = mapOf("phone" to 0xFFFF8A3DL, "lg-tv" to 0xFF0089B0L, "bar" to 0xFF7B3FE4L)

    private fun playing(target: Target) = OnDevice(target, OnDeviceState.PLAYING, 0)

    private fun marks(
        onDevices: Map<String, OnDevice> = emptyMap(),
        options: List<PlayOnOption> = atHome,
        colours: Map<String, Long> = this.colours,
        phone: PhoneNow? = null,
        played: Map<String, PlayedOn> = emptyMap(),
    ) = DeviceMarkRules.marks(onDevices, options, colours, phone, played)

    @Test
    fun `the item on this phone and the item on a device each wear that device's colour`() {
        val marks = marks(mapOf("b" to playing(lg)), phone = PhoneNow("a", playing = true))

        assertEquals(DeviceMark("phone", "📱 This phone", 0xFFFF8A3DL), marks["a"])
        assertEquals(DeviceMark("lg-tv", "📺 LG TV", 0xFF0089B0L), marks["b"])
    }

    @Test
    fun `an item playing on a device is that device's even when this phone also has it`() {
        val marks = marks(mapOf("a" to playing(bar)), phone = PhoneNow("a", playing = true))

        assertEquals("bar", marks.getValue("a").deviceId)
    }

    @Test
    fun `an item paused on a device never outranks the phone playing it`() {
        val paused = OnDevice(bar, OnDeviceState.PAUSED, 2_470_000)

        val marks = marks(mapOf("a" to paused), phone = PhoneNow("a", playing = true))

        assertEquals("phone", marks.getValue("a").deviceId)
    }

    @Test
    fun `with only this phone on offer nothing live is marked, since there is nothing to tell apart`() {
        val marks = marks(options = listOf(PlayOnOption(PlayOn.phone)), phone = PhoneNow("a", playing = true))

        assertTrue(marks.isEmpty())
    }

    @Test
    fun `a mark, a picker dot and a chip read one colour per device through the one rule`() {
        val marks = marks(mapOf("b" to playing(lg), "c" to playing(bar)), phone = PhoneNow("a", true))

        assertEquals(TargetColours.of(colours, "phone"), marks.getValue("a").colour)
        assertEquals(TargetColours.of(colours, "lg-tv"), marks.getValue("b").colour)
        assertEquals(TargetColours.of(colours, "bar"), marks.getValue("c").colour)
    }

    @Test
    fun `a device with no colour yet gets the phone's tangerine rather than none`() {
        val marks = marks(mapOf("b" to playing(lg)), colours = emptyMap())

        assertEquals(TargetColours.PHONE, marks.getValue("b").colour)
    }

    @Test
    fun `an item played earlier on a device wears that device's colour as played`() {
        val marks = marks(played = mapOf("h" to PlayedOn("lg-tv", "📺 LG TV")))

        assertEquals(DeviceMark("lg-tv", "📺 LG TV", 0xFF0089B0L, DeviceMarkState.PLAYED), marks["h"])
    }

    @Test
    fun `where it was played shows even when this phone is the only device on offer`() {
        val marks = marks(
            options = listOf(PlayOnOption(PlayOn.phone)),
            played = mapOf("h" to PlayedOn("lg-tv", "📺 LG TV")),
        )

        assertEquals(DeviceMarkState.PLAYED, marks.getValue("h").state)
    }

    @Test
    fun `an item playing now says so rather than where it was played`() {
        val marks = marks(
            mapOf("h" to playing(bar)),
            played = mapOf("h" to PlayedOn("lg-tv", "📺 LG TV")),
        )

        assertEquals(DeviceMarkState.PLAYING, marks.getValue("h").state)
        assertEquals("bar", marks.getValue("h").deviceId)
    }

    @Test
    fun `an older record with no device shows nothing`() {
        assertNull(marks(played = emptyMap())["old"])
    }

    @Test
    fun `a paused device keeps where it stopped, and a starting one has no place yet`() {
        val paused = OnDevice(bar, OnDeviceState.PAUSED, 2_470_000)
        val starting = OnDevice(lg, OnDeviceState.STARTING, 0)

        val marks = marks(mapOf("p" to paused, "s" to starting))

        assertEquals(DeviceMarkState.PAUSED, marks.getValue("p").state)
        assertEquals(2_470_000L, marks.getValue("p").positionMs)
        assertEquals(DeviceMarkState.STARTING, marks.getValue("s").state)
    }

    @Test
    fun `the words say what is happening, where, and for a pause how far in`() {
        val tv = DeviceMark("lg-tv", "📺 LG TV", 0)
        val speaker = DeviceMark("bar", "🔊 Soundbar", 0, DeviceMarkState.PAUSED, positionMs = 2_470_000)

        assertEquals("▶️ Playing on LG TV", tv.words())
        assertEquals("⏳ Starting on LG TV", tv.copy(state = DeviceMarkState.STARTING).words())
        assertEquals("⏸️ Paused at 41:10 on Soundbar", speaker.words())
        assertEquals("⏸️ Paused on Soundbar", speaker.copy(positionMs = 0).words())
        assertEquals("📺 Played on LG TV", tv.copy(state = DeviceMarkState.PLAYED).words())
        assertEquals("🔊 Reached 41:10 on Soundbar", NotedPlace(2_470_000, from = "🔊 Soundbar").reachedWords())
    }

    @Test
    fun `the remote heading, the progress strip and the tile use the badge's own words for the same fact`() {
        val bar = DeviceMark("bar", "🔊 Soundbar", 0, DeviceMarkState.PAUSED, positionMs = 2_470_000)

        DeviceMarkState.entries.forEach { state ->
            val mark = bar.copy(state = state)
            assertEquals(mark.words(), deviceStateWords(state, "Soundbar", 2_470_000, playedGlyph = "🔊"))
        }
        assertEquals("⏸️ Paused at 2:05 on LG TV", deviceStateWords(DeviceMarkState.PAUSED, "LG TV", 125_000))
        assertEquals("⏳ Starting on Living room", deviceStateWords(DeviceMarkState.STARTING, "Living room"))
    }

    @Test
    fun `the remote heading says starting while the deck is starting, not paused`() {
        val episode = PlayableItem(
            MediaItem(MediaItemId("a"), SourceId("feed"), "Episode", publishedAt = null, duration = null),
            PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/a.mp3")),
        )
        val entry = TargetEntry(episode.toBackup())
        val starting = TargetState(lg, entries = listOf(entry), at = 0, playing = false, starting = true)

        assertEquals("⏳ Starting on LG TV", remoteHeadingWords(starting, "idle"))
        assertEquals("⏳ Starting on LG TV", remoteHeadingWords(starting.copy(playing = true), "idle"))
        assertEquals("⏸️ Paused on LG TV", remoteHeadingWords(starting.copy(starting = false), "idle"))
        assertEquals(
            "▶️ Playing on LG TV",
            remoteHeadingWords(starting.copy(starting = false, playing = true), "idle"),
        )
        assertEquals("idle", remoteHeadingWords(TargetState(lg, starting = true), "idle"))
    }

    @Test
    fun `no string resource words a device state a second way`() {
        val resources = java.io.File("src/main/res/values").listFiles { f -> f.extension == "xml" }.orEmpty()
        val phrases = listOf("Starting on %", "Playing on %", "Paused on %", "Paused at %")
        resources.forEach { file ->
            val text = file.readText()
            phrases.forEach { phrase ->
                assertTrue("${file.name} words a device state ($phrase): use deviceStateWords", phrase !in text)
            }
        }
    }

    @Test
    fun `a play here is called by what this device is now, whatever its label said when it was written`() {
        val mark = DeviceMark("phone", "📱 This phone", 0, DeviceMarkState.PLAYED)

        assertEquals("📱 Played on this phone", mark.words())
        try {
            DeviceWord.word = "tablet"
            assertEquals("📱 Played on this tablet", mark.words())
        } finally {
            DeviceWord.word = DeviceWord.PHONE
        }
    }

    @Test
    fun `a phone that has stopped on an item marks it paused`() {
        val marks = marks(phone = PhoneNow("a", playing = false))

        assertEquals(DeviceMarkState.PAUSED, marks.getValue("a").state)
    }

    @Test
    fun `an item cast to a nearby device names that device in this phone's colour, even with nothing at home`() {
        val alone = listOf(PlayOnOption(PlayOn.phone))

        val playing = marks(options = alone, phone = PhoneNow("a", playing = true, castTo = "Living Room"))
        val starting = marks(options = alone, phone = PhoneNow("a", false, castTo = "Living Room", starting = true))

        assertEquals("▶️ Playing on Living Room", playing.getValue("a").words())
        assertEquals(colours["phone"], playing.getValue("a").colour)
        assertEquals("⏳ Starting on Living Room", starting.getValue("a").words())
    }

    @Test
    fun `what the player says of the device it plays on reaches the mark, named or not`() {
        val here = PlaybackState(
            itemId = MediaItemId("a"),
            title = "A film",
            artist = null,
            artworkUrl = null,
            isPlaying = true,
            positionMs = 0,
            durationMs = null,
            speed = 1f,
        )

        assertNull(here.phoneNow()?.castTo)
        assertEquals("Living Room", here.copy(onCastDevice = true, castDeviceName = "Living Room").phoneNow()?.castTo)
        assertEquals("the TV", here.copy(onCastDevice = true).phoneNow()?.castTo)
    }

    @Test
    fun `an item played earlier on a nearby device says so in this phone's colour`() {
        val marks = marks(played = mapOf("h" to PlayedOn(CAST_DEVICE_ID, "📺 Living Room")))

        assertEquals("📺 Played on Living Room", marks.getValue("h").words())
        assertEquals(colours["phone"], marks.getValue("h").colour)
    }
}
