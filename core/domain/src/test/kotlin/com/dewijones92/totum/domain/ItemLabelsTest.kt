package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemLabelsTest {
    private val channel = HttpUrl.of("https://www.youtube.com/channel/UCabcdefghijklmnopqrstuv")
    private val feed = "https://lamps.example.com/feed.xml"
    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=made-up-001")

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

    @Test
    fun `only eligible videos and podcast episodes can be asked who talks at home`() {
        val video = item("made-up-001", "ytfeed:SUBSCRIPTIONS").copy(mediaUrl = watch)
        val podcast = item("ep-1", feed)
        assertTrue(video.canAskWhoTalks(MediaKind.VIDEO))
        assertTrue(PlayableItem(video, PlayHandle.Video(watch)).canAskWhoTalks())
        assertTrue(podcast.canAskWhoTalks(MediaKind.PODCAST))
        assertTrue(PlayableItem(podcast, PlayHandle.Podcast()).canAskWhoTalks())

        assertFalse(video.copy(contentKind = MediaContentKind.MUSIC).canAskWhoTalks(MediaKind.VIDEO))
        assertFalse(video.copy(contentKind = MediaContentKind.AUDIOBOOK).canAskWhoTalks(MediaKind.VIDEO))
        assertFalse(video.copy(contentKind = MediaContentKind.LIVE).canAskWhoTalks(MediaKind.VIDEO))
        assertFalse(item("torrent:abc:1", feed).canAskWhoTalks(MediaKind.PODCAST))
        assertFalse(item("jellyfin:9", feed).canAskWhoTalks(MediaKind.PODCAST))
        assertFalse(item("phone:audio:42", feed).canAskWhoTalks(MediaKind.PODCAST))
        assertFalse(item("karaoke:made-up-song", feed).canAskWhoTalks(MediaKind.PODCAST))
        assertFalse(item("ep-2", "shared").canAskWhoTalks(MediaKind.PODCAST))
        assertFalse(
            item("bbciplayer", feed).copy(
                mediaUrl = IPlayer.episodeUrl("m0000001"),
            ).canAskWhoTalks(MediaKind.PODCAST),
        )
    }

    @Test
    fun `isOnePerson and isConversation stay distinct`() {
        val one = ItemLabels(voices = Told(Voices.ONE, LabelSource.AI))
        val several = ItemLabels(voices = Told(Voices.SEVERAL, LabelSource.AI))
        assertTrue(one.isOnePerson)
        assertFalse(one.isConversation)
        assertTrue(several.isConversation)
        assertFalse(several.isOnePerson)
    }
}
