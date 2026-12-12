package com.dewijones92.totum.data

import com.dewijones92.totum.data.bbc.IblEpisodesParser
import com.dewijones92.totum.data.channel.ChannelFeedParser
import com.dewijones92.totum.data.phone.google.PickerDurations
import com.dewijones92.totum.data.rss.RssParseResult
import com.dewijones92.totum.data.torrent.parseProwlarr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class MachineDatesTest {

    private val channelFeed = checkNotNull(javaClass.getResource("/youtube-channel-feed.xml")).readText()

    private fun channelDate(stamp: String): Instant? =
        ChannelFeedParser.uploads(channelFeed.replace("2026-09-23T13:00:20+00:00", stamp))
            ?.firstOrNull { it.id.value == "giTmBaNGaHw" }?.publishedAt

    private fun iplayerDate(field: String, stamp: String): Instant? {
        val version = if (field == "first_broadcast_date_time") """"$field":"$stamp"""" else """"x":"y""""
        val release = if (field == "release_date_time") """"$field":"$stamp",""" else ""
        val body = """{"programme_episodes":{"programme":{"id":"b006qjxt","title":"A show"},
            "elements":[{"id":"p0abc123",$release"title":"An episode","versions":[{"kind":"original",$version}]}]}}"""
        val parsed = IblEpisodesParser.parse(body) as RssParseResult.Success
        return parsed.feed.episodes.single().publishedAt
    }

    private fun prowlarrDate(stamp: String): Instant? = parseProwlarr(
        """[{"title":"A film","guid":"magnet:?xt=urn:btih:0123456789abcdef","publishDate":"$stamp"}]""",
    )?.single()?.publishedAt

    @Test
    fun `a channel feed's published date reads with a colon, a Z or none in the offset`() {
        assertEquals(Instant.parse("2026-09-23T13:00:20Z"), channelDate("2026-09-23T13:00:20+00:00"))
        assertEquals(Instant.parse("2026-09-23T13:00:20Z"), channelDate("2026-09-23T13:00:20Z"))
        assertEquals(Instant.parse("2026-09-23T12:00:20Z"), channelDate("2026-09-23T13:00:20+0100"))
    }

    @Test
    fun `an iPlayer episode's dates read as Z, as an offset and with fractional seconds`() {
        assertEquals(
            Instant.parse("2026-12-08T06:00:00Z"),
            iplayerDate("first_broadcast_date_time", "2026-12-08T06:00:00Z"),
        )
        assertEquals(
            Instant.parse("2026-12-08T05:00:00Z"),
            iplayerDate("first_broadcast_date_time", "2026-12-08T06:00:00+01:00"),
        )
        assertEquals(
            Instant.parse("2026-12-08T06:00:00.250Z"),
            iplayerDate("release_date_time", "2026-12-08T06:00:00.25Z"),
        )
    }

    @Test
    fun `a Prowlarr result's publish date reads with Z, fractional seconds and an offset`() {
        assertEquals(Instant.parse("2026-12-08T06:00:00Z"), prowlarrDate("2026-12-08T06:00:00Z"))
        assertEquals(Instant.parse("2026-12-08T06:00:00.123Z"), prowlarrDate("2026-12-08T06:00:00.123Z"))
        assertEquals(Instant.parse("2026-12-08T06:00:00Z"), prowlarrDate("2026-12-08T07:00:00+01:00"))
        assertNull(prowlarrDate("last Tuesday"))
    }

    @Test
    fun `a picker session's expiry reads with up to nine fractional digits and with an offset`() {
        val expected = Instant.parse("2026-12-08T06:00:00Z").toEpochMilli()
        assertEquals(expected, PickerDurations.expiryMs("2026-12-08T06:00:00Z"))
        assertEquals(expected + 123, PickerDurations.expiryMs("2026-12-08T06:00:00.123456789Z"))
        assertEquals(expected, PickerDurations.expiryMs("2026-12-08T07:00:00+01:00"))
        assertNull(PickerDurations.expiryMs("soon"))
        assertNull(PickerDurations.expiryMs(null))
    }
}
