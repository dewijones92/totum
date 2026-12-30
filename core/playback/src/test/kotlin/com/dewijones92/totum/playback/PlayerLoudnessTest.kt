package com.dewijones92.totum.playback

import com.dewijones92.totum.playback.PlayerLoudness.Companion.FULL
import com.dewijones92.totum.playback.PlayerLoudness.Companion.LOWERED
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerLoudnessTest {
    private val heard = mutableListOf<Float>()
    private val loudness: PlayerLoudness = PlayerLoudness(::hear)

    private fun hear() {
        heard += loudness.level
    }

    @Test
    fun `a sound lowers what is left of the fade and gives back where the fade is by then`() {
        loudness.fadeTo(0.4f)
        val sound = loudness.lower()
        loudness.fadeTo(0.2f)
        sound.close()
        assertEquals(listOf(0.4f, 0.4f * LOWERED, 0.2f * LOWERED, 0.2f), heard)
    }

    @Test
    fun `it stays lowered until the last sound is over, and only once`() {
        val sign = loudness.lower()
        val end = loudness.lower()
        sign.close()
        sign.close()
        assertEquals(LOWERED, loudness.level, 0f)
        end.close()
        assertEquals(listOf(LOWERED, LOWERED, LOWERED, FULL), heard)
    }

    @Test
    fun `a fade that is over during a sound does not lift the player`() {
        val sound = loudness.lower()
        loudness.fadeTo(0f)
        loudness.fadeTo(FULL)
        assertEquals(LOWERED, loudness.level, 0f)
        sound.close()
        assertEquals(FULL, loudness.level, 0f)
    }
}
