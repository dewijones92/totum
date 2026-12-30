package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.StreamFailure.Reason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ADR 327: the player crosses to the next item by itself, and says in one go that this device cannot play it. Nothing
 * runs between the two here, so the queue still stands on the item before when the second one is said.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WhatFailsRightAfterACrossoverTest : WithTheRealQueueAndRecovery() {

    @Before
    fun everythingIsDownloaded() {
        homeHeight = null
        listOf(BEFORE, AFTER, LAST).forEach { onDisk[it] = LocalCopy(fileOf(it)) }
    }

    private suspend fun TestScope.crossed(): PlaybackQueue {
        val queue = queue()
        queue.playAll(listOf(video(BEFORE), video(AFTER), video(LAST)))
        assertEquals(fileOf(BEFORE) to 1, settled())
        assertTrue(queue.armNext(allowStream = true))
        controller.crossOver()
        return queue
    }

    private fun assertItsSoundGoesOn(queue: PlaybackQueue) {
        assertEquals("picture off", true, controller.lastAudioOnly)
        assertEquals(AFTER, queue.nowPlaying.value?.item?.id?.value)
        assertEquals(listOf(true), refused.map { it.soundPlays })
    }

    @Test
    fun `a picture that is left out goes on as sound`() = runTest {
        val queue = crossed()
        controller.leaveThePictureOut(CANNOT_SHOW)

        assertEquals("before it, the crossover, its sound", fileOf(AFTER) to 3, settled())
        assertItsSoundGoesOn(queue)
    }

    @Test
    fun `a decoder that fails goes on as sound`() = runTest {
        val queue = crossed()
        controller.failToPlay(CANNOT_SHOW)

        assertEquals("before it, the crossover, its sound", fileOf(AFTER) to 3, settled())
        assertItsSoundGoesOn(queue)
    }

    @Test
    fun `a sound with no decoder is followed by the next item`() = runTest {
        crossed()
        controller.runInSilence(CANNOT_HEAR)

        assertEquals(fileOf(LAST) to 3, settled())
        assertEquals(listOf(false), refused.map { it.soundPlays })
    }

    @Test
    fun `a stream that fails is recovered, and here nothing is left of it, so the next item plays`() = runTest {
        onDisk -= AFTER
        onItsSite(AFTER, withItsSoundAlone = false)
        crossed()
        goneFromItsSite(AFTER)
        controller.failStream(StreamFailure(MediaItemId(AFTER), 0L, Reason.Rejected))

        assertEquals(fileOf(LAST), settled().first)
        assertEquals("given up on once", 1, movedOn)
        assertEquals(listOf(false), refused.map { it.soundPlays })
    }

    private companion object {
        fun fileOf(id: String): String = "/data/$id.mp4"
    }
}
