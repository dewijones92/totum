package com.dewijones92.totum.queue

import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.TvRefusals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Two things take the queue past an item: a TV that refuses it (ADR 323) and a player here that nothing is left for
 * (ADR 327). Only one of them acts on an item, so the good one after it is never skipped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ARefusalOnATvAndAFailureHereTest : WithTheRealQueueAndRecovery() {

    @Before
    fun nothingIsKeptAtHome() {
        homeHeight = null
    }

    private suspend fun TestScope.playingOn(device: String?): PlaybackQueue {
        listOf(ID, AFTER, LAST).forEach(::onItsSite)
        val queue = queue()
        TvRefusals(
            events = controller.events,
            queue = queue,
            isEnabled = { autoPlay },
            sleepsAfter = { it.value == sleepAfter },
            scope = backgroundScope,
        ).start()
        controller.playsOnFlow.value = device?.let { PlaysOn(it, showsPictures = true) }
        queue.playAll(listOf(ID, AFTER, LAST).map { video(it) })
        runCurrent()
        assertEquals(streamOf(ID) to 1, settled())
        return queue
    }

    private fun refusedOnTheTv(wantsANewAddress: Boolean = false) =
        controller.refuseThere("a TV", "it cannot play this", mayMoveOn = true, wantsANewAddress = wantsANewAddress)

    @Test
    fun `an item that a TV refuses and that fails here too is passed over once`() = runTest {
        playingOn("a TV")

        controller.failToPlay(CANNOT_SHOW, hasSound = false)
        refusedOnTheTv()

        assertEquals(streamOf(AFTER) to 2, settled())
    }

    @Test
    fun `while a TV plays, what fails here alone takes nothing from the queue`() = runTest {
        playingOn("a TV")

        controller.failToPlay(CANNOT_SHOW, hasSound = false)

        assertEquals(streamOf(ID) to 1, settled())
    }

    @Test
    fun `an address that ran out on a TV is asked for again, also when the item fails here too`() = runTest {
        playingOn("a TV")

        controller.failToPlay(CANNOT_SHOW, hasSound = false)
        refusedOnTheTv(wantsANewAddress = true)

        assertEquals(streamOf(ID) to 2, settled())
    }

    @Test
    fun `back on this phone, the next item gets every way it has here`() = runTest {
        playingOn("a TV")
        refusedOnTheTv()
        assertEquals(streamOf(AFTER) to 2, settled())

        controller.playsOnFlow.value = null
        failsHere()

        assertEquals("https://cdn.example.com/$AFTER.m4a" to 3, settled())
    }
}
