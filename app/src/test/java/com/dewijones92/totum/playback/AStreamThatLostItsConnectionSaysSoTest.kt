package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AStreamThatLostItsConnectionSaysSoTest {

    private val failures = MutableSharedFlow<StreamFailure>(extraBufferCapacity = 8)
    private val events = mutableListOf<String>()
    private val networkBack = CompletableDeferred<Unit>()

    private var online = false
    private var viewerStopsWaiting = false
    private var replayStarts = true

    private fun TestScope.recovery(): StreamRecovery = StreamRecovery(
        failures = failures,
        jumps = JumpsDuringRestarts(),
        onSabrStalled = {},
        replay = { at ->
            events += "replay@$at"
            replayStarts
        },
        nothingIsLeft = { events += "nothing is left" },
        isOnline = { online },
        holdThePlace = { at, wait ->
            events += "hold@$at"
            if (viewerStopsWaiting) {
                false
            } else {
                wait()
                events += "held-over"
                true
            }
        },
        awaitNetwork = {
            events += "waiting"
            networkBack.await()
        },
        scope = backgroundScope,
        backoffMs = 0,
    ).also { it.start() }

    private fun unreachable(at: Long) =
        StreamFailure(MediaItemId("jNQXAC9IVRw"), positionMs = at, reason = StreamFailure.Reason.Unreachable)

    @Test
    fun `a stream that fails with no connection says it is holding the place until the connection is back`() = runTest {
        recovery()
        runCurrent()

        failures.emit(unreachable(754_000))
        runCurrent()

        assertEquals("held and waiting, nothing replayed yet", listOf("hold@754000", "waiting"), events)

        networkBack.complete(Unit)
        runCurrent()

        assertEquals(listOf("hold@754000", "waiting", "held-over", "replay@754000"), events)
    }

    @Test
    fun `a failure with a connection already there shows nothing because there is no wait`() = runTest {
        online = true
        networkBack.complete(Unit)
        recovery()
        runCurrent()

        failures.emit(unreachable(5_000))
        runCurrent()

        assertEquals(listOf("waiting", "replay@5000"), events)
    }

    @Test
    fun `stopping the wait from the strip leaves playback stopped where it was and does not resume`() = runTest {
        viewerStopsWaiting = true
        recovery()
        runCurrent()

        failures.emit(unreachable(754_000))
        runCurrent()

        assertEquals(listOf("hold@754000"), events)
    }

    @Test
    fun `an item that starts nothing while there is no connection holds the place, and is not given up on`() = runTest {
        replayStarts = false
        recovery()
        runCurrent()

        failures.emit(StreamFailure(MediaItemId("jNQXAC9IVRw"), 754_000, StreamFailure.Reason.Rejected))
        runCurrent()
        assertEquals(listOf("replay@754000", "hold@754000", "waiting"), events)

        events.clear()
        replayStarts = true
        online = true
        networkBack.complete(Unit)
        runCurrent()
        assertEquals(listOf("held-over", "replay@754000"), events)
    }

    @Test
    fun `stopping that wait from the strip gives nothing up either`() = runTest {
        replayStarts = false
        viewerStopsWaiting = true
        recovery()
        runCurrent()

        failures.emit(StreamFailure(MediaItemId("jNQXAC9IVRw"), 754_000, StreamFailure.Reason.Rejected))
        runCurrent()

        assertEquals(listOf("replay@754000", "hold@754000"), events)
    }
}
