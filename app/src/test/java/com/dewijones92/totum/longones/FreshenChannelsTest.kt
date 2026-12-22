package com.dewijones92.totum.longones

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.channel.ChannelCheckSummary
import com.dewijones92.totum.data.channel.ChannelLatestUploads
import com.dewijones92.totum.data.channel.CheckAges
import com.dewijones92.totum.data.channel.CheckedChannel
import com.dewijones92.totum.data.channel.InMemoryChannelLatestStore
import com.dewijones92.totum.data.net.FetchResult
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class FreshenChannelsTest {

    private val done = ChannelCheckSummary.Done(
        due = 3,
        skippedFresh = 0,
        withUpload = 3,
        neverUploaded = 0,
        failed = 0,
        decodedChars = 10,
        elapsedMs = 5,
    )

    @Before
    fun noFirstUsesLeftOver() = FirstUses.resetForTest()

    @After
    fun tidyFirstUses() = FirstUses.resetForTest()

    @Test
    fun `the first refresh of the channel table on a phone is proved in the next report`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())
        var staleReads = 0

        freshenChannels(
            ids = listOf("UCa", "UCb", "UCc"),
            why = "app opened",
            staleCount = { if (staleReads++ == 0) 3 else 0 },
            refresh = { _, _ -> done },
            checkAges = { CheckAges(0, Duration.ofHours(7)) },
        )

        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, proved.startsWith("LONG_ONES_CHANNELS_FRESHENED at "))
        assertTrue(proved, "why=app opened channels=3 staleBefore=3" in proved)
        assertTrue(proved, "staleAfter=0" in proved && "finished" in proved)
    }

    @Test
    fun `a refresh stopped at its budget is proved as stopped, with what was left`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())

        freshenChannels(
            ids = listOf("UCa"),
            why = "new-uploads job",
            staleCount = { 1 },
            refresh = { _, _ -> awaitCancellation() },
            checkAges = { CheckAges(1, null) },
        )

        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, "staleAfter=1" in proved && "stopped at the 8-minute budget" in proved)
    }

    @Test
    fun `a run held after a wall of server errors says so and when it may try again`() = runTest {
        val lines = mutableListOf<String>()
        val since = Instant.parse("2026-12-22T06:09:00Z")

        saying(lines) {
            freshenChannels(
                ids = listOf("UCa"),
                why = "app opened",
                staleCount = { 1 },
                refresh = { _, _ ->
                    ChannelCheckSummary.HeldAfterServerErrors(
                        since,
                        since.plus(Duration.ofMinutes(30))
                    )
                },
                checkAges = { CheckAges(0, Duration.ofHours(7)) },
            )
        }

        val said = lines.single { "channel freshen" in it }
        assertTrue(said, "not run: the channel feeds answered a wall of server errors at 2026-12-22T06:09:00Z" in said)
        assertTrue(said, "nothing is asked before 2026-12-22T06:39:00Z" in said)
    }

    @Test
    fun `with no subscribed channels known nothing was refreshed and nothing is proved`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())

        freshenChannels(
            ids = emptyList(),
            why = "app opened",
            staleCount = { error("no channels, so nothing to count") },
            refresh = { _, _ -> error("no channels, so nothing to refresh") },
            checkAges = { error("no channels, so no ages") },
        )

        assertEquals("none yet", FirstUses.report().getValue("firstUses"))
    }

    private val feed = """
        <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns="http://www.w3.org/2005/Atom">
         <title>A channel</title>
         <entry>
          <yt:videoId>giTmBaNGaHw</yt:videoId>
          <yt:channelId>UC9-y-6csu5WGm29I7JiwpnA</yt:channelId>
          <title>An upload</title>
          <published>2026-12-11T13:00:20+00:00</published>
         </entry>
        </feed>
    """.trimIndent()
    private val clock = object : Clock() {
        var at: Instant = Instant.parse("2026-12-12T12:00:00Z")
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = at
    }

    private fun fakeFeeds(store: InMemoryChannelLatestStore, asked: MutableList<String>) = ChannelLatestUploads(
        fetcher = { url: HttpUrl ->
            asked += url.value.substringAfter("channel_id=")
            FetchResult.Success(feed)
        },
        store = store,
        clock = clock,
        maxAge = Duration.ofHours(6),
    )

    private suspend fun freshen(uploads: ChannelLatestUploads, ids: List<String>, why: String) =
        freshenChannels(
            ids = ids,
            why = why,
            staleCount = uploads::staleCount,
            refresh = { slice, atMost -> uploads.refresh(slice, atMost = atMost) },
            checkAges = uploads::checkAges,
        )

    private inline fun <T> saying(lines: MutableList<String>, block: () -> T): T {
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "longones") lines += message }
        try {
            return block()
        } finally {
            Diag.sink = previous
        }
    }

    @Test
    fun `one run over 1,634 stale channels checks the 400 stalest and finishes inside its budget`() = runBlocking {
        val store = InMemoryChannelLatestStore()
        val asked = mutableListOf<String>()
        val ids = (0 until DUMP_CHANNELS).map { "UC%04d".format(it) }
        store.put(
            (NEVER_CHECKED until DUMP_CHANNELS).map { n ->
                CheckedChannel(ids[n], null, clock.at.minus(Duration.ofHours(7)).minus(Duration.ofMinutes(n.toLong())))
            },
        )
        val lines = mutableListOf<String>()

        saying(lines) { freshen(fakeFeeds(store, asked), ids, "app opened") }

        assertEquals(CHANNELS_PER_RUN, asked.size)
        val never = (0 until NEVER_CHECKED).map { ids[it] }.toSet()
        val oldest = ((DUMP_CHANNELS - (CHANNELS_PER_RUN - NEVER_CHECKED)) until DUMP_CHANNELS).map { ids[it] }
        assertEquals(never + oldest, asked.toSet())
        val said = lines.single { "channel freshen" in it }
        assertTrue(said, "slice 1 of 5" in said && "checked 400 of 1634 channels" in said)
        assertTrue(said, "stale before=1634 after=1234" in said)
        assertTrue(said, "finished" in said && "stopped at the" !in said)
        assertTrue(said, "oldest check age before=34h (300 never checked), after=32h (0 never checked)" in said)
    }

    @Test
    fun `five runs check every channel once, and each says which slice of the cycle it was`() = runBlocking {
        val store = InMemoryChannelLatestStore()
        val asked = mutableListOf<String>()
        val ids = (0 until DUMP_CHANNELS).map { "UC%04d".format(it) }
        val uploads = fakeFeeds(store, asked)
        val lines = mutableListOf<String>()

        saying(lines) { repeat(RUNS_TO_COVER) { freshen(uploads, ids, "run ${it + 1}") } }

        assertEquals(ids.toSet(), asked.toSet())
        assertEquals("no channel was asked twice", DUMP_CHANNELS, asked.size)
        val slices = lines.filter { "channel freshen" in it }.map { Regex("slice (\\d+) of (\\d+)").find(it)!!.value }
        assertEquals(listOf("slice 1 of 5", "slice 2 of 5", "slice 3 of 5", "slice 4 of 5", "slice 5 of 5"), slices)
    }

    private companion object {
        const val DUMP_CHANNELS = 1_634
        const val NEVER_CHECKED = 300
        const val RUNS_TO_COVER = 5
    }
}
