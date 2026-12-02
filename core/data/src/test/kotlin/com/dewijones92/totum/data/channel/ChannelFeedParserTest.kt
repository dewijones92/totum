package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.testing.HarmonyLikeDocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ChannelFeedParserTest {

    private val realFeed = checkNotNull(javaClass.getResource("/youtube-channel-feed.xml")).readText()

    @Test
    fun `reads the newest upload of a real channel feed`() {
        val latest = checkNotNull(ChannelFeedParser.latest(realFeed))

        assertEquals("giTmBaNGaHw", latest.id.value)
        assertEquals(Instant.parse("2026-09-23T13:00:20Z"), latest.publishedAt)
        assertEquals("What the Labs Kept Secret: The German Wiki & RubyGems Hacks - Computerphile", latest.title)
        assertEquals("Computerphile", latest.author)
        assertEquals("https://www.youtube.com/watch?v=giTmBaNGaHw", latest.mediaUrl?.value)
        assertEquals("https://i4.ytimg.com/vi/giTmBaNGaHw/hqdefault.jpg", latest.thumbnailUrl?.value)
        assertEquals("https://www.youtube.com/channel/UC9-y-6csu5WGm29I7JiwpnA", latest.sourceUrl?.value)
    }

    @Test
    fun `the feed's own view counts are read, each entry its own`() {
        val views = checkNotNull(ChannelFeedParser.uploads(realFeed)).associate { it.id.value to it.viewsText }

        assertEquals("110.9K views", views.getValue("giTmBaNGaHw"))
        assertEquals(setOf("110.9K views", "564.8K views", "489.6K views"), views.values.toSet())
    }

    @Test
    fun `an entry whose statistics are absent or unreadable has no views, not zero`() {
        val withoutStats = realFeed.replace(Regex("<media:statistics[^>]*/>"), "")
        val garbled = realFeed.replace("views=\"110922\"", "views=\"lots\"")

        assertEquals(listOf<String?>(null, null, null), ChannelFeedParser.uploads(withoutStats)?.map { it.viewsText })
        assertNull(ChannelFeedParser.uploads(garbled)?.first { it.id.value == "giTmBaNGaHw" }?.viewsText)
    }

    @Test
    fun `every entry is read, not just the first`() {
        assertEquals(3, ChannelFeedParser.uploads(realFeed)?.size)
    }

    @Test
    fun `the newest is chosen by date, not by position`() {
        val reordered = realFeed.replace("2026-09-23T13:00:20+00:00", "2020-01-01T00:00:00+00:00")

        assertEquals(false, ChannelFeedParser.latest(reordered)?.id?.value == "giTmBaNGaHw")
    }

    @Test
    fun `a channel that has never uploaded has no latest, and is not an error`() {
        val empty = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Quiet</title></feed>"""

        assertEquals(emptyList<Any>(), ChannelFeedParser.uploads(empty))
        assertNull(ChannelFeedParser.latest(empty))
    }

    @Test
    fun `an error page is not a feed`() {
        assertNull(ChannelFeedParser.uploads("<html><body>404</body></html>"))
        assertNull(ChannelFeedParser.uploads("not xml"))
    }

    @Test
    fun `a feed reads on Android's Harmony XML parser, and one declaring an entity is refused there too`() {
        val hostile = """<?xml version="1.0"?><!DOCTYPE feed [<!ENTITY e SYSTEM "file:///etc/passwd">]><feed/>"""

        HarmonyLikeDocumentBuilderFactory.installed {
            assertEquals("giTmBaNGaHw", checkNotNull(ChannelFeedParser.latest(realFeed)).id.value)
            assertNull(ChannelFeedParser.uploads(hostile))
        }
    }
}
