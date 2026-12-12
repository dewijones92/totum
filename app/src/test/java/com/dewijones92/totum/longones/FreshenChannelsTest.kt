package com.dewijones92.totum.longones

import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.channel.ChannelCheckSummary
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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
            refresh = { done },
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
            refresh = { awaitCancellation() },
        )

        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, "staleAfter=1" in proved && "stopped at the 8-minute budget" in proved)
    }

    @Test
    fun `with no subscribed channels known nothing was refreshed and nothing is proved`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())

        freshenChannels(
            ids = emptyList(),
            why = "app opened",
            staleCount = { error("no channels, so nothing to count") },
            refresh = { error("no channels, so nothing to refresh") },
        )

        assertEquals("none yet", FirstUses.report().getValue("firstUses"))
    }
}
