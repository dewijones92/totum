package com.dewijones92.totum.domain

import com.dewijones92.totum.common.Carries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class HowMuchASoundCanWeighTest {

    @Test
    fun `the film of the report is far too big, and the best sound YouTube has is not`() {
        val atMost = SoundSize.atMost(43.minutes, carries = null)

        assertTrue("$atMost", 1_050_000_000 > atMost * 5)
        assertTrue("$atMost", 43 * 60 * 260_000L / 8 < atMost)
    }

    @Test
    fun `a sound the site calls sound may be lossless`() {
        val wav = 43 * 60 * 44_100L * 2 * 2

        assertTrue(wav < SoundSize.atMost(43.minutes, Carries.SOUND))
        assertTrue(wav > SoundSize.atMost(43.minutes, Carries.FILM))
    }

    @Test
    fun `something very short has room, and a length nobody knows is taken for two hours`() {
        assertEquals(20_000_000 + 40_000L, SoundSize.atMost(1.seconds, null))
        assertEquals(SoundSize.atMost(2.hours, null), SoundSize.atMost(null, null))
    }

    @Test
    fun `the two new reasons are read back from their words after a restart`() {
        val none = DownloadState.Failed("🎧 yt-dlp says $NO_SOUND_BY_ITSELF (it was offered 3 films)")
        val tooBig = DownloadState.Failed("🎬 There was only the whole film, 1.05 GB, $NOT_FETCHED_BY_ITSELF")
        val before = DownloadState.Failed("🎬 Only a film of 1.05 GB was to be had, so it is not fetched by itself")

        assertEquals(DownloadFailureCause.NO_SOUND_BY_ITSELF, none.cause)
        assertEquals(DownloadFailureCause.TOO_BIG_FOR_SOUND, tooBig.cause)
        assertEquals("a row that failed before the update", DownloadFailureCause.TOO_BIG_FOR_SOUND, before.cause)
        assertTrue(none.deservesAnotherRoute && tooBig.deservesAnotherRoute)
    }
}
