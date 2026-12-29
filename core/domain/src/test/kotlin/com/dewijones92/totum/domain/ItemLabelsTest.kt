package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemLabelsTest {
    private val channel = HttpUrl.of("https://www.youtube.com/channel/UCabcdefghijklmnopqrstuv")
    private val feed = "https://lamps.example.com/feed.xml"

    private fun item(id: String, source: String, channel: HttpUrl? = null) = MediaItem(
        MediaItemId(id),
        SourceId(source),
        "Tin boats $id",
        publishedAt = null,
        duration = null,
        author = "Lamp Room",
        sourceUrl = channel,
    )

    @Test
    fun `always covers one channel or one show, in whatever list its items come`() {
        assertEquals("UCabcdefghijklmnopqrstuv", item("a", "ytfeed:SUBSCRIPTIONS", channel).labelledMaker)
        assertEquals("UCabcdefghijklmnopqrstuv", item("b", "shared", channel).labelledMaker)
        assertEquals(feed, item("c", feed).labelledMaker)
    }

    @Test
    fun `what only shares a list with others has no maker, and a label on that list reaches none of them`() {
        val listings = listOf(TorrentIds.SOURCE.value, "shared", "ytfeed:SUBSCRIPTIONS", "search:ad-hoc-video")
        val several = ItemLabels(voices = Told(Voices.SEVERAL, LabelSource.YOU))
        val known = KnownLabels(ofSources = listings.associateWith { several } + (feed to several))
        listings.forEach { listing ->
            listOf("one", "two").forEach { id ->
                assertNull(listing, item(id, listing).labelledMaker)
                assertEquals(listing, ItemLabels(), known.of(item(id, listing)))
            }
        }
        assertTrue(known.of(item("c", feed)).isConversation)
    }

    @Test
    fun `one answer over another keeps what the first leaves open`() {
        assertEquals(Said(Voices.ONE, Clip.Of()), Said(clip = Clip.Of()).over(Said(Voices.ONE, Clip.Not)))
    }
}
