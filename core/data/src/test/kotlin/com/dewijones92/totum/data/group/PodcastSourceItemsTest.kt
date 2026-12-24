package com.dewijones92.totum.data.group

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PodcastSourceItemsTest {
    private val url = HttpUrl.of("https://example.com/feed.xml")
    private val feed = MediaSource.PodcastFeed(SourceId("mine"), "Mine", url)

    private fun episode(source: String, id: String) =
        FakePodcastRepository.sampleEpisode(SourceId(source)).copy(id = MediaItemId(id))

    private val stored = FakePodcastRepository(
        initialEpisodes = listOf(episode("mine", "b"), episode("other", "x"), episode("mine", "a")),
    )

    /** Reading every feed's episodes to show one feed's is what this must not do (ADR 271). */
    private val neverWhole = object : PodcastRepository by stored {
        override fun observeEpisodes(): Flow<List<MediaItem>> = error("the whole episode table was read")
    }

    @Test
    fun `a feed's members are its own stored episodes, in their stored order`() = runBlocking {
        val items = PodcastSourceItems(neverWhole).itemsFor(feed)

        assertEquals(listOf("b", "a"), items.map { it.id.value })
    }

    @Test
    fun `a channel has no podcast episodes`() = runBlocking {
        val channel = MediaSource.VideoChannel(SourceId("mine"), "Mine", url)

        assertEquals(emptyList<MediaItem>(), PodcastSourceItems(neverWhole).itemsFor(channel))
    }
}
