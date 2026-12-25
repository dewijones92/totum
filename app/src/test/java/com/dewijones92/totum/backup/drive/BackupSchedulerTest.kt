package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.backup.BackupService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupSchedulerTest {

    private val backups = mutableListOf<Pair<Long, String>>()
    private val changes = MutableSharedFlow<String>(extraBufferCapacity = 64)

    private fun TestScope.scheduler(placesMaxWaitMs: Long = BackupScheduler.PLACES_MAX_WAIT_MS) = BackupScheduler(
        scope = backgroundScope,
        backUp = { why -> backups += testScheduler.currentTime to why },
        now = { testScheduler.currentTime },
        placesMaxWaitMs = placesMaxWaitMs,
    ).also {
        it.follow(changes)
        runCurrent()
    }

    @Test
    fun `a burst of changes is backed up once, thirty seconds after it settles`() = runTest {
        scheduler()
        changes.emit("subscriptions")
        advanceTimeBy(10_000)
        changes.emit("playlists")
        advanceTimeBy(29_000)
        assertEquals(emptyList<Pair<Long, String>>(), backups)
        advanceTimeBy(2_000)
        assertEquals(listOf(40_000L to "subscriptions, playlists"), backups)
    }

    @Test
    fun `changes that never settle are backed up at most five minutes after the first`() = runTest {
        scheduler()
        advanceTimeBy(5_000)
        repeat(40) {
            changes.emit("playlists")
            advanceTimeBy(10_000)
        }
        advanceTimeBy(60_000)
        assertEquals(listOf(305_000L, 425_000L), backups.map { it.first })
    }

    private suspend fun TestScope.listenFor(minutes: Int) = repeat(minutes * SAVES_A_MINUTE) {
        changes.emit(BackupService.PLACES)
        advanceTimeBy(SAVE_EVERY_MS)
    }

    @Test
    fun `an hour of listening is backed up twice`() = runTest {
        scheduler()
        listenFor(minutes = 60)
        advanceTimeBy(60_000)
        assertEquals(2, backups.size)
    }

    @Test
    fun `with five minutes as the longest wait, as before, the same hour was backed up twelve times`() = runTest {
        scheduler(placesMaxWaitMs = BackupScheduler.MAX_WAIT_MS)
        listenFor(minutes = 60)
        advanceTimeBy(60_000)
        assertEquals(12, backups.size)
    }

    @Test
    fun `a pause after seven minutes of listening is backed up thirty seconds later`() = runTest {
        scheduler()
        listenFor(minutes = 7)
        advanceTimeBy(60_000)
        assertEquals(listOf(445_000L to BackupService.PLACES), backups)
    }

    @Test
    fun `any other change while listening is backed up within five minutes of it`() = runTest {
        scheduler()
        listenFor(minutes = 10)
        changes.emit("subscriptions")
        listenFor(minutes = 6)
        assertEquals(listOf(900_000L to "progress, subscriptions"), backups)
    }

    @Test
    fun `another change late in a long listen does not put the backup off`() = runTest {
        scheduler()
        listenFor(minutes = 28)
        changes.emit("subscriptions")
        listenFor(minutes = 3)
        assertEquals(listOf(1_800_000L to "progress, subscriptions"), backups)
    }

    @Test
    fun `nothing changes, nothing is written`() = runTest {
        scheduler()
        advanceTimeBy(3_600_000)
        assertEquals(emptyList<Pair<Long, String>>(), backups)
    }

    private companion object {
        const val SAVE_EVERY_MS = 5_000L
        const val SAVES_A_MINUTE = 12
    }
}
