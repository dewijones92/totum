package com.dewijones92.totum.data.source

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.player.ChannelCredit
import com.dewijones92.totum.innertube.player.ChannelCreditsResult
import com.dewijones92.totum.innertube.player.YouTubeChannelCredits
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelCreditsTest {

    private val daily = ChannelCredit("UCwWhs_6x42TyRM4Wstoq8HA", "The Dairy Show")
    private val second = ChannelCredit("UC1111111111111111111111", "Rowan Chivers")

    private class Lookup(var answer: ChannelCreditsResult) : YouTubeChannelCredits {
        val asked = mutableListOf<String>()

        override suspend fun creditsOf(videoId: String): ChannelCreditsResult {
            asked += videoId
            return answer
        }
    }

    private fun item(author: String = "The Dairy Show and 2 more") = MediaItem(
        id = MediaItemId("abcdefghijk"),
        sourceId = SourceId("ytfeed:SUBSCRIPTIONS"),
        title = "A collaboration",
        publishedAt = null,
        duration = null,
        author = author,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk"),
    )

    @Test
    fun `each credited channel keeps its own id and name`() = runTest {
        val lookup = Lookup(ChannelCreditsResult.Success(listOf(daily, second)))

        val channels = ChannelCredits(lookup).channelsOf(item())

        assertEquals(listOf("The Dairy Show", "Rowan Chivers"), channels.map { it.title })
        assertEquals(
            listOf(
                "https://www.youtube.com/channel/UCwWhs_6x42TyRM4Wstoq8HA",
                "https://www.youtube.com/channel/UC1111111111111111111111",
            ),
            channels.map { it.channelUrl.value },
        )
        assertEquals(listOf("abcdefghijk"), lookup.asked)
    }

    @Test
    fun `a video is asked about once and remembered`() = runTest {
        val lookup = Lookup(ChannelCreditsResult.Success(listOf(daily, second)))
        val credits = ChannelCredits(lookup)

        credits.channelsOf(item())
        credits.channelsOf(item())

        assertEquals(1, lookup.asked.size)
    }

    @Test
    fun `a failed lookup names no one and is asked again next time`() = runTest {
        val lookup = Lookup(ChannelCreditsResult.Failure("offline"))
        val credits = ChannelCredits(lookup)

        assertTrue(credits.channelsOf(item()).isEmpty())
        lookup.answer = ChannelCreditsResult.Success(listOf(daily, second))

        assertEquals(2, credits.channelsOf(item()).size)
        assertEquals(2, lookup.asked.size)
    }

    @Test
    fun `an item with no watch address is not asked about`() = runTest {
        val lookup = Lookup(ChannelCreditsResult.Success(listOf(daily, second)))

        val channels = ChannelCredits(lookup).channelsOf(item().copy(mediaUrl = null))

        assertTrue(channels.isEmpty())
        assertTrue(lookup.asked.isEmpty())
    }
}
