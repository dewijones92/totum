package com.dewijones92.totum.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Vitals
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WhoPausedIsInTheTrailTest {

    private var wantsToPlay = true
    private var suppression = Player.PLAYBACK_SUPPRESSION_REASON_NONE

    private val player = stubPlayer { method, _ ->
        when (method) {
            "getCurrentMediaItem" -> MediaItem.Builder().setMediaId("episode-1").build()
            "getCurrentPosition" -> 61_000L
            "getPlayWhenReady" -> wantsToPlay
            "getPlaybackState" -> Player.STATE_READY
            "getPlaybackSuppressionReason" -> suppression
            else -> Unanswered
        }
    }
    private val diagnostics = PlaybackDiagnostics(player = { player })

    @Before
    fun reset() {
        Vitals.clear()
        Breadcrumbs.clear()
    }

    @After
    fun tidy() = reset()

    private fun trail() = Breadcrumbs.snapshot().map { it.message }

    private fun pausedBy(reason: Int): String {
        wantsToPlay = false
        diagnostics.onPlayWhenReadyChanged(false, reason)
        diagnostics.onIsPlayingChanged(false)
        return trail().last()
    }

    @Test
    fun `the line that says it paused says who paused it, and where`() {
        val focus = pausedBy(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        assertTrue(focus, focus.startsWith("paused") && "another app" in focus && "61000ms" in focus)

        val unplugged = pausedBy(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        assertTrue(unplugged, "headphones" in unplugged)

        val headset = pausedBy(Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
        assertTrue(headset, "Bluetooth" in headset)
    }

    @Test
    fun `no two causes read the same, and one Media3 adds later still shows its number`() {
        val causes = listOf(
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE,
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM,
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG,
        )

        assertEquals(causes.size, causes.map(::pausedBy).toSet().size)
        val unheardOf = pausedBy(99)
        assertTrue(unheardOf, "99" in unheardOf)
    }

    @Test
    fun `another app borrowing the sound is not called a pause`() {
        suppression = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        diagnostics.onPlaybackSuppressionReasonChanged(suppression)
        diagnostics.onIsPlayingChanged(false)

        val line = trail().last()
        assertFalse(line, line.startsWith("paused"))
        assertTrue(line, "another app holds audio focus" in line)
        assertTrue(Vitals.snapshot()["playback.lastSuppression"].orEmpty().contains("61000ms"))
    }

    @Test
    fun `a report carries who last changed it, and how often each was asked`() {
        pausedBy(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        diagnostics.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
        pausedBy(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)

        val vitals = Vitals.snapshot()
        assertEquals("2", vitals["playback.pauseRequests"])
        assertEquals("1", vitals["playback.playRequests"])
        assertTrue("headphones" in vitals["playback.lastPlayWhenReadyChange"].orEmpty())
    }

    @Test
    fun `a pause from before the app was listening admits it does not know`() {
        wantsToPlay = false
        diagnostics.onIsPlayingChanged(false)

        assertTrue(trail().last(), "no request seen" in trail().last())
    }
}
