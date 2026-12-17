package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class ChannelLatestUploadsSliceTest {

    private val realFeed = checkNotNull(javaClass.getResource("/youtube-channel-feed.xml")).readText()
    private val now = Instant.parse("2026-12-12T12:00:00Z")
    private val store = InMemoryChannelLatestStore()
    private val asked = mutableListOf<String>()

    private fun uploads(failing: Set<String> = emptySet()) = ChannelLatestUploads(
        fetcher = { url: HttpUrl ->
            val id = url.value.substringAfter("channel_id=")
            synchronized(asked) { asked += id }
            if (id in failing) FetchResult.Failure("503") else FetchResult.Success(realFeed)
        },
        store = store,
        clock = Clock.fixed(now, ZoneOffset.UTC),
        maxAge = Duration.ofHours(6),
    )

    private fun id(n: Int) = "UC%04d".format(n)

    private val channels = (0 until CHANNELS).map(::id)

    private suspend fun seedLikeTheNewestDump() {
        store.put(
            (NEVER_CHECKED until CHANNELS).map { n ->
                CheckedChannel(id(n), null, now.minus(Duration.ofHours(7)).minus(Duration.ofMinutes(n.toLong())))
            },
        )
    }

    @Test
    fun `one run over 1,634 stale channels asks only the 400 stalest and says how many it left`() = runTest {
        seedLikeTheNewestDump()

        val summary = uploads().refresh(channels, atMost = SLICE) as ChannelCheckSummary.Done

        val neverChecked = (0 until NEVER_CHECKED).map(::id).toSet()
        val oldestChecked = ((CHANNELS - (SLICE - NEVER_CHECKED)) until CHANNELS).map(::id).toSet()
        assertEquals(SLICE, asked.size)
        assertEquals("never-checked first, then the oldest checks", neverChecked + oldestChecked, asked.toSet())
        assertEquals(SLICE, summary.due)
        assertEquals(CHANNELS - SLICE, summary.deferred)
        assertEquals(SLICE, summary.withUpload)
    }

    @Test
    fun `without a limit every stale channel is still asked, as the All subscriptions page needs`() = runTest {
        seedLikeTheNewestDump()

        val summary = uploads().refresh(channels) as ChannelCheckSummary.Done

        assertEquals(CHANNELS, asked.size)
        assertEquals(0, summary.deferred)
    }

    @Test
    fun `each run takes the next stalest, so every channel is checked once in five runs`() = runTest {
        seedLikeTheNewestDump()
        val uploads = uploads()

        val runs = mutableListOf<ChannelCheckSummary.Done>()
        while (runs.size < MOST_RUNS_EXPECTED) {
            val run = uploads.refresh(channels, atMost = SLICE) as ChannelCheckSummary.Done
            if (run.due == 0) break
            runs += run
        }

        assertEquals(listOf(SLICE, SLICE, SLICE, SLICE, CHANNELS - 4 * SLICE), runs.map { it.due })
        assertEquals("no channel was asked twice", CHANNELS, asked.size)
        assertEquals(channels.toSet(), asked.toSet())
        assertEquals(0, uploads.staleCount(channels))
    }

    @Test
    fun `a channel that failed a moment ago does not take a slot from one that is waiting`() = runTest {
        seedLikeTheNewestDump()
        val dead = (0 until 30).map(::id).toSet()
        val uploads = uploads(failing = dead)
        uploads.refresh(channels, atMost = SLICE)
        asked.clear()

        val second = uploads.refresh(channels, atMost = SLICE) as ChannelCheckSummary.Done

        assertTrue("the dead channels are not asked again yet", asked.none { it in dead })
        assertEquals(SLICE, second.due)
        assertEquals(30, second.skippedFailedRecently)
    }

    @Test
    fun `the check ages say how many were never checked and how old the oldest check is`() = runTest {
        seedLikeTheNewestDump()

        val ages = uploads().checkAges(channels)

        assertEquals(NEVER_CHECKED, ages.neverChecked)
        assertEquals(Duration.ofHours(7).plusMinutes((CHANNELS - 1).toLong()), ages.oldest)
    }

    @Test
    fun `the check ages of channels all checked have no never-checked count, and of none have no age`() = runTest {
        store.put(listOf(CheckedChannel("UCa", null, now.minus(Duration.ofHours(2)))))

        val checked = uploads().checkAges(listOf("UCa"))
        assertEquals(0, checked.neverChecked)
        assertEquals(Duration.ofHours(2), checked.oldest)
        assertNull(uploads().checkAges(listOf("UCnever")).oldest)
        assertEquals(1, uploads().checkAges(listOf("UCnever")).neverChecked)
    }

    private companion object {
        const val CHANNELS = 1_634
        const val SLICE = 400
        const val NEVER_CHECKED = 300
        const val MOST_RUNS_EXPECTED = 10
    }
}
