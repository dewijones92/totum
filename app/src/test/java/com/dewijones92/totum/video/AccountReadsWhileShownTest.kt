package com.dewijones92.totum.video

import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.innertube.feeds.AccountProgress
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountReadsWhileShownTest {

    private val history = FakeYouTubeWatchHistory().apply { watched = mapOf("abc" to AccountProgress(60_000, 600_000)) }
    private val shown = MutableStateFlow(false)

    private fun TestScope.positions() = AccountResumePositions(
        local = { PlayState.Unplayed },
        history = history,
        scope = backgroundScope,
        now = { testScheduler.currentTime },
    )

    private fun TestScope.start() {
        AccountReadsWhileShown(shown, positions()::refresh).start(backgroundScope)
        runCurrent()
    }

    @Test
    fun `an hour with the screen off asks YouTube for nothing, where it used to ask twelve times`() = runTest {
        start()

        advanceTimeBy(HOUR_MS)

        assertEquals(0, history.watchedCalls)
    }

    @Test
    fun `a screen shown reads at once, and again only when what is held is old`() = runTest {
        start()

        shown.value = true
        runCurrent()
        assertEquals(1, history.watchedCalls)

        shown.value = false
        advanceTimeBy(MINUTE_MS)
        shown.value = true
        runCurrent()
        assertEquals("a minute old is not old", 1, history.watchedCalls)
    }

    @Test
    fun `opening the app after an hour away reads at once, so the lists are not stale`() = runTest {
        start()
        shown.value = true
        runCurrent()
        shown.value = false
        advanceTimeBy(HOUR_MS)
        assertEquals("nothing while it was away", 1, history.watchedCalls)

        shown.value = true
        runCurrent()

        assertEquals(2, history.watchedCalls)
    }

    @Test
    fun `a screen that stays shown is read for every five minutes, twelve times an hour`() = runTest {
        start()
        shown.value = true

        advanceTimeBy(HOUR_MS)

        assertEquals(READS_AN_HOUR, history.watchedCalls)
    }

    private companion object {
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS
        const val READS_AN_HOUR = 12
    }
}
