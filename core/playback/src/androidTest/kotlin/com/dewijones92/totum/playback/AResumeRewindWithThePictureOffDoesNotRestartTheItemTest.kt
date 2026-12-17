package com.dewijones92.totum.playback

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
@RunWith(AndroidJUnit4::class)
class AResumeRewindWithThePictureOffDoesNotRestartTheItemTest {

    private data class Jump(val fromMs: Long, val toMs: Long, val reason: Int)

    private class Landing(
        val landedMs: Long,
        val pictureSelected: Boolean,
        val subtitleSelected: Boolean,
        val jumps: List<Jump>,
    ) {
        override fun toString() =
            "landed at ${landedMs}ms, pictureSelected=$pictureSelected subtitleSelected=$subtitleSelected, " +
                "jumps $jumps"
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val main = Handler(Looper.getMainLooper())

    private fun <T> onMain(block: () -> T): T {
        val result = AtomicReference<T>()
        val done = CountDownLatch(1)
        main.post {
            result.set(block())
            done.countDown()
        }
        done.await(MAIN_WAIT_S, TimeUnit.SECONDS)
        return result.get()
    }

    private fun copied(asset: String): Uri = Uri.fromFile(
        File(instrumentation.targetContext.cacheDir, asset).also { out ->
            instrumentation.context.assets.open(asset).use { input -> out.outputStream().use(input::copyTo) }
        },
    )

    private fun subtitles(): Uri = Uri.fromFile(
        File(instrumentation.targetContext.cacheDir, "picture-off.vtt").apply { writeBytes(VTT) },
    )

    private fun start(jumps: MutableList<Jump>): ExoPlayer {
        val context = instrumentation.targetContext
        val subtitle = MediaItem.SubtitleConfiguration.Builder(subtitles())
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage("en")
            .build()
        val extras = Bundle().apply { putString(EXTRA_AUDIO_URL, copied(SOUND).toString()) }
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(MergingAudioVideoFactory(DefaultMediaSourceFactory(context)))
            .build()
            .apply {
                addListener(
                    object : Player.Listener {
                        override fun onPositionDiscontinuity(
                            oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo,
                            reason: Int,
                        ) {
                            jumps += Jump(oldPosition.positionMs, newPosition.positionMs, reason)
                        }
                    },
                )
                setMediaItem(
                    MediaItem.Builder()
                        .setUri(copied(PICTURE))
                        .setSubtitleConfigurations(listOf(subtitle))
                        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(extras).build())
                        .build(),
                )
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage("en")
                    .build()
                prepare()
                play()
            }
    }

    private fun waitFor(timeoutMs: Long, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!onMain(done) && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
    }

    private fun landing(seek: ExoPlayer.() -> Unit): Landing {
        val jumps = Collections.synchronizedList(mutableListOf<Jump>())
        val player = onMain { start(jumps) }
        waitFor(PLAY_WAIT_MS) { player.currentPosition >= PLAYED_TO_MS }
        onMain {
            player.pause()
            VideoTrackSwitch.set(player, disabled = true)
        }
        waitFor(TRACKS_WAIT_MS) { !player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) }
        val pictureSelected = onMain { player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) }
        val subtitleSelected = onMain { player.currentTracks.isTypeSelected(C.TRACK_TYPE_TEXT) }
        jumps.clear()
        onMain { player.seek() }
        Thread.sleep(SETTLE_MS)
        waitFor(READY_WAIT_MS) { player.playbackState == Player.STATE_READY }
        val landed = onMain { player.currentPosition }
        onMain { player.release() }
        return Landing(landed, pictureSelected, subtitleSelected, jumps.toList()).also {
            android.util.Log.i("dewidebug", "picture-off rewind: $it")
        }
    }

    @Test
    fun withThePictureOffAKeyframeSeekLandsAtTheStart() {
        val run = landing { seekWith(SeekParameters.PREVIOUS_SYNC, TARGET_MS) }

        assertTrue(
            "the control must reproduce the bug, or the test below proves nothing: $run",
            !run.pictureSelected && run.subtitleSelected && run.landedMs < AT_THE_START_MS,
        )
    }

    @Test
    fun withThePictureOffTheResumeRewindLandsWhereItAimed() {
        val run = landing { rewindToKeyframeBefore(TARGET_MS) }

        assertTrue("the picture is off and the subtitle on, as on the phone: $run", !run.pictureSelected)
        assertTrue("the subtitle is on, as on the phone: $run", run.subtitleSelected)
        assertTrue("the rewind must land at ${TARGET_MS}ms: $run", run.landedMs in TARGET_MS..TARGET_MS + SLACK_MS)
    }

    private companion object {
        const val PICTURE = "keyframes-every-5s-picture-only.mp4"
        const val SOUND = "keyframes-every-5s-sound-only.m4a"
        val VTT = "WEBVTT\n\n00:00:00.000 --> 00:00:20.000\nA placeholder caption\n".toByteArray()
        const val PLAYED_TO_MS = 12_000L
        const val TARGET_MS = 8_000L
        const val AT_THE_START_MS = 1_000L
        const val SLACK_MS = 300L
        const val PLAY_WAIT_MS = 30_000L
        const val TRACKS_WAIT_MS = 5_000L
        const val SETTLE_MS = 500L
        const val READY_WAIT_MS = 15_000L
        const val POLL_MS = 200L
        const val MAIN_WAIT_S = 5L
    }
}
