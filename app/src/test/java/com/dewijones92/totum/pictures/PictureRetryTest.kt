package com.dewijones92.totum.pictures

import coil3.network.HttpException
import coil3.network.NetworkResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

@OptIn(ExperimentalCoroutinesApi::class)
class PictureRetryTest {

    private val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @Test
    fun `the network coming back tries again at once`() = runTest {
        var tried = false
        backgroundScope.launch {
            waitBeforeAnotherTry(0, back)
            tried = true
        }
        runCurrent()
        back.tryEmit(Unit)
        advanceTimeBy(2_000)

        assertTrue(tried)
    }

    @Test
    fun `a network that never says it left is tried again on a slow clock`() = runTest {
        var tried = false
        backgroundScope.launch {
            waitBeforeAnotherTry(0, back)
            tried = true
        }
        advanceTimeBy(29_000)
        assertFalse(tried)
        advanceTimeBy(2_000)
        assertTrue(tried)
    }

    @Test
    fun `after three tries only the network coming back starts another`() = runTest {
        var tried = false
        backgroundScope.launch {
            waitBeforeAnotherTry(3, back)
            tried = true
        }
        advanceTimeBy(24 * 3_600_000L)
        assertFalse(tried)

        back.tryEmit(Unit)
        advanceTimeBy(31_000)
        assertTrue(tried)
    }

    @Test
    fun `a link that says it is gone is not waited for and a refusal is`() {
        val attempt = PictureAttempt()

        attempt.failed(HttpException(NetworkResponse(code = 404)))
        assertFalse(attempt.waiting)

        attempt.failed(HttpException(NetworkResponse(code = 503)))
        assertTrue(attempt.waiting)
    }

    @Test
    fun `failed loads are counted by cause and name no link`() {
        val loads = PictureLoads()
        loads.noteFailed(HttpException(NetworkResponse(code = 504)))
        loads.noteFailed(SocketTimeoutException("https://pictures.example/one.jpg"))
        loads.noteFailed(IOException("https://pictures.example/two.jpg"))
        loads.noteFailed(IOException("again"))

        assertEquals(
            "from none; failed loads: connection failed=2, offline=1, timed out=1; tried again on screen: 0",
            loads.summary(),
        )
    }
}
