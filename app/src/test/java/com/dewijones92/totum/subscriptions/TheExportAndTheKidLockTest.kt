package com.dewijones92.totum.subscriptions

import com.dewijones92.totum.kidlock.KidLock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TheExportAndTheKidLockTest {

    @Test
    fun `a kid lock on the phone refuses the export, before it is built and before it is offered`() = runTest {
        val lock = KidLock()
        val shared = mutableListOf<String>()
        var built = 0
        lock.lock("test")
        SubscriptionsExport.offerUnlessLocked(lock, this, { "json".also { built++ } }, shared::add)
        advanceUntilIdle()
        assertEquals(0, built)

        lock.unlock("test")
        SubscriptionsExport.offerUnlessLocked(lock, this, { "json".also { lock.lock("while it builds") } }, shared::add)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), shared)
    }

    @Test
    fun `a show on the TV in kid mode does not refuse the export`() = runTest {
        val lock = KidLock()
        val shared = mutableListOf<String>()
        lock.tvOn("Living room", "test")

        SubscriptionsExport.offerUnlessLocked(lock, this, { "json" }, shared::add)
        advanceUntilIdle()

        assertEquals(listOf("json"), shared)
    }
}
