package com.dewijones92.totum.support

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.platform.app.InstrumentationRegistry

/**
 * A bare player in a screen test, watched so that what goes wrong in it is said.
 *
 * On 2026-12-24 a rotation test failed with "Condition still not satisfied after 15000 ms". The player's decoders had
 * stopped before the phone was turned, and nothing said so: the test listened for the first frame and not for an error.
 *
 * Make it on the main thread, like the player.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class WatchedPlayer(val player: ExoPlayer) {

    @Volatile var firstFrame = false
        private set

    @Volatile var videoDecoder: String? = null
        private set

    /** Of the surface the picture is on, in pixels. 0 without one. */
    @Volatile var surfaceArea = 0
        private set

    @Volatile private var error: PlaybackException? = null

    @Volatile private var released = false

    init {
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long,
            ) {
                firstFrame = true
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                videoDecoder = decoderName
            }

            override fun onSurfaceSizeChanged(eventTime: AnalyticsListener.EventTime, width: Int, height: Int) {
                surfaceArea = maxOf(width, 0) * maxOf(height, 0)
            }

            override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
                // A release slower than half a second is reported as an error too, and is not one of the test's.
                if (!released) this@WatchedPlayer.error = error
            }
        })
    }

    /** Waits like [ComposeTestRule.waitUntil], stops at once on a player error, and says how the player was. */
    fun waitUntil(rule: ComposeTestRule, timeoutMs: Long, what: String, condition: () -> Boolean) {
        try {
            rule.waitUntil(timeoutMs) { error != null || condition() }
        } catch (late: ComposeTimeoutException) {
            throw AssertionError("no $what within ${timeoutMs}ms: ${describe()}", late)
        }
        assertNoError()
    }

    fun assertNoError() {
        error?.let { throw AssertionError("the player failed: ${it.errorCodeName}, ${it.message}", it) }
    }

    fun describe(): String {
        var now = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            now = "the player is ${stateName(player.playbackState)} at ${player.currentPosition}ms of " +
                "${player.duration}ms with ${player.totalBufferedDuration}ms buffered, " +
                "playWhenReady=${player.playWhenReady} suppressed=${player.playbackSuppressionReason}"
        }
        return "$now, video decoder=$videoDecoder, first frame=$firstFrame, surface=${surfaceArea}px, " +
            "error=${error?.let { "${it.errorCodeName}, ${it.message}" }}"
    }

    fun release() {
        released = true
        InstrumentationRegistry.getInstrumentation().runOnMainSync(player::release)
    }

    private fun stateName(state: Int): String = when (state) {
        Player.STATE_IDLE -> "idle"
        Player.STATE_BUFFERING -> "buffering"
        Player.STATE_READY -> "ready"
        Player.STATE_ENDED -> "ended"
        else -> "in state $state"
    }
}
