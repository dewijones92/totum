package com.dewijones92.totum.tv

import android.media.AudioManager
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheTvsVolumeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private val volume = TvVolume(context)
    private val players = List(2) { onMain { ExoPlayer.Builder(context).build() } }

    @Before
    fun someVolume() {
        assumeFalse("this TV has no volume of its own", audio.isVolumeFixed)
        turnAtTheTv(most / 2)
    }

    @After
    fun close() {
        onMain {
            volume.set(WHOLE)
            players.forEach { it.release() }
        }
        turnAtTheTv(before)
    }

    private fun turnAtTheTv(step: Int) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)

    private fun heard(player: ExoPlayer): Float =
        onMain { player.volume } * audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    @Test
    fun silenceIsSilentOnThisPlayerAndOnTheNextUntilItIsSetAgain() {
        onMain {
            volume.applyTo(players[0])
            volume.set(0)
        }
        assertEquals(0f, heard(players[0]), 0f)
        assertEquals(0, volume.percent())

        onMain { volume.applyTo(players[1]) }
        assertEquals(0f, heard(players[1]), 0f)

        onMain { volume.set(WHOLE) }
        assertEquals(most.toFloat(), heard(players[1]), 0f)
        assertEquals(WHOLE, volume.percent())
    }

    @Test
    fun turnedUpAtTheTvThereIsSoundAgain() {
        onMain {
            volume.applyTo(players[0])
            volume.set(0)
        }

        turnAtTheTv(most)

        assertEquals(WHOLE, volume.percent())
        eventually("the player is heard again") { heard(players[0]) == most.toFloat() }
    }

    @Test
    fun volumeUpEndsTheSilenceAlsoOnATvThatWasAtItsLoudest() {
        turnAtTheTv(most)
        onMain {
            volume.applyTo(players[0])
            volume.set(0)
        }
        assertEquals(0f, heard(players[0]), 0f)
        assertEquals(0, volume.percent())

        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)

        eventually("the player is heard again") { heard(players[0]) > 0f }
    }

    private companion object {
        const val WHOLE = 100
    }
}
