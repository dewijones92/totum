package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.RepeatMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * ADR 327: a track with no decoder is no error to the player, so it would run on to a real end. That end counts as
 * played, repeats the item, and starts the next one after a sleep timer that fired already.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WhatIsGivenUpOnDoesNotRunOnInSilenceTest : WithTheRealQueueAndRecovery() {

    @Before
    fun everythingIsDownloaded() {
        homeHeight = null
        listOf(BEFORE, AFTER).forEach { onDisk[it] = LocalCopy(fileOf(it)) }
    }

    private suspend fun TestScope.playing(vararg ids: String): PlaybackQueue {
        val queue = queue()
        queue.playAll(ids.map { video(it) })
        assertEquals(fileOf(ids.first()) to 1, settled())
        return queue
    }

    private fun TestScope.runsInSilence(): Pair<String?, Int> {
        later(A_MOMENT)
        controller.runInSilence(CANNOT_HEAR)
        return settled()
    }

    private fun TestScope.assertItRests(onIts: Int, id: String) {
        assertFalse("it never comes to its end", controller.runToTheEnd())
        assertEquals("nothing is started after it", fileOf(id) to onIts, settled())
        assertEquals("▶️ is there to be tapped", false, controller.state.value?.wantsToPlay)
    }

    @Test
    fun `the item that the sleep timer waits for is the last one, though the timer is spent`() = runTest {
        sleepAfter = BEFORE
        playing(BEFORE, AFTER)

        runsInSilence()

        assertNull("the timer fired", sleepAfter)
        assertItRests(onIts = 1, id = BEFORE)
    }

    @Test
    fun `repeat one does not play the last item over and over`() = runTest {
        repeat = RepeatMode.ONE
        playing(BEFORE)

        runsInSilence()

        assertItRests(onIts = 1, id = BEFORE)
    }

    @Test
    fun `with auto-play off a film with neither picture nor sound is not counted as played`() = runTest {
        autoPlay = false
        playing(BEFORE, AFTER)

        controller.leaveThePictureOut(CANNOT_SHOW, hasSound = false)
        settled()

        assertItRests(onIts = 1, id = BEFORE)
    }

    @Test
    fun `play tries it again and is answered, also when it had followed by itself`() = runTest {
        playing(BEFORE, AFTER)
        controller.endCurrent()
        assertEquals(fileOf(AFTER) to 2, settled())
        assertEquals(fileOf(AFTER) to 2, runsInSilence())
        assertEquals(listOf(false), refused.map { it.soundPlays })

        later(A_MOMENT)
        controller.togglePlayPause()
        settled()

        assertEquals(listOf(false, false), refused.map { it.soundPlays })
        assertItRests(onIts = 2, id = AFTER)
    }

    @Test
    fun `play on an item that failed while it was paused goes on to the next one`() = runTest {
        playing(BEFORE, AFTER)
        controller.togglePlayPause()
        assertEquals(fileOf(BEFORE) to 1, runsInSilence())

        later(A_MOMENT)
        controller.togglePlayPause()

        assertEquals(fileOf(AFTER) to 2, settled())
    }

    private companion object {
        fun fileOf(id: String): String = "/data/$id.mp4"
    }
}
