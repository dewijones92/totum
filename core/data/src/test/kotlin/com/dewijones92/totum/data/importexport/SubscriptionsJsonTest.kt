package com.dewijones92.totum.data.importexport

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class SubscriptionsJsonTest {

    private val exporter = SubscriptionsJsonExporter()

    private fun podcast(title: String, feed: String, website: String? = null, subscribedAt: Instant = Instant.EPOCH) =
        Subscription(
            source = MediaSource.PodcastFeed(
                id = SourceId(feed),
                title = title,
                feedUrl = HttpUrl.of(feed),
                websiteUrl = website?.let(HttpUrl::of),
            ),
            subscribedAt = subscribedAt,
        )

    private fun channel(title: String, url: String) = MediaSource.VideoChannel(
        id = SourceId(url),
        title = title,
        channelUrl = HttpUrl.of(url),
    )

    private fun export(podcasts: List<Subscription>, channels: List<MediaSource.VideoChannel>): SubscriptionsJson =
        Json.decodeFromString(SubscriptionsJson.serializer(), exporter.export(podcasts, channels))

    @Test
    fun `a podcast entry carries its feed identity and when it was subscribed`() {
        val document = export(
            listOf(
                podcast(
                    "A Show",
                    "https://feeds.example.com/a.xml",
                    "https://a.example.com",
                    Instant.ofEpochMilli(42),
                ),
            ),
            emptyList(),
        )

        assertEquals(SubscriptionsJson.CURRENT_VERSION, document.version)
        val entry = document.subscriptions.single()
        assertEquals(SubscriptionJson.TYPE_PODCAST, entry.type)
        assertEquals("A Show", entry.title)
        assertEquals("https://feeds.example.com/a.xml", entry.feedUrl)
        assertEquals("https://a.example.com", entry.websiteUrl)
        assertEquals(42L, entry.subscribedAtEpochMs)
        assertNull(entry.channelId)
    }

    @Test
    fun `a channel entry carries its UC id from the channel URL`() {
        val document = export(
            emptyList(),
            listOf(channel("A Chan", "https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa")),
        )

        val entry = document.subscriptions.single()
        assertEquals(SubscriptionJson.TYPE_YOUTUBE_CHANNEL, entry.type)
        assertEquals("A Chan", entry.title)
        assertEquals("UCaaaaaaaaaaaaaaaaaaaaaa", entry.channelId)
        assertEquals("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa", entry.channelUrl)
        assertNull(entry.feedUrl)
        assertNull(entry.subscribedAtEpochMs)
    }

    @Test
    fun `entries are ordered by type then title, podcasts first`() {
        val document = export(
            listOf(
                podcast("Zebra Cast", "https://feeds.example.com/z.xml"),
                podcast("apple cast", "https://feeds.example.com/a.xml"),
            ),
            listOf(channel("A Chan", "https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa")),
        )

        assertEquals(
            listOf("apple cast", "Zebra Cast", "A Chan"),
            document.subscriptions.map { it.title },
        )
    }

    @Test
    fun `an empty subscription list exports as an empty document`() {
        val document = export(emptyList(), emptyList())

        assertEquals(SubscriptionsJson.CURRENT_VERSION, document.version)
        assertEquals(emptyList<SubscriptionJson>(), document.subscriptions)
    }
}
