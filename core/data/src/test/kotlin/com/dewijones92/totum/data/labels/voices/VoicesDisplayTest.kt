package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.IPlayer
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Told
import com.dewijones92.totum.domain.Voices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicesDisplayTest {
    private val feed = "https://lamps.example.com/feed.xml"
    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=made-up-001")

    private fun video(id: String = "made-up-001", kind: MediaContentKind = MediaContentKind.STANDARD) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("ytfeed:SUBSCRIPTIONS"),
        title = "Tide tables",
        publishedAt = null,
        duration = null,
        mediaUrl = watch,
        contentKind = kind,
    )

    private fun episode(id: String = "ep-1", source: String = feed) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(source),
        title = "Harbour log",
        publishedAt = null,
        duration = null,
    )

    @Test
    fun `classified items show conversation or one person regardless of askWhoTalks`() {
        val conversation = ItemLabels(voices = Told(Voices.SEVERAL, LabelSource.AI))
        val onePerson = ItemLabels(voices = Told(Voices.ONE, LabelSource.AI))
        val byHand = ItemLabels(voices = Told(Voices.ONE, LabelSource.YOU))

        assertEquals(
            VoicesDisplay.CONVERSATION,
            voicesDisplay(video(), MediaKind.VIDEO, conversation, VoicesOutcome.SEVERAL, askWhoTalks = false),
        )
        assertEquals(
            VoicesDisplay.ONE_PERSON,
            voicesDisplay(video(), MediaKind.VIDEO, onePerson, VoicesOutcome.ONE, askWhoTalks = false),
        )
        assertEquals(
            VoicesDisplay.ONE_PERSON,
            voicesDisplay(episode(), MediaKind.PODCAST, byHand, asked = null, askWhoTalks = true),
        )
    }

    @Test
    fun `unprocessed eligible items show waiting only when askWhoTalks is on`() {
        assertEquals(
            VoicesDisplay.WAITING,
            voicesDisplay(video(), MediaKind.VIDEO, ItemLabels(), asked = null, askWhoTalks = true),
        )
        assertEquals(
            VoicesDisplay.WAITING,
            voicesDisplay(episode(), MediaKind.PODCAST, ItemLabels(), asked = null, askWhoTalks = true),
        )
        assertNull(voicesDisplay(video(), MediaKind.VIDEO, ItemLabels(), asked = null, askWhoTalks = false))
        assertNull(voicesDisplay(episode(), MediaKind.PODCAST, ItemLabels(), asked = null, askWhoTalks = false))
    }

    @Test
    fun `music, audiobooks, live streams, external items and owner files stay quiet when unprocessed`() {
        val quiet = listOf(
            video(kind = MediaContentKind.MUSIC) to MediaKind.VIDEO,
            video(kind = MediaContentKind.AUDIOBOOK) to MediaKind.VIDEO,
            video(kind = MediaContentKind.LIVE) to MediaKind.VIDEO,
            episode(id = "torrent:abc:1") to MediaKind.PODCAST,
            episode(id = "jellyfin:42") to MediaKind.PODCAST,
            episode(id = "phone:audio:9") to MediaKind.PODCAST,
            episode(id = "karaoke:made-up-song") to MediaKind.PODCAST,
            episode(id = "ep-no-feed", source = "shared") to MediaKind.PODCAST,
            episode(id = "bbc:m0000001").copy(mediaUrl = IPlayer.episodeUrl("m0000001")) to MediaKind.PODCAST,
        )
        quiet.forEach { (item, pillar) ->
            assertNull(item.id.value, voicesDisplay(item, pillar, ItemLabels(), asked = null, askWhoTalks = true))
        }
    }

    @Test
    fun `checked items that could not be classified show cannot tell, while retryable ones wait when enabled`() {
        val settled = listOf(
            VoicesOutcome.NOT_SAID,
            VoicesOutcome.NOT_ENGLISH,
            VoicesOutcome.TOO_SHORT,
            VoicesOutcome.NEARLY_ALL_SKIPPED,
            VoicesOutcome.NO_TRANSCRIPT,
        )
        settled.forEach { outcome ->
            assertEquals(
                outcome.name,
                VoicesDisplay.CANNOT_TELL,
                voicesDisplay(video(), MediaKind.VIDEO, ItemLabels(), asked = outcome, askWhoTalks = true),
            )
            assertEquals(
                outcome.name,
                VoicesDisplay.CANNOT_TELL,
                voicesDisplay(video(), MediaKind.VIDEO, ItemLabels(), asked = outcome, askWhoTalks = false),
            )
        }

        val retryable = listOf(
            VoicesOutcome.NO_TRANSCRIPT_YET,
            VoicesOutcome.TRANSCRIPT_NOT_FETCHED,
            VoicesOutcome.NO_ANSWER,
            VoicesOutcome.SECTIONS_NOT_FETCHED,
        )
        retryable.forEach { outcome ->
            assertEquals(
                outcome.name,
                VoicesDisplay.WAITING,
                voicesDisplay(video(), MediaKind.VIDEO, ItemLabels(), asked = outcome, askWhoTalks = true),
            )
            assertEquals(
                outcome.name,
                VoicesDisplay.CANNOT_TELL,
                voicesDisplay(video(), MediaKind.VIDEO, ItemLabels(), asked = outcome, askWhoTalks = false),
            )
        }
    }

    @Test
    fun `an owner file labelled by hand still displays its label`() {
        val own = episode(id = "phone:audio:9")
        val byHand = ItemLabels(voices = Told(Voices.SEVERAL, LabelSource.YOU))
        assertEquals(
            VoicesDisplay.CONVERSATION,
            voicesDisplay(own, MediaKind.PODCAST, byHand, asked = null, askWhoTalks = true),
        )
    }
}
