package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HoldingThePlaceShowsOnTheStripTest {

    private val item = MediaItemId("jNQXAC9IVRw")

    @Test
    fun `while the connection is out the strip shows the place and the wait ends with the connection`() = runTest {
        val operations = Operations()
        val networkBack = CompletableDeferred<Unit>()
        var resumed: Boolean? = null
        backgroundScope.launch { resumed = operations.holdingThePlace(item, 754_000, networkBack::await) }
        runCurrent()

        val shown = operations.running.value.single()
        assertEquals(OperationKind.HOLD_PLACE, shown.kind)
        assertEquals("12:34", shown.subject)
        assertEquals(null, resumed)

        networkBack.complete(Unit)
        runCurrent()

        assertEquals(true, resumed)
        assertTrue(operations.running.value.isEmpty())
    }

    @Test
    fun `stopping the wait from the strip answers false and leaves the caller running`() = runTest {
        val operations = Operations()
        val ended = mutableListOf<OperationEnd>()
        backgroundScope.launch { operations.ended.collect { ended += it.end } }
        var resumed: Boolean? = null
        var callerSurvived = false
        backgroundScope.launch {
            resumed = operations.holdingThePlace(item, 5_000, CompletableDeferred<Unit>()::await)
            callerSurvived = true
        }
        runCurrent()

        operations.cancel(operations.running.value.single().id)
        runCurrent()

        assertEquals(false, resumed)
        assertTrue("the failure collector must outlive a stop from the strip", callerSurvived)
        assertTrue(ended.single() is OperationEnd.Cancelled)
    }

    @Test
    fun `with no strip the wait still happens and still answers`() = runTest {
        var resumed = false
        backgroundScope.launch { resumed = (null as Operations?).holdingThePlace(item, 1_000) { } }
        runCurrent()

        assertTrue(resumed)
        assertFalse(Operations().running.value.isNotEmpty())
    }
}
