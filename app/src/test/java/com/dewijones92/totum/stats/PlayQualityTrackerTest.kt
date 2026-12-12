package com.dewijones92.totum.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQualityTrackerTest {

    private var mono = 10_000L
    private var wall = 1_700_000_000_000L
    private val recorded = mutableListOf<StatEvent.PlayQuality>()
    private val pictures = PlayedPictures()

    private val tracker = PlayQualityTracker(
        record = { recorded += it },
        pictureOf = pictures::of,
        wallClockMs = { wall },
        monotonicMs = { mono },
    )

    private fun after(ms: Long, sight: PlaySight?) {
        mono += ms
        wall += ms
        tracker.observe(sight)
    }

    private fun sight(
        item: String = "abcdefghijk",
        wants: Boolean = true,
        playing: Boolean = false,
        buffering: Boolean = false,
    ) = PlaySight(item, wants, playing, buffering)

    @Test
    fun `the time to start is from first wanting to play to first moving`() {
        after(0, sight(buffering = true))
        after(2_500, sight(playing = true))
        tracker.finish("test")

        assertEquals(2_500L, recorded.single().startMs)
        assertEquals(0, recorded.single().stalls)
    }

    @Test
    fun `a stall after the start counts once and its buffering time is added up`() {
        after(0, sight(buffering = true))
        after(1_000, sight(playing = true))
        after(5_000, sight(buffering = true))
        after(4_000, sight(buffering = true))
        after(3_000, sight(playing = true))
        tracker.finish("test")

        val play = recorded.single()
        assertEquals(1, play.stalls)
        assertEquals(7_000L, play.bufferingMs)
    }

    @Test
    fun `buffering before the first sound is the start, not a stall`() {
        after(0, sight(buffering = true))
        after(6_000, sight(buffering = true))
        after(1_000, sight(playing = true))
        tracker.finish("test")

        val play = recorded.single()
        assertEquals(7_000L, play.startMs)
        assertEquals(0, play.stalls)
        assertEquals(0L, play.bufferingMs)
    }

    @Test
    fun `a pause while buffering is not a stall and ends the buffering span`() {
        after(0, sight(playing = true))
        after(1_000, sight(buffering = true))
        after(2_000, sight(wants = false, buffering = true))
        after(60_000, sight(wants = false, buffering = true))
        tracker.finish("test")

        val play = recorded.single()
        assertEquals(1, play.stalls)
        assertEquals(2_000L, play.bufferingMs)
    }

    @Test
    fun `a play that never started is still recorded, with no start time`() {
        after(0, sight(buffering = true))
        after(30_000, sight(item = "zzzzzzzzzzz", buffering = true))

        val first = recorded.single()
        assertEquals("abcdefghijk", first.itemId)
        assertNull(first.startMs)
    }

    @Test
    fun `an item that is loaded but not wanted is not a play`() {
        after(0, sight(wants = false))
        after(1_000, null)

        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `pausing before the first sound restarts the clock for the start time`() {
        after(0, sight(buffering = true))
        after(1_000, sight(wants = false, buffering = true))
        after(50_000, sight(buffering = true))
        after(1_500, sight(playing = true))
        tracker.finish("test")

        assertEquals(1_500L, recorded.single().startMs)
    }

    @Test
    fun `the picture the launcher chose is attached, with what was remembered`() {
        pictures.note("abcdefghijk", played = 720, remembered = 1080)

        after(0, sight(playing = true))
        after(1_000, null)

        val play = recorded.single()
        assertEquals(720, play.playedHeight)
        assertEquals(1080, play.rememberedHeight)
    }

    @Test
    fun `an item with no chosen picture records no heights`() {
        after(0, sight(playing = true))
        after(1_000, null)

        assertNull(recorded.single().playedHeight)
        assertNull(recorded.single().rememberedHeight)
    }

    @Test
    fun `the play is dated from when it began, and each play is recorded once`() {
        val began = wall
        after(0, sight(playing = true))
        after(9_000, sight(item = "other0000000", playing = true))
        after(1_000, null)

        assertEquals(listOf("abcdefghijk", "other0000000"), recorded.map { it.itemId })
        assertEquals(began, recorded.first().at)
    }

    @Test
    fun `the remembered pictures are a bounded list`() {
        repeat(50) { pictures.note("item$it", 480, 480) }

        assertNull(pictures.of("item0"))
        assertEquals(PlayedPicture(480, 480), pictures.of("item49"))
    }
}
