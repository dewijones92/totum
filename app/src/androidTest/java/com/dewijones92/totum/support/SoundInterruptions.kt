package com.dewijones92.totum.support

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals

/**
 * How long other sounds have held [player] back since this was made.
 *
 * Android gives a notification's sound the audio focus, and talk pauses for it. The app itself has a
 * reminder at 21:00 that rings every ten minutes until it is answered, so a test that times playback in
 * that hour could be held back for the 2.3 s of its sound and blame the player.
 *
 * Only that is counted. Buffering, a slow start and silence left in are the player's own time.
 */
class SoundInterruptions(private val player: Player) : Player.Listener, AutoCloseable {

    private var heldSince: Long? = null
    private var overMs = 0L

    val totalMs: Long get() = overMs + (heldSince?.let { SystemClock.elapsedRealtime() - it } ?: 0L)

    init {
        player.addListener(this)
        note(player.playbackSuppressionReason)
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = note(playbackSuppressionReason)

    private fun note(reason: Int) {
        overMs = totalMs
        heldSince = SystemClock.elapsedRealtime()
            .takeIf { reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS }
    }

    override fun close() = player.removeListener(this)
}

/**
 * Holds the audio focus just as the system does while a notification sounds, for [forMs] after the player has [heard]
 * it. On a slow machine that takes a while: the player deals with nothing else for as long as its output is not full.
 */
suspend fun soundANotification(context: Context, forMs: Long, heard: suspend () -> Unit) {
    val audio = context.getSystemService(AudioManager::class.java)
    val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    assertEquals(
        "the audio focus was refused",
        AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
        audio.requestAudioFocus(request),
    )
    try {
        heard()
        delay(forMs)
    } finally {
        audio.abandonAudioFocusRequest(request)
    }
}
