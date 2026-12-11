package com.dewijones92.totum.database

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.OutgoingPlace
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutgoingPlaceSavesThroughTheStoreTest {

    private val dao = FakePlaybackProgressDao()
    private val store = RoomPlaybackProgressStore(dao, now = { NOW_MS })
    private val id = MediaItemId("a")

    private suspend fun switchAwayAt(positionMs: Long) {
        val verdict = OutgoingPlace.verdict("a", "b", ended = false, positionMs = positionMs)
        assertTrue(verdict.toString(), verdict is OutgoingPlace.Verdict.Save)
        store.save(id, positionMs, LENGTH_MS, (verdict as OutgoingPlace.Verdict.Save).chosen)
    }

    @Test
    fun `a played item restarted for three seconds and skipped stays played with no resume point`() = runTest {
        store.setPlayed(id, true)

        switchAwayAt(3_000)

        assertEquals(PlayState.Played, store.playState(id))
        assertNull(store.resumePositionMs(id))
    }

    @Test
    fun `an unfinished item skipped under the five second floor leaves no resume point`() = runTest {
        switchAwayAt(3_000)

        assertEquals(PlayState.Unplayed, store.playState(id))
        assertNull(store.resumePositionMs(id))
    }

    @Test
    fun `an item switched away from mid-way keeps its place`() = runTest {
        switchAwayAt(42_000)

        assertEquals(PlayState.InProgress(42_000, LENGTH_MS), store.playState(id))
        assertEquals(42_000L, store.resumePositionMs(id))
    }

    @Test
    fun `a rewind to three seconds of an item with a place moves the place back`() = runTest {
        store.save(id, 90_000, LENGTH_MS)

        switchAwayAt(3_000)

        assertEquals(3_000L, store.resumePositionMs(id))
    }

    private companion object {
        const val LENGTH_MS = 600_000L
        const val NOW_MS = 1_000L
    }
}
