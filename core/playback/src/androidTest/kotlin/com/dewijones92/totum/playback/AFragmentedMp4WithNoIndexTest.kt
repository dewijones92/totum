package com.dewijones92.totum.playback

import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Whether a fragmented MP4 makes the player jump about before it plays, which a SABR stream cannot follow: it is asked
 * for by time and only ever reads on ([SabrDataSource]).
 *
 * With the index (`sidx`) up front, as YouTube sends it, nothing jumps, and that must stay so. With none, Media3
 * looks for one at the end of the file since 1.11.1; the tests named `aKnownDifference...` pin that, and it is not
 * what we want.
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
    fun aKnownDifferenceSinceMedia3x1x11WithNoIndexItAsksForTheEndOfTheFileFirst() {
        val file = Mp4Bytes.fragmented(sound, PER_FRAGMENT, indexed = false)

        val heard = heard(file, refusesJumps = false)

        assertNull("$heard", heard.error)
        val expected = listOf(0L, file.bytes.size - LAST_BOX_BYTES, file.firstFragmentAt.toLong())
        assertEquals("not the wish, 1.10.1 took one open: $heard", expected, heard.opens)
    }

    @Test
    fun aKnownDifferenceSinceMedia3x1x11WithNoIndexASourceThatOnlyReadsOnIsAskedToJump() {
        val file = Mp4Bytes.fragmented(sound, PER_FRAGMENT, indexed = false)

        val heard = heard(file, refusesJumps = true)

        val jump = file.bytes.size - LAST_BOX_BYTES
        assertEquals("not the wish, 1.10.1 took one open: $heard", listOf(0L, jump), heard.opens.take(2))
    }

    private companion object {
        const val URL = "https://streams.example/fragments.mp4"
        const val PER_FRAGMENT = 100
        const val LAST_BOX_BYTES = 16L
    }
}
