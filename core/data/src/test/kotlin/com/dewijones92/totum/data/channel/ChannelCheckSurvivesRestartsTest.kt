package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Executors
import kotlin.coroutines.EmptyCoroutineContext

class ChannelCheckSurvivesRestartsTest {

    private val realFeed = checkNotNull(javaClass.getResource("/youtube-channel-feed.xml")).readText()
    private val start = Instant.parse("2026-12-22T06:08:41Z")
    private val store = InMemoryChannelLatestStore()
    private val memory = InMemoryChannelCheckMemory()
    private val asked = mutableListOf<String>()

    private fun id(n: Int) = "UC%04d".format(n)

    private val channels = (0 until CHANNELS).map(::id)

    private fun uploads(
        clock: Clock = Clock.fixed(start, ZoneOffset.UTC),
        concurrency: Int = 6,
        answer: suspend (String) -> FetchResult = { FetchResult.Success(realFeed) },
    ) = ChannelLatestUploads(
        fetcher = { url: HttpUrl ->
            val id = url.value.substringAfter("channel_id=")
            synchronized(asked) { asked += id }
            answer(id)
        },
        store = store,
        clock = clock,
        concurrency = concurrency,
        maxAge = Duration.ofHours(6),
        memory = memory,
        memoryNow = { "heap 59MB of 256MB" },
        io = EmptyCoroutineContext,
    )

    @Test
    fun `the remembered failures and the memory line are never read or written on the caller's thread`() {
        val threads = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val noteThread = { threads += Thread.currentThread().name }
        val recording = object : ChannelCheckMemory {
            override fun load(): ChannelCheckNotes = ChannelCheckNotes().also { noteThread() }

            override fun save(notes: ChannelCheckNotes) {
                noteThread()
            }
        }
        val main = Executors.newSingleThreadExecutor { Thread(it, CALLER_THREAD) }.asCoroutineDispatcher()
        main.use {
            runBlocking(it) {
                ChannelLatestUploads(
                    fetcher = { FetchResult.Failure("connection reset") },
                    store = store,
                    clock = Clock.fixed(start, ZoneOffset.UTC),
                    memory = recording,
                    memoryNow = {
                        noteThread()
                        "heap"
                    },
                ).refresh(channels.take(20))
            }
        }

        assertTrue("nothing recorded: $threads", threads.isNotEmpty())
        assertFalse(
            "file and memory work ran on the caller's (main) thread: $threads",
            threads.any { it.startsWith(CALLER_THREAD) },
        )
    }

    @Test
    fun `channels that always answer 5xx cannot hold the healthy ones back run after run`() = runTest {
        val ids = (0 until 1_000).map(::id)
        val broken = ids.take(12).toSet()
        val answer: suspend (String) -> FetchResult = { id ->
            if (id in broken) FetchResult.Failure("HTTP 503", httpStatus = 503) else FetchResult.Success(realFeed)
        }

        listOf(0L, 31L, 62L, 93L).forEach { minutes ->
            uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(minutes)), ZoneOffset.UTC), answer = answer)
                .refresh(ids, atMost = SLICE)
        }

        val healthyChecked = store.checkedAt().keys - broken
        assertEquals("healthy channels checked by the fourth run (of 988)", 988, healthyChecked.size)
    }

    @Test
    fun `a channel that failed once is still taken in its turn by an automatic slice`() = runTest {
        val once = id(5)
        store.put(channels.map { CheckedChannel(it, null, start.minus(Duration.ofHours(7))) })
        store.put(listOf(CheckedChannel(once, null, start.minus(Duration.ofHours(8)))))
        memory.save(ChannelCheckNotes(failedAt = mapOf(once to start.minus(Duration.ofMinutes(40)))))

        uploads().refresh(channels, atMost = SLICE)

        assertTrue("the stalest channel, which failed once 40 minutes ago, was not asked", once in asked)
    }

    @Test
    fun `a pull to refresh that gets answers clears the wall, so the next check is not held`() = runTest {
        val walled = uploads(answer = { FetchResult.Failure("HTTP 503", httpStatus = 503) })
        walled.refresh(channels, atMost = SLICE)
        val pulled = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(1)), ZoneOffset.UTC))
        pulled.refresh(channels.take(50), force = true)
        assertNull("the page still says paused after a pull that got answers", pulled.held.value)
        asked.clear()

        val next = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(2)), ZoneOffset.UTC))
            .refresh(channels, atMost = SLICE)

        assertTrue("held again after a pull that got answers: $next", next is ChannelCheckSummary.Done)
    }

    @Test
    fun `the paused line goes away by itself once the hold has lifted`() = runTest {
        uploads(answer = { FetchResult.Failure("HTTP 503", httpStatus = 503) }).refresh(channels, atMost = SLICE)
        val restarted = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(2)), ZoneOffset.UTC))
        restarted.refresh(channels, atMost = SLICE)
        val shown = mutableListOf<ChannelCheckSummary.HeldAfterServerErrors?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { restarted.showHeld.collect { shown += it } }

        advanceTimeBy(Duration.ofMinutes(27).toMillis())
        assertTrue("shown while held: $shown", shown.lastOrNull() != null)
        advanceTimeBy(Duration.ofMinutes(2).toMillis())

        assertNull("still shown after it lifted at ${start.plus(Duration.ofMinutes(30))}: $shown", shown.lastOrNull())
    }

    @Test
    fun `a failure or a wall stamped in the future, after the clock jumped back, counts as expired`() = runTest {
        val future = start.plus(Duration.ofHours(2))
        memory.save(ChannelCheckNotes(failedAt = mapOf(id(0) to future), serverErrorsAt = future))

        val summary = uploads().refresh(channels, atMost = SLICE)

        assertTrue("held by a wall stamped two hours from now: $summary", summary is ChannelCheckSummary.Done)
        assertTrue("a channel whose failure is stamped two hours from now is asked", id(0) in asked)
    }

    @Test
    fun `a held check tells the page why and when it lifts, and a run after it clears that`() = runTest {
        val walled = uploads(answer = { FetchResult.Failure("HTTP 503", httpStatus = 503) })
        walled.refresh(channels, atMost = SLICE)
        val expected = ChannelCheckSummary.HeldAfterServerErrors(start, start.plus(Duration.ofMinutes(30)))
        assertEquals("the run that met the wall", expected, walled.held.value)

        val restarted = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(2)), ZoneOffset.UTC))
        restarted.refresh(channels, atMost = SLICE)
        assertEquals("a restarted check, held", expected, restarted.held.value)

        val later = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(31)), ZoneOffset.UTC))
        later.refresh(channels, atMost = SLICE)
        assertNull(later.held.value)
    }

    @Test
    fun `a restart does not retry channels that failed within the retry window`() = runTest {
        val dead = (0 until 30).map(::id).toSet()
        val firstRun = uploads(
            answer = { id ->
                if (id in dead) FetchResult.Failure("connection reset") else FetchResult.Success(realFeed)
            },
        )
        firstRun.refresh(channels, atMost = SLICE)
        asked.clear()

        val restarted = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(2)), ZoneOffset.UTC))
        val second = restarted.refresh(channels, atMost = SLICE) as ChannelCheckSummary.Done

        assertTrue(
            "a channel that failed two minutes ago, before the restart, is not asked again",
            asked.none { it in dead }
        )
        assertEquals(30, second.skippedFailedRecently)
    }

    @Test
    fun `a run of 5xx answers stops the run early instead of asking all 400`() = runTest {
        val summary = uploads(answer = { FetchResult.Failure("HTTP 503", httpStatus = 503) })
            .refresh(channels, atMost = SLICE)

        assertTrue("asked ${asked.size} of $SLICE while every answer was a 503", asked.size < SLICE / 10)
        val done = summary as ChannelCheckSummary.Done
        assertEquals(SLICE - asked.size, done.notAsked)
        assertTrue(done.stoppedEarly.orEmpty(), done.stoppedEarly.orEmpty().contains("server errors"))
    }

    @Test
    fun `after a wall of 5xx the next run, and the next after a restart, waits out the retry window`() = runTest {
        uploads(answer = { FetchResult.Failure("HTTP 503", httpStatus = 503) }).refresh(channels, atMost = SLICE)
        asked.clear()

        val restarted = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(2)), ZoneOffset.UTC))
        val held = restarted.refresh(channels, atMost = SLICE)

        assertEquals(emptyList<String>(), asked)
        assertTrue(held.toString(), held is ChannelCheckSummary.HeldAfterServerErrors)

        val later = uploads(clock = Clock.fixed(start.plus(Duration.ofMinutes(31)), ZoneOffset.UTC))
        val tried = later.refresh(channels, atMost = SLICE) as ChannelCheckSummary.Done
        assertEquals(SLICE, tried.due)
        assertEquals(SLICE, asked.size)
    }

    @Test
    fun `a pull to refresh still asks during the wait, and still stops at a wall`() = runTest {
        uploads(answer = { FetchResult.Failure("HTTP 503", httpStatus = 503) }).refresh(channels, atMost = SLICE)
        asked.clear()

        val forced = uploads(answer = { FetchResult.Failure("HTTP 502", httpStatus = 502) })
            .refresh(channels, force = true) as ChannelCheckSummary.Done

        assertTrue(asked.isNotEmpty())
        assertTrue(asked.size < SLICE / 10)
        assertTrue(forced.stoppedEarly != null)
    }

    @Test
    fun `server errors broken by a success do not stop the run`() = runTest {
        var n = 0
        val summary = uploads(
            concurrency = 1,
            answer = {
                n++
                if (n % 5 == 0) FetchResult.Success(realFeed) else FetchResult.Failure("HTTP 503", httpStatus = 503)
            },
        ).refresh(channels, atMost = SLICE) as ChannelCheckSummary.Done

        assertEquals(SLICE, asked.size)
        assertEquals(null, summary.stoppedEarly)
        assertEquals(0, summary.notAsked)
    }

    @Test
    fun `progress done before an interruption is kept`() = runTest {
        val never = CompletableDeferred<FetchResult>()
        val dying = CompletableDeferred<Unit>()
        val failing = setOf(id(5), id(6))
        val uploads = uploads(
            clock = TickingClock(start, Duration.ofSeconds(1)),
            concurrency = 1,
            answer = { id ->
                when {
                    asked.size > DONE_BEFORE_DEATH -> {
                        dying.complete(Unit)
                        never.await()
                    }
                    id in failing -> FetchResult.Failure("connection reset")
                    else -> FetchResult.Success(realFeed)
                }
            },
        )

        val run = launch { uploads.refresh(channels.take(SLICE), force = true) }
        dying.await()
        runCurrent()

        val saved = store.checkedAt().keys
        val failedSaved = memory.load().failedAt.keys
        run.cancel()
        assertTrue(
            "only ${saved.size} of the ${DONE_BEFORE_DEATH - failing.size} checked channels were saved " +
                "before the process died",
            saved.size >= DONE_BEFORE_DEATH - failing.size - PROGRESS_LOST_AT_MOST,
        )
        assertEquals(failing, failedSaved)
    }

    @Test
    fun `a long run says how far it has got and how memory looks, counted rather than per channel`() = runTest {
        Breadcrumbs.clear()
        uploads(clock = TickingClock(start, Duration.ofSeconds(1)), concurrency = 1).refresh(channels, atMost = SLICE)

        val progress = Breadcrumbs.snapshot().filter { it.tag == "subs" && "channel check progress" in it.message }
        assertTrue("${progress.size} progress lines", progress.size in 2..SLICE / 10)
        val line = progress.first().message
        assertTrue(line, line.contains(" of $SLICE ") && line.contains("heap 59MB of 256MB"))
    }

    private class TickingClock(private var now: Instant, private val step: Duration) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = now.also { now = now.plus(step) }
    }

    private companion object {
        const val CHANNELS = 1_638
        const val SLICE = 400
        const val DONE_BEFORE_DEATH = 40
        const val PROGRESS_LOST_AT_MOST = 6
        const val CALLER_THREAD = "fake-main"
    }
}
