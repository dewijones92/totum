package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * When to trade video for audio on mobile data.
 *
 * The saving is worth having — 15.2 MB/min against 2.1, measured — but the decision is only as good
 * as its restraint. Switching on a momentary blip would stutter playback every few seconds on a
 * train, which is a worse app than one that never had the feature.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MeteredAudioSwitchTest {

    private val item = MediaItemId("a-film")
    private var metered = false
    private var playing: MediaItemId? = item
    private val onThisPhone = mutableSetOf<MediaItemId>()
    private var switchSucceeds = true
    private var soundIsChosen = false
    private var switches = 0
    private val announced = mutableListOf<MediaItemId>()

    private fun TestScope.switcher(checkEveryMs: Long = 5_000) = MeteredAudioSwitch(
        metered = { metered },
        playingVideoId = { playing },
        playsFromThisPhone = { it in onThisPhone },
        sound = MeteredAudioSwitch.Sound(
            switchTo = {
                switches++
                soundIsChosen = true
                switchSucceeds
            },
            isChosen = { soundIsChosen },
        ),
        announce = { announced += it },
        scope = backgroundScope,
        checkEveryMs = checkEveryMs,
        now = { testScheduler.currentTime },
    ).also { it.start() }

    @Before
    fun clearTheTrail(): Unit = Breadcrumbs.clear()

    private fun said(words: String): List<String> = Breadcrumbs.snapshot().map { it.message }.filter { words in it }

    @Test
    fun `choosing video again on the same stretch of mobile data is not undone, even for the next video`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(25_000)
        assertEquals(1, switches)
        playing = MediaItemId("the-next-video")
        advanceTimeBy(60_000)

        assertEquals(1, switches)

        metered = false
        advanceTimeBy(10_000)
        metered = true
        advanceTimeBy(20_000)
        assertEquals("a new trip off Wi-Fi switches again", 2, switches)
    }

    @Test
    fun `mobile data that holds switches to audio and says so`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(25_000)

        assertEquals(1, switches)
        assertEquals(listOf(item), announced)
    }

    /** Looking every second, the first look that sees mobile data is at 1 s, so 14 s of it are seen at 15 s. */
    @Test
    fun `fourteen seconds of mobile data do not switch, and fifteen do`() = runTest {
        switcher(checkEveryMs = 1_000)
        metered = true
        advanceTimeBy(15_001)
        assertEquals("14 s of mobile data", 0, switches)

        advanceTimeBy(1_000)
        assertEquals("15 s of mobile data", 1, switches)
    }

    /** Looks at 5, 10 and 15 s: they were counted as 15 s of mobile data, with 10 between the first and the last. */
    @Test
    fun `three looks within ten seconds are not fifteen seconds of mobile data`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(15_001)
        metered = false
        advanceTimeBy(20_000)

        assertEquals(0, switches)
    }

    /** Looks at 4, 8, 12, 16 and 20 s have seen 0, 4, 8, 12 and 16 s of it. */
    @Test
    fun `the first look after fifteen seconds switches when none falls on the second`() = runTest {
        switcher(checkEveryMs = 4_000)
        metered = true
        advanceTimeBy(20_000)
        assertEquals("12 s of mobile data", 0, switches)

        advanceTimeBy(1)
        assertEquals("16 s of mobile data", 1, switches)
    }

    @Test
    fun `wifi coming back starts the fifteen seconds again`() = runTest {
        switcher(checkEveryMs = 1_000)
        metered = true
        advanceTimeBy(15_001)
        metered = false
        advanceTimeBy(1_000)
        metered = true
        advanceTimeBy(15_000)
        assertEquals("14 s before Wi-Fi and 14 s after it", 0, switches)

        advanceTimeBy(1_000)
        assertEquals(1, switches)
    }

    /**
     * The case that decides whether this feature is tolerable. A lift, a tunnel, the end of the
     * drive — connectivity flaps, and acting on each flap would re-prepare the player continuously.
     */
    @Test
    fun `a brief drop onto mobile data is ignored`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(9_000)
        metered = false
        advanceTimeBy(20_000)

        assertEquals(0, switches)
    }

    @Test
    fun `staying on wifi never switches`() = runTest {
        switcher()
        advanceTimeBy(600_000)

        assertEquals(0, switches)
    }

    /** Once per item, not once per tick of a two-hour journey. */
    @Test
    fun `a long journey on mobile data switches once`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(600_000)

        assertEquals(1, switches)
    }

    /**
     * Nothing to downgrade: already audio, or paused, or stopped. Asking for a switch then would
     * restart playback for no benefit.
     */
    @Test
    fun `nothing playing with video means nothing to switch`() = runTest {
        playing = null
        switcher()
        metered = true
        advanceTimeBy(60_000)

        assertEquals(0, switches)
    }

    /**
     * Re-armed by returning to Wi-Fi, so a second trip out switches again. A flag that survives for
     * the life of the process is the exact defect that broke autoplay and then the stall rescue;
     * this is the third place it would have appeared.
     */
    @Test
    fun `a second trip onto mobile data switches again`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(60_000)
        metered = false
        advanceTimeBy(10_000)
        metered = true
        advanceTimeBy(60_000)

        assertEquals(2, switches)
    }

    /**
     * Coming back to Wi-Fi does NOT restore video. Dewi's call: a screen lighting up with video
     * nobody asked for is worse than staying put, and it is one tap away.
     */
    @Test
    fun `returning to wifi does not switch anything back`() = runTest {
        switcher()
        metered = true
        advanceTimeBy(60_000)
        metered = false
        advanceTimeBy(600_000)

        assertEquals("only the downgrade, never an upgrade", 1, switches)
    }

    /** Report 20261224T094124: a downloaded video lost its picture on mobile data, to save data it was not using. */
    @Test
    fun `a video playing from a file on the phone keeps its picture on mobile data`() = runTest {
        onThisPhone += item
        switcher()
        metered = true
        advanceTimeBy(600_000)

        assertEquals(0, switches)
        assertEquals(emptyList<MediaItemId>(), announced)
    }

    @Test
    fun `a downloaded video does not use up the switch, so the streamed one after it still goes to sound`() = runTest {
        val streamed = MediaItemId("a-streamed-video")
        onThisPhone += item
        switcher()
        metered = true
        advanceTimeBy(60_000)
        playing = streamed
        advanceTimeBy(10_000)

        assertEquals(1, switches)
        assertEquals(listOf(streamed), announced)
    }

    /** A failed switch must not be announced — video is still running, and saying otherwise lies. */
    @Test
    fun `a switch that fails is not announced`() = runTest {
        switchSucceeds = false
        switcher()
        metered = true
        advanceTimeBy(60_000)

        assertEquals(emptyList<MediaItemId>(), announced)
    }

    @Test
    fun `a switch that fails is tried again and announced once when it works`() = runTest {
        switchSucceeds = false
        switcher()
        metered = true
        advanceTimeBy(20_001)
        assertEquals(1, switches)
        assertEquals(emptyList<MediaItemId>(), announced)

        switchSucceeds = true
        advanceTimeBy(5_000)
        assertEquals(2, switches)
        assertEquals(listOf(item), announced)

        advanceTimeBy(600_000)
        assertEquals("one switch that worked is the last of the stretch", 2, switches)
        assertEquals(listOf("a-film is switched to audio at last [failedTries=1]"), said("failedTries"))
    }

    /** Tries at 20, 25, 35, 55 and 95 s, then every 60 s: each one may ask YouTube or the home server again. */
    @Test
    fun `each wait after a failed try is twice the last, up to a minute`() = runTest {
        switchSucceeds = false
        switcher()
        metered = true

        val tries = listOf(20_001L, 5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L).map {
            advanceTimeBy(it)
            switches
        }

        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), tries)
        advanceTimeBy(55_000)
        assertEquals("not before the minute is over", 7, switches)
        assertEquals(1, said("could not be switched to audio").size)
        assertEquals(1, said("switching to audio only").size)
    }

    @Test
    fun `tries that fail until wifi returns stop there, and the next trip starts afresh`() = runTest {
        switchSucceeds = false
        switcher()
        metered = true
        advanceTimeBy(35_001)
        assertEquals(3, switches)

        metered = false
        advanceTimeBy(60_000)
        assertEquals(3, switches)
        assertEquals(emptyList<MediaItemId>(), announced)
        assertEquals(
            listOf("mobile data ended before a switch to audio worked [failedTries=3]"),
            said("failedTries"),
        )

        switchSucceeds = true
        metered = true
        advanceTimeBy(20_000)
        assertEquals(4, switches)
        assertEquals(listOf(item), announced)
    }

    @Test
    fun `a picture put back by hand after a failed try is left alone until wifi returns`() = runTest {
        switchSucceeds = false
        switcher()
        metered = true
        advanceTimeBy(20_001)
        assertEquals(1, switches)

        soundIsChosen = false
        switchSucceeds = true
        advanceTimeBy(60_000)
        playing = MediaItemId("the-next-video")
        advanceTimeBy(60_000)
        assertEquals(1, switches)
        assertEquals(emptyList<MediaItemId>(), announced)
        assertEquals(
            listOf(
                "a-film keeps its picture, put back by hand [failedTries=1]",
                "the-next-video plays video on mobile data: not switching, the picture was put back by hand on this " +
                    "stretch, at or after a-film",
            ),
            said("put back by hand"),
        )

        metered = false
        advanceTimeBy(10_000)
        metered = true
        advanceTimeBy(25_000)
        assertEquals("a new trip off Wi-Fi switches again", 2, switches)
    }

    @Test
    fun `a picture put back by hand after a switch that worked at the second try is left alone`() = runTest {
        switchSucceeds = false
        switcher()
        metered = true
        advanceTimeBy(20_001)
        switchSucceeds = true
        advanceTimeBy(5_000)
        assertEquals(2, switches)

        soundIsChosen = false
        advanceTimeBy(600_000)

        assertEquals(2, switches)
        assertEquals(listOf(item), announced)
    }
}
