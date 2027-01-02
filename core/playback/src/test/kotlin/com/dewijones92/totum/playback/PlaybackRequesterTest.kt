package com.dewijones92.totum.playback

import androidx.media3.common.Player
import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRequesterTest {

    @Test
    fun `formatRequesterStack skips VMStack and obfuscated requester frames and keeps 8 callers`() {
        val frames = arrayOf(
            StackTraceElement("dalvik.system.VMStack", "getThreadStackTrace", "VMStack.java", -2),
            StackTraceElement("java.lang.Thread", "getStackTrace", "Thread.java", 1841),
            StackTraceElement("ah9", "a", "PlaybackRequester.kt", 4),
            StackTraceElement("ux6", "O", "Media3PlaybackController.kt", 0),
            StackTraceElement("ux6\$a", "invoke", "Media3PlaybackController.kt", 12),
            StackTraceElement("com.example.ui.MiniPlayerBar", "onClick", "MiniPlayerBar.kt", 205),
            StackTraceElement("androidx.compose.ui.ClickNode", "dispatch", "ClickNode.kt", 90),
            StackTraceElement("androidx.compose.ui.Input", "process", "Input.kt", 42),
            StackTraceElement("android.view.View", "dispatchTouchEvent", "View.java", 1500),
            StackTraceElement("android.view.ViewGroup", "dispatchTouchEvent", "ViewGroup.java", 900),
            StackTraceElement("android.view.Window", "superDispatchTouchEvent", "Window.java", 100),
            StackTraceElement("android.app.Activity", "dispatchTouchEvent", "Activity.java", 50),
            StackTraceElement("android.os.Handler", "dispatchMessage", "Handler.java", 106),
            StackTraceElement("android.os.Looper", "loopOnce", "Looper.java", 201),
        )

        val formatted = formatRequesterStack(frames, "ux6")
        val parts = formatted.split(" <- ")

        assertEquals(8, parts.size)
        assertEquals("com.example.ui.MiniPlayerBar.onClick:205", parts.first())
        assertEquals("android.os.Handler.dispatchMessage:106", parts.last())
        assertFalse(formatted, formatted.contains("VMStack"))
        assertFalse(formatted, formatted.contains("ah9"))
        assertFalse(formatted, formatted.contains("ux6"))
    }

    @Test
    fun `requestedFrom captures live caller frames and skips PlaybackRequester`() {
        val trace = requestedFrom()

        assertTrue(trace, trace.contains("PlaybackRequesterTest"))
        assertFalse(trace, trace.contains("PlaybackRequesterKt"))
    }

    @Test
    fun `shouldPauseOnToggle never pauses an idle or ended player even when playWhenReady is true`() {
        assertFalse(shouldPauseOnToggle(playWhenReady = true, playbackState = Player.STATE_IDLE, waitsHere = false))
        assertFalse(shouldPauseOnToggle(playWhenReady = true, playbackState = Player.STATE_ENDED, waitsHere = false))
        assertFalse(shouldPauseOnToggle(playWhenReady = true, playbackState = Player.STATE_READY, waitsHere = true))
        assertFalse(shouldPauseOnToggle(playWhenReady = false, playbackState = Player.STATE_READY, waitsHere = false))
        assertTrue(shouldPauseOnToggle(playWhenReady = true, playbackState = Player.STATE_READY, waitsHere = false))
        assertTrue(
            shouldPauseOnToggle(playWhenReady = true, playbackState = Player.STATE_BUFFERING, waitsHere = false),
        )
    }

    @Test
    fun `showsPause reflects playback intent during recovery and clears when ended or paused`() {
        val base = PlaybackState(
            itemId = MediaItemId("ep1"),
            title = "Episode",
            artist = null,
            artworkUrl = null,
            isPlaying = false,
            positionMs = 1_000L,
            durationMs = 60_000L,
            speed = 1f,
            wantsToPlay = false,
        )

        assertFalse(base.showsPause())
        assertTrue(base.copy(wantsToPlay = true).showsPause())
        assertTrue(base.copy(isBuffering = true, wantsToPlay = true).showsPause())
        assertTrue(base.copy(isPlaying = true, wantsToPlay = true).showsPause())
        assertFalse(base.copy(wantsToPlay = true, hasEnded = true).showsPause())
    }
}
