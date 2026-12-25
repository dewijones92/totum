package com.dewijones92.totum.playback

import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Whether a fragmented MP4 makes the player jump about before it plays, which a SABR stream cannot follow: it is asked
 * for by time and only ever reads on ([SabrDataSource]).
 *
 * With the index (`sidx`) up front, as YouTube is taken to send it, nothing jumps, and that must stay so. With none,
 * Media3 1.11.1 first looks for one at the end of the file.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class AFragmentedMp4WithNoIndexTest {

    private val sound = FirstSound.assetSound("speech-then-music.m4a")

    private fun heard(file: Mp4Bytes.Fragmented, refusesJumps: Boolean): FirstSound =
        FirstSound.of(URL, WatchedBytes(file.bytes, refusesJumps = refusesJumps)).also {
            Log.i(
                "dewidebug",
                "fragmented, ${file.bytes.size} bytes, first fragment at ${file.firstFragmentAt}, " +
                    "refusesJumps=$refusesJumps: $it",
            )
        }

    @Test
    fun withItsIndexUpFrontItPlaysFromASourceThatOnlyReadsOn() {
        val heard = heard(Mp4Bytes.fragmented(sound, PER_FRAGMENT, indexed = true), refusesJumps = true)

        assertNull("$heard", heard.error)
        assertEquals("$heard", listOf(0L), heard.opens)
    }

    @Test
    fun aKnownCostNotTheWishWithNoIndexItTakesAtMostThreeOpens() {
        val heard = heard(Mp4Bytes.fragmented(sound, PER_FRAGMENT, indexed = false), refusesJumps = false)

        assertNull("$heard", heard.error)
        assertTrue("$heard", heard.opens.size <= START_END_AND_BACK)
    }

    @Test
    fun withNoIndexItStillMakesASoundFromASourceThatOnlyReadsOnAfterBeingRefused() {
        val heard = heard(Mp4Bytes.fragmented(sound, PER_FRAGMENT, indexed = false), refusesJumps = true)

        assertNull("$heard", heard.error)
    }

    private companion object {
        const val URL = "https://streams.example/fragments.mp4"
        const val PER_FRAGMENT = 100
        const val START_END_AND_BACK = 3
    }
}
