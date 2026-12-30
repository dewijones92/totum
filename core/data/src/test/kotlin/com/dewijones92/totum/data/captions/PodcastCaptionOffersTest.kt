package com.dewijones92.totum.data.captions

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.CaptionAnswer
import com.dewijones92.totum.data.download.CaptionOffered
import com.dewijones92.totum.data.download.CaptionOffers
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastCaptionOffersTest {

    private val feedUrl = HttpUrl.of("https://example.com/feed.xml")
    private var feedBody = ""
    private val offers = PodcastCaptionOffers(
        TranscriptLoader(HttpTextFetcher { FetchResult.Success(feedBody) }),
    )

    private fun feed(transcripts: String) = """
        <?xml version="1.0"?>
        <rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0"><channel><title>Show</title>
          <item><guid>ep-1</guid><title>Ep</title>$transcripts</item>
        </channel></rss>
    """.trimIndent()

    private val episode = PlayableItem(
        MediaItem(MediaItemId("ep-1"), SourceId(feedUrl.value), "Ep", publishedAt = null, duration = null),
        PlayHandle.Podcast(),
    )

    @Test
    fun `the readable transcripts an episode lists are offered, the first being the original`() = runTest {
        feedBody = feed(
            """<podcast:transcript url="https://example.com/ep1.json" type="application/json" language="en"/>
               <podcast:transcript url="https://example.com/ep1.vtt" type="text/vtt" language="en"/>
               <podcast:transcript url="https://example.com/ep1.html" type="text/html"/>""",
        )

        val offered = offers.offered(episode, heldOnly = true)

        assertEquals(
            listOf(OfferedFormat.VTT to true, OfferedFormat.PODCAST_JSON to false),
            offered.tracks.map { it.format to it.original },
        )
        assertTrue(offered.note, "2 readable transcript(s)" in offered.note)
    }

    @Test
    fun `an episode whose feed lists nothing readable offers nothing, and the note says what was there`() = runTest {
        feedBody = feed("""<podcast:transcript url="https://example.com/ep1.html" type="text/html"/>""")

        val offered = offers.offered(episode, heldOnly = false)

        assertTrue(offered.tracks.isEmpty())
        assertTrue(offered.note, "none of the 1 transcript(s) it lists is in a readable format" in offered.note)
    }

    @Test
    fun `a feed that cannot be read is a failure, not an episode without a transcript`() = runTest {
        feedBody = "not a feed"
        assertEquals(CaptionAnswer.FAILED, offers.offered(episode, heldOnly = false).answer)

        feedBody = feed("")
        assertEquals(CaptionAnswer.SAID, offers.offered(episode, heldOnly = false).answer)
    }

    @Test
    fun `an episode that its feed lists no longer has no captions, and nothing failed`() = runTest {
        feedBody = feed("").replace("ep-1", "ep-2")

        val offered = offers.offered(episode, heldOnly = false)

        assertEquals(CaptionAnswer.SAID, offered.answer)
        assertTrue(offered.note, "does not list the episode any more" in offered.note)
    }

    @Test
    fun `an episode that names no feed offers nothing`() = runTest {
        val noFeed = episode.copy(item = episode.item.copy(sourceId = SourceId("not a url")))

        val offered = offers.offered(noFeed, heldOnly = false)

        assertTrue(offered.tracks.isEmpty())
        assertTrue(offered.note, "names no feed" in offered.note)
    }

    @Test
    fun `the pillar picks the adapter, and neither asks the other`() = runTest {
        val asked = mutableListOf<String>()
        val none = CaptionOffered(emptyList(), "nothing")
        val video = CaptionOffers { _, _ ->
            asked += "video"
            none
        }
        val podcast = CaptionOffers { _, _ ->
            asked += "podcast"
            none
        }
        val routed = RoutedCaptionOffers(video, podcast)
        val watch = episode.copy(handle = PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")))

        routed.offered(episode, heldOnly = false)
        routed.offered(watch, heldOnly = false)

        assertEquals(listOf("podcast", "video"), asked)
    }
}
