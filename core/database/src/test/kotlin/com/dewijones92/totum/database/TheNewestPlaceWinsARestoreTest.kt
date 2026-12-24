package com.dewijones92.totum.database

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TheNewestPlaceWinsARestoreTest {

    private var nowMs = 1_000_000L
    private val dao = FakePlaybackProgressDao()
    private val store = RoomPlaybackProgressStore(dao, now = { nowMs })
    private val id = MediaItemId("a")

    private fun at(positionMs: Long) = PlayState.InProgress(positionMs, LENGTH_MS)

    @Test
    fun `a place saved here after the file's stays`() = runTest {
        store.save(id, 300_000, LENGTH_MS)

        assertFalse(store.restore(id, at(60_000), savedAtEpochMs = nowMs - 1))

        assertEquals(at(300_000), store.playState(id))
        assertEquals(nowMs, store.lastSavedAtEpochMs(id))
    }

    @Test
    fun `an older place here gives way to the file's, which keeps its own time`() = runTest {
        store.save(id, 60_000, LENGTH_MS)
        nowMs += 10_000

        assertTrue(store.restore(id, at(300_000), savedAtEpochMs = 1_005_000))

        assertEquals(at(300_000), store.playState(id))
        assertEquals(1_005_000L, store.lastSavedAtEpochMs(id))
        assertEquals(mapOf(id to 1_005_000L), store.savedTimes())
    }

    @Test
    fun `a second and newer backup is not beaten by the one restored before it`() = runTest {
        assertTrue(store.restore(id, at(60_000), savedAtEpochMs = 100_000))
        assertTrue(store.restore(id, at(300_000), savedAtEpochMs = 200_000))

        assertEquals(at(300_000), store.playState(id))
        assertFalse("and going back to the first does not undo it", store.restore(id, at(60_000), 100_000))
        assertEquals(at(300_000), store.playState(id))
    }

    @Test
    fun `finishing here beats an older place in the file, and gives way to a newer one`() = runTest {
        store.setPlayed(id, true)
        assertFalse(store.restore(id, at(60_000), savedAtEpochMs = nowMs - 1))
        assertEquals(PlayState.Played, store.playState(id))

        nowMs += 10_000
        assertTrue(store.restore(id, at(60_000), savedAtEpochMs = nowMs - 1))
        assertEquals(at(60_000), store.playState(id))
    }

    @Test
    fun `an older finish in the file does not restart what is being replayed here`() = runTest {
        store.save(id, 60_000, LENGTH_MS)

        assertFalse(store.restore(id, PlayState.Played, savedAtEpochMs = nowMs - 1))

        assertEquals(at(60_000), store.playState(id))
    }

    @Test
    fun `a newer finish in the file is taken, with its own time and the length already known`() = runTest {
        store.save(id, 60_000, LENGTH_MS)
        nowMs += 10_000

        assertTrue(store.restore(id, PlayState.Played, savedAtEpochMs = 1_005_000))

        val row = dao.get(id.value)!!
        assertEquals(1_005_000L, row.completedAtEpochMs)
        assertEquals(1_005_000L, row.updatedAtEpochMs)
        assertEquals(LENGTH_MS, row.durationMs)
        assertNull(store.resumePositionMs(id))
    }

    @Test
    fun `a rewind to the start under the five second floor is restored too`() = runTest {
        assertTrue(store.restore(id, at(1_200), savedAtEpochMs = 100_000))

        assertEquals(1_200L, store.resumePositionMs(id))
    }

    @Test
    fun `a time in the future is kept as now, never as a time later saves would lose to`() = runTest {
        assertTrue(store.restore(id, at(60_000), savedAtEpochMs = nowMs + 5_000_000))

        assertEquals(nowMs, store.lastSavedAtEpochMs(id))
    }

    private companion object {
        const val LENGTH_MS = 600_000L
    }
}
