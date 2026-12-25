package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.sponsorblock.SponsorBlockSegmentSource
import com.dewijones92.totum.domain.SkipCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TargetStateWireTest {

    private val mic = Target("mic", "Soundmic", TargetKind.SPEAKER)

    @Test
    fun `the speaker's own volume and keep-awake state travel with the target's state`() {
        val state = TargetState(mic, volume = 40, volumeMode = VolumeMode.HARDWARE, keepAwake = KeepAwake.KEPT)

        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), state)
        )

        assertEquals(VolumeMode.HARDWARE, back.volumeMode)
        assertEquals(KeepAwake.KEPT, back.keepAwake)
    }

    @Test
    fun `a state from a Pi that does not know them reads as neither`() {
        val old = """{"target":{"id":"mic","label":"Soundmic","kind":"SPEAKER"},"volume":40}"""

        val state = TargetsJson.decodeFromString(TargetState.serializer(), old)

        assertNull(state.volumeMode)
        assertNull(state.keepAwake)
        assertEquals(40, state.volume)
    }

    @Test
    fun `the address to open in a browser travels with the list, and an older Pi's list has none`() {
        val answer = TargetsAnswer(listOf(TargetState(mic)), browserAddress = "192.168.0.5:8771")

        val back = TargetsJson.decodeFromString(
            TargetsAnswer.serializer(),
            TargetsJson.encodeToString(TargetsAnswer.serializer(), answer)
        )
        val old = TargetsJson.decodeFromString(
            TargetsAnswer.serializer(),
            """{"targets":[{"target":{"id":"mic","label":"Soundmic","kind":"SPEAKER"}}]}"""
        )

        assertEquals("192.168.0.5:8771", back.browserAddress)
        assertNull(old.browserAddress)
        assertEquals(1, old.targets.size)
    }

    @Test
    fun `whether a speaker is switched on by hand travels with its state, and an older Pi reads as not`() {
        val byHand = TargetState(mic, power = TargetPower.ASLEEP, switchedOnByHand = true)

        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), byHand)
        )
        val old = TargetsJson.decodeFromString(
            TargetState.serializer(),
            """{"target":{"id":"mic","label":"Soundmic","kind":"SPEAKER"},"power":"ASLEEP"}"""
        )

        assertEquals(true, back.switchedOnByHand)
        assertEquals(false, old.switchedOnByHand)
    }

    @Test
    fun `the segments a Pi skips travel with the state, and an older Pi's state has none`() {
        val told = TargetSkips(
            listOf("sponsor"),
            listOf(TargetSegment(10_000, 20_000, "sponsor")),
            TargetSkipped(10_200, 20_000, 1, "sponsor"),
        )

        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), TargetState(mic, skips = told))
        )
        val quiet = TargetsJson.encodeToString(TargetState.serializer(), TargetState(mic))

        assertEquals(told, back.skips)
        assertFalse("nothing to say adds nothing to the wire: $quiet", "skips" in quiet)
        assertNull(TargetsJson.decodeFromString(TargetState.serializer(), quiet).skips)
    }

    @Test
    fun `the times of the last start travel with the state, and an older Pi's state has none`() {
        val times = TargetStartTimes("aaaaaaaaaaa", 5_000, 100, 200, 50, 300, 250, 400, 950, 600)

        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), TargetState(mic, lastStart = times))
        )
        val quiet = TargetsJson.encodeToString(TargetState.serializer(), TargetState(mic))

        assertEquals(times, back.lastStart)
        assertFalse("nothing to say adds nothing to the wire: $quiet", "lastStart" in quiet)
        assertNull(TargetsJson.decodeFromString(TargetState.serializer(), quiet).lastStart)
    }

    @Test
    fun `where items start travels beside the entries, and an older Pi's state has none`() {
        val told = TargetState(mic, startsAt = mapOf("b" to 720_000), carriedOn = CarriedOn("a", 60_000, "Phone"))

        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), told)
        )
        val quiet = TargetsJson.encodeToString(TargetState.serializer(), TargetState(mic))

        assertEquals(told, back)
        assertFalse("nothing to say adds nothing to the wire: $quiet", "startsAt" in quiet || "carriedOn" in quiet)
        assertEquals(emptyMap<String, Long>(), TargetsJson.decodeFromString(TargetState.serializer(), quiet).startsAt)
    }

    @Test
    fun `an older phone that names no categories gets the default ones, and none chosen means none`() {
        val old = TargetsJson.decodeFromString(
            TargetQueueRequest.serializer(),
            """{"items":[],"mode":"PLAY"}"""
        )

        assertNull(old.skipCategories)
        assertEquals(SponsorBlockSegmentSource.DEFAULT_CATEGORIES, skipCategoriesAsked(old.skipCategories))
        assertEquals(emptySet<SkipCategory>(), skipCategoriesAsked(emptyList()))
        assertEquals(setOf(SkipCategory.INTRO), skipCategoriesAsked(listOf("intro", "a-newer-one")))
        assertEquals(listOf("filler", "sponsor"), setOf(SkipCategory.SPONSOR, SkipCategory.FILLER).toWire())
    }
}
