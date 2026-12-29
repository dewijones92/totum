package com.dewijones92.totum.data.rss

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.HarmonyLikeDocumentBuilderFactory
import com.dewijones92.totum.data.labels.NamedPerson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class RssParserTest {

    private val parser = RssParser()

    private fun parseSampleFeed(): ParsedFeed {
        val xml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()
        return (parser.parse(xml) as RssParseResult.Success).feed
    }

    @Test
    fun `parses channel metadata`() {
        val feed = parseSampleFeed()
        assertEquals("The Test Podcast", feed.title)
        assertEquals("A podcast used in tests.", feed.description)
        assertEquals("https://podcast.example.com", feed.websiteUrl)
        assertEquals(3, feed.episodes.size)
    }

    /**
     * The channel's own `itunes:author` — the network behind the show, and a different fact from its
     * title. It was not read at all, so the one place most feeds state their publisher was thrown
     * away before anything downstream could show it.
     */
    @Test
    fun `reads the channel's author, which is the publisher the episodes share`() {
        val xml = """
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel><title>The Rest Is Potatoes</title>
                <itunes:author>Gatehanger</itunes:author>
                <item><title>Ep 214</title></item>
              </channel>
            </rss>
        """.trimIndent()

        assertEquals("Gatehanger", (RssParser().parse(xml) as RssParseResult.Success).feed.author)
    }

    private fun channelImage(channelExtras: String): String? {
        val xml = """
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel><title>Show</title>
                $channelExtras
                <item><title>Ep</title><itunes:image href="https://img.example.com/episode.jpg"/></item>
              </channel>
            </rss>
        """.trimIndent()
        return (parser.parse(xml) as RssParseResult.Success).feed.imageUrl
    }

    @Test
    fun `reads the show's itunes artwork`() {
        assertEquals(
            "https://img.example.com/show.jpg",
            channelImage("""<itunes:image href="https://img.example.com/show.jpg"/>"""),
        )
    }

    @Test
    fun `falls back to the plain RSS image when there is no itunes artwork`() {
        assertEquals(
            "https://img.example.com/rss.png",
            channelImage("<image><url>https://img.example.com/rss.png</url><title>Show</title></image>"),
        )
    }

    @Test
    fun `prefers itunes artwork over the plain RSS image`() {
        assertEquals(
            "https://img.example.com/show.jpg",
            channelImage(
                """<image><url>https://img.example.com/rss.png</url></image>""" +
                    """<itunes:image href="https://img.example.com/show.jpg"/>""",
            ),
        )
    }

    @Test
    fun `an episode's picture is never read as the show's`() {
        assertNull(channelImage(""))
    }

    /** A feed that names no author says null, rather than borrowing its own title. */
    @Test
    fun `a channel with no author is null`() {
        assertNull(parseSampleFeed().author)
    }

    @Test
    fun `parses a fully specified episode`() {
        val episode = parseSampleFeed().episodes[0]
        assertEquals("A Guest Author", episode.author)
        assertEquals("ep-2-guid", episode.guid)
        assertEquals("Episode two: the reckoning", episode.title)
        assertEquals("https://cdn.example.com/ep2.mp3", episode.enclosureUrl)
        assertEquals(Instant.parse("2026-07-10T06:00:00Z"), episode.publishedAt)
        assertEquals(1.hours + 2.minutes + 3.seconds, episode.duration)
        assertEquals("https://podcast.example.com/ep2.jpg", episode.imageUrl)
    }

    @Test
    fun `parses minute-second durations and offset dates`() {
        val episode = parseSampleFeed().episodes[1]
        assertNull(episode.guid)
        assertEquals(42.minutes + 30.seconds, episode.duration)
        assertEquals(Instant.parse("2026-07-01T06:00:00Z"), episode.publishedAt)
    }

    @Test
    fun `broken dates and durations degrade to null, not failure`() {
        val episode = parseSampleFeed().episodes[2]
        assertNull(episode.publishedAt)
        assertNull(episode.duration)
        assertNull(episode.enclosureUrl)
    }

    private fun feedWithDates(vararg pubDates: String): String {
        val items = pubDates.joinToString("") { "<item><title>Ep</title><pubDate>$it</pubDate></item>" }
        return """<rss version="2.0"><channel><title>Dated Show</title>$items</channel></rss>"""
    }

    private fun publishedAtOf(pubDate: String): Instant? =
        (RssParser().parse(feedWithDates(pubDate)) as RssParseResult.Success).feed.episodes.single().publishedAt

    private fun assertDate(expected: String, pubDate: String) =
        assertEquals("pubDate \"$pubDate\"", Instant.parse(expected), publishedAtOf(pubDate))

    @Test
    fun `a date in GMT, +0000, with a one-digit day, no weekday or no seconds still reads`() {
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 2026 06:00:00 GMT")
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 2026 06:00:00 +0000")
        assertDate("2026-12-08T06:00:00Z", "Tue, 8 Dec 2026 06:00:00 GMT")
        assertDate("2026-12-08T06:00:00Z", "08 Dec 2026 06:00:00 GMT")
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 2026 06:00 GMT")
    }

    @Test
    fun `a named US zone is read, so EST is five hours behind and PDT seven`() {
        assertDate("2026-12-08T11:00:00Z", "Tue, 08 Dec 2026 06:00:00 EST")
        assertDate("2026-06-08T10:00:00Z", "Mon, 08 Jun 2026 06:00:00 EDT")
        assertDate("2026-12-08T14:00:00Z", "Tue, 08 Dec 2026 06:00:00 PST")
        assertDate("2026-06-08T13:00:00Z", "Mon, 08 Jun 2026 06:00:00 PDT")
        assertDate("2026-12-08T12:00:00Z", "Tue, 08 Dec 2026 06:00:00 CST")
        assertDate("2026-12-08T13:00:00Z", "Tue, 08 Dec 2026 06:00:00 MST")
    }

    @Test
    fun `UT, UTC and Z are UTC`() {
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 2026 06:00:00 UT")
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 2026 06:00:00 UTC")
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 2026 06:00:00 Z")
    }

    @Test
    fun `British Summer Time and central European zones are read`() {
        assertDate("2026-06-08T05:00:00Z", "Mon, 08 Jun 2026 06:00:00 BST")
        assertDate("2026-12-08T05:00:00Z", "Tue, 08 Dec 2026 06:00:00 CET")
        assertDate("2026-06-08T04:00:00Z", "Mon, 08 Jun 2026 06:00:00 CEST")
    }

    @Test
    fun `a weekday that does not match the date is ignored`() {
        assertDate("2026-12-08T06:00:00Z", "Mon, 08 Dec 2026 06:00:00 GMT")
        assertDate("2026-12-08T06:00:00Z", "Fri, 08 Dec 2026 06:00:00 +0000")
    }

    @Test
    fun `a full weekday name and a full month name are read`() {
        assertDate("2026-12-08T06:00:00Z", "Tuesday, 08 December 2026 06:00:00 GMT")
        assertDate("2026-09-08T06:00:00Z", "Tue, 08 Sept 2026 06:00:00 GMT")
        assertDate("2026-12-08T06:00:00Z", "TUE, 08 DEC 2026 06:00:00 GMT")
    }

    @Test
    fun `an offset written with a colon is read`() {
        assertDate("2026-12-08T05:00:00Z", "Tue, 08 Dec 2026 06:00:00 +01:00")
        assertDate("2026-12-08T11:30:00Z", "Tue, 08 Dec 2026 06:00:00 -05:30")
    }

    @Test
    fun `an ISO-8601 date is read, with an offset, a Z, a space or nothing`() {
        assertDate("2026-12-08T06:00:00Z", "2026-12-08T06:00:00Z")
        assertDate("2026-12-08T05:00:00Z", "2026-12-08T06:00:00+01:00")
        assertDate("2026-12-08T05:00:00Z", "2026-12-08T06:00:00+0100")
        assertDate("2026-12-08T06:00:00Z", "2026-12-08 06:00:00")
        assertDate("2026-12-08T06:00:00.250Z", "2026-12-08T06:00:00.250Z")
        assertDate("2026-12-08T00:00:00Z", "2026-12-08")
    }

    @Test
    fun `double spaces, a tab and a trailing comment do not stop a date reading`() {
        assertDate("2026-12-08T06:00:00Z", "Tue,  08  Dec  2026   06:00:00  +0000")
        assertDate("2026-12-08T06:00:00Z", "  Tue, 08 Dec 2026\t06:00:00 +0000 (UTC)  ")
    }

    @Test
    fun `a two-digit year is read in the window RFC 2822 gives, 00 to 49 as 20xx and 50 to 99 as 19xx`() {
        assertDate("2026-12-08T06:00:00Z", "Tue, 08 Dec 26 06:00:00 GMT")
        assertDate("2049-01-01T00:00:00Z", "Fri, 01 Jan 49 00:00:00 GMT")
        assertDate("1999-12-31T23:59:59Z", "Fri, 31 Dec 99 23:59:59 GMT")
    }

    @Test
    fun `something that is not a date, an impossible day or a zone nobody uses is null`() {
        assertNull(publishedAtOf("not a date"))
        assertNull(publishedAtOf("Tue, 31 Feb 2026 06:00:00 GMT"))
        assertNull(publishedAtOf("Tue, 08 Dec 2026 06:00:00 XYZ"))
        assertNull(publishedAtOf("Tue, 08 Foo 2026 06:00:00 GMT"))
        assertNull(publishedAtOf("Tue, 08 Dec 2026 25:00:00 GMT"))
    }

    @Test
    fun `a feed whose dates cannot be read says so once, with how many and an example, however often it is read`() {
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("episode date" in message) lines += message }
        try {
            val parser = RssParser()
            val xml = feedWithDates("Tue, 08 Dec 2026 06:00:00 GMT", "about teatime", "yesterday", "soon")

            repeat(3) { parser.parse(xml) }
        } finally {
            Diag.sink = previous
        }

        assertEquals(lines.toString(), 1, lines.size)
        assertTrue(lines.single(), lines.single().contains("3 of 4"))
        assertTrue(lines.single(), lines.single().contains("\"about teatime\""))
        assertTrue(lines.single(), lines.single().contains("Dated Show"))
    }

    @Test
    fun `a feed whose dates all read, or whose items carry none, logs nothing about dates`() {
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("episode date" in message) lines += message }
        try {
            RssParser().parse(feedWithDates("Tue, 08 Dec 2026 06:00:00 EST", "2026-12-07T06:00:00Z"))
            RssParser().parse(
                """<rss version="2.0"><channel><title>Undated</title><item><title>Ep</title></item></channel></rss>""",
            )
        } finally {
            Diag.sink = previous
        }

        assertTrue(lines.toString(), lines.isEmpty())
    }

    private fun episodeWith(itunesDuration: String) =
        "<item><title>Ep</title><itunes:duration>$itunesDuration</itunes:duration></item>"

    private fun lengthsOf(vararg itunesDurations: String): List<kotlin.time.Duration?> {
        val items = itunesDurations.joinToString("") { episodeWith(it) }
        val xml = """
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel><title>Show</title>$items</channel>
            </rss>
        """.trimIndent()
        return (parser.parse(xml) as RssParseResult.Success).feed.episodes.map { it.duration }
    }

    @Test
    fun `every itunes duration format is read, whitespace and decimals included`() {
        assertEquals(
            listOf(
                2700.seconds,
                (45 * 60 + 12).seconds,
                (1 * 3600 + 2 * 60 + 3).seconds,
                (2 * 3600 + 5).seconds,
                1234.5.seconds,
                1234.seconds,
                90.seconds,
                null,
                null,
                null,
            ),
            lengthsOf("2700", "45:12", "01:02:03", "2:00:05", "1234.5", "  1234  ", "1:30", "0", "", "about an hour"),
        )
    }

    @Test
    fun `rejects non-xml input`() {
        assertTrue(parser.parse("this is not xml <<<") is RssParseResult.Failure)
    }

    @Test
    fun `rejects xml that is not rss`() {
        assertTrue(parser.parse("""<?xml version="1.0"?><atomish/>""") is RssParseResult.Failure)
    }

    @Test
    fun `rejects a feed without a channel title`() {
        val xml = """<?xml version="1.0"?><rss version="2.0"><channel><item/></channel></rss>"""
        assertTrue(parser.parse(xml) is RssParseResult.Failure)
    }

    @Test
    fun `parses inline Podlove Simple Chapters, allowing a zero start`() {
        val xml = """
            <?xml version="1.0"?>
            <rss version="2.0">
              <channel>
                <title>Chaptered</title>
                <item>
                  <title>Episode with chapters</title>
                  <psc:chapters version="1.2">
                    <psc:chapter start="00:00:00" title="Intro"/>
                    <psc:chapter start="00:01:30.500" title="Topic one"/>
                    <psc:chapter start="12:05" title="Wrap up"/>
                    <psc:chapter title="no start, dropped"/>
                  </psc:chapters>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val chapters = (parser.parse(xml) as RssParseResult.Success).feed.episodes.single().chapters

        assertEquals(3, chapters.size)
        assertEquals(0.seconds, chapters[0].start)
        assertEquals("Intro", chapters[0].title)
        assertEquals(1.minutes + 30.seconds + 500.milliseconds, chapters[1].start)
        assertEquals(12.minutes + 5.seconds, chapters[2].start)
    }

    @Test
    fun `an episode with no chapters has an empty chapter list`() {
        assertTrue(parseSampleFeed().episodes[0].chapters.isEmpty())
    }

    @Test
    fun `reads the Podcasting 2_0 remote chapters URL`() {
        val xml = """
            <?xml version="1.0"?>
            <rss version="2.0"><channel><title>Remote</title>
              <item>
                <title>Ep</title>
                <podcast:chapters url="https://chapters.example.com/ep1.json" type="application/json+chapters"/>
              </item>
            </channel></rss>
        """.trimIndent()

        val episode = (parser.parse(xml) as RssParseResult.Success).feed.episodes.single()

        assertEquals("https://chapters.example.com/ep1.json", episode.chaptersUrl)
        assertTrue(episode.chapters.isEmpty())
    }

    @Test
    fun `reads every Podcasting 2_0 transcript link with its type and language`() {
        val xml = """
            <?xml version="1.0"?>
            <rss version="2.0"><channel><title>Talky</title>
              <item>
                <title>Ep</title>
                <podcast:transcript url="https://t.example.com/ep1.vtt" type="text/vtt" language="en"/>
                <podcast:transcript url="https://t.example.com/ep1.json" type="application/json"/>
                <podcast:transcript url=" " type="text/html"/>
              </item>
            </channel></rss>
        """.trimIndent()

        val episode = (parser.parse(xml) as RssParseResult.Success).feed.episodes.single()

        assertEquals(
            listOf(
                ParsedTranscript("https://t.example.com/ep1.vtt", "text/vtt", "en"),
                ParsedTranscript("https://t.example.com/ep1.json", "application/json", null),
            ),
            episode.transcripts,
        )
    }

    @Test
    fun `rejects doctype declarations (XXE hardening)`() {
        val xml = """
            <?xml version="1.0"?>
            <!DOCTYPE rss [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <rss version="2.0"><channel><title>&xxe;</title></channel></rss>
        """.trimIndent()
        assertTrue(parser.parse(xml) is RssParseResult.Failure)
    }

    @Test
    fun `an old RSS 0_91 feed with the Netscape public DOCTYPE still parses, with nothing fetched`() {
        val xml = """
            <?xml version="1.0"?>
            <!DOCTYPE rss PUBLIC "-//Netscape Communications//DTD RSS 0.91//EN" "http://my.netscape.com/publish/formats/rss-0.91.dtd">
            <rss version="0.91"><channel><title>Old Show</title></channel></rss>
        """.trimIndent()

        assertEquals("Old Show", ((parser.parse(xml)) as RssParseResult.Success).feed.title)
        HarmonyLikeDocumentBuilderFactory.installed {
            assertEquals("Old Show", ((parser.parse(xml)) as RssParseResult.Success).feed.title)
        }
    }

    @Test
    fun `show notes that mention a DOCTYPE or an ENTITY inside a CDATA do not make a feed unreadable`() {
        val xml = """
            <?xml version="1.0"?>
            <rss version="2.0"><channel><title>Web Show</title>
            <description><![CDATA[<!DOCTYPE html><!ENTITY nbsp "x"> notes]]></description></channel></rss>
        """.trimIndent()

        assertEquals("Web Show", (parser.parse(xml) as RssParseResult.Success).feed.title)
    }

    @Test
    fun `a feed reads on Android's Harmony XML parser, and one declaring an entity is refused there too`() {
        val hostile = """
            <?xml version="1.0"?>
            <!DOCTYPE rss [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <rss version="2.0"><channel><title>&xxe;</title></channel></rss>
        """.trimIndent()

        HarmonyLikeDocumentBuilderFactory.installed {
            assertEquals("The Test Podcast", parseSampleFeed().title)
            assertTrue(parser.parse(hostile) is RssParseResult.Failure)
        }
    }

    @Test
    fun `an episode's own people go before the show's, and a trailer says that it is one`() {
        val xml = """
            <?xml version="1.0"?>
            <rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0"
              xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>The Lamp Room</title>
            <podcast:person>Ada Brook</podcast:person>
            <item><title>One</title><podcast:person role="Guest"> Bo Finch </podcast:person></item>
            <item><title>Two</title><itunes:episodeType>Trailer</itunes:episodeType></item>
            </channel></rss>
        """.trimIndent()

        val (one, two) = (parser.parse(xml) as RssParseResult.Success).feed.episodes
        assertEquals(listOf(NamedPerson("Bo Finch", "Guest")), one.people)
        assertEquals(listOf(NamedPerson("Ada Brook", "host")), two.people)
        assertEquals(listOf(false, true), listOf(one.isTrailer, two.isTrailer))
    }
}
