package com.dewijones92.totum.kids

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ATuneThatFailedIsTriedAgainTest {
    private val asked = mutableListOf<MediaPlayer>()

    private val music = KidsMusicMadeHere(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined) {
        MediaPlayer().also {
            if (asked.isEmpty()) it.release()
            asked += it
        }
    }

    @Test
    fun aTuneThatCouldNotPlayIsTriedAgainAndOneThatPlaysIsLeftAlone() {
        music.play(Tune.MAP)
        music.play(Tune.MAP)
        assertEquals("the tune is given up after one failure", 2, asked.size)
        assertTrue("the tune does not play", asked.last().isPlaying)
        music.play(Tune.MAP)
        assertEquals("a tune that plays begins anew", 2, asked.size)
        music.stop()
    }
}
