package com.dewijones92.totum.data.sponsorblock

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class SponsorBlockSegmentSourceTest {

    @Test
    fun `parses segments, dropping malformed entries`() = runTest {
        val body = """
            [{"videoID": "abc123", "segments": [
              {"segment": [12.5, 45.0], "category": "sponsor"},
              {"segment": [100.0, 130.25], "category": "selfpromo"},
              {"segment": [50.0], "category": "broken"},
              {"category": "no-segment"},
              {"segment": [30.0, 20.0], "category": "inverted"}
            ]}]
        """.trimIndent()
        val source = SponsorBlockSegmentSource(fetcher = { FetchResult.Success(body) })

        val segments = source.segmentsFor("abc123")

        assertEquals(
            listOf(
                SkipSegment(12.5.seconds, 45.seconds, SkipCategory.SPONSOR),
                SkipSegment(100.seconds, 130.25.seconds, SkipCategory.SELF_PROMO),
            ),
            segments,
        )
    }

    @Test
    fun `asks with the first letters of the id's hash and the categories, never with the id`() = runTest {
        var requested: HttpUrl? = null
        val source = SponsorBlockSegmentSource(fetcher = { url ->
            requested = url
            FetchResult.Failure("HTTP 404")
        })

        source.segmentsFor("abc123")

        val url = checkNotNull(requested).value
        assertTrue(url, url.startsWith("https://sponsor.ajay.app/api/skipSegments/6ca13?"))
        assertTrue("the id was sent: $url", "abc123" !in url)
        assertTrue(url.contains("category=sponsor"))
        assertTrue(url.contains("category=selfpromo"))
    }

    @Test
    fun `404, network failure, and garbage all fail open to no segments`() = runTest {
        assertTrue(SponsorBlockSegmentSource(fetcher = { FetchResult.Failure("HTTP 404") }).segmentsFor("x").isEmpty())
        assertTrue(SponsorBlockSegmentSource(fetcher = { FetchResult.Failure("timeout") }).segmentsFor("x").isEmpty())
        assertTrue(SponsorBlockSegmentSource(fetcher = { FetchResult.Success("<html>") }).segmentsFor("x").isEmpty())
    }

    /** Turning everything off means no request at all, not a request for nothing. */
    @Test
    fun `no enabled categories fetches nothing`() = runTest {
        var called = false
        val source = SponsorBlockSegmentSource(
            fetcher = {
                called = true
                FetchResult.Success("[]")
            },
            categories = { emptySet() },
        )

        assertTrue(source.segmentsFor("abc123").isEmpty())
        assertTrue("must not call SponsorBlock when nothing is enabled", !called)
    }

    @Test
    fun `only the enabled categories are asked for`() = runTest {
        var requested = ""
        val source = SponsorBlockSegmentSource(
            fetcher = { url ->
                requested = url.value
                FetchResult.Success("[]")
            },
            categories = { setOf(SkipCategory.INTRO, SkipCategory.OUTRO) },
        )

        source.segmentsFor("abc123")

        assertTrue("expected intro in $requested", "category=intro" in requested)
        assertTrue("expected outro in $requested", "category=outro" in requested)
        assertTrue("sponsor was not enabled: $requested", "category=sponsor" !in requested)
    }

    @Test
    fun `a caller can name the categories for one lookup, over the source's own`() = runTest {
        var requested = ""
        val source = SponsorBlockSegmentSource(
            fetcher = { url ->
                requested = url.value
                FetchResult.Success("[]")
            },
            categories = { emptySet() },
        )

        source.lookup("abc123", setOf(SkipCategory.FILLER))

        assertTrue("expected filler in $requested", "category=filler" in requested)
        assertTrue("sponsor was not asked for: $requested", "category=sponsor" !in requested)
    }

    @Test
    fun `segments found are an answer`() = runTest {
        val body = """[{"videoID": "abc123", "segments": [{"segment": [12.5, 45.0], "category": "sponsor"}]}]"""
        val source = SponsorBlockSegmentSource(fetcher = { FetchResult.Success(body) })
        assertEquals(
            SegmentLookup.Answered(listOf(SkipSegment(12.5.seconds, 45.seconds, SkipCategory.SPONSOR))),
            source.lookup("abc123"),
        )
    }

    /** Two made-up ids whose hashes both start with 6a77a, in an answer with all the fields that SponsorBlock sends. */
    @Test
    fun `of the videos that share the letters only the one asked for counts`() = runTest {
        val body = """
            [
              {"videoID": "madeUpId771", "segments": [
                {"category": "sponsor", "actionType": "skip", "segment": [3, 9], "UUID": "a", "videoDuration": 60,
                 "locked": 0, "votes": 1, "description": ""}
              ]},
              {"videoID": "madeUpId2064", "segments": [
                {"category": "outro", "actionType": "skip", "segment": [50.5, 60], "UUID": "b", "videoDuration": 60,
                 "locked": 1, "votes": 4, "description": ""}
              ]}
            ]
        """.trimIndent()
        val asked = mutableListOf<String>()
        val source = SponsorBlockSegmentSource(
            fetcher = { url ->
                asked += url.value.substringAfterLast('/').substringBefore('?')
                FetchResult.Success(body)
            },
        )

        assertEquals(
            SegmentLookup.Answered(listOf(SkipSegment(3.seconds, 9.seconds, SkipCategory.SPONSOR))),
            source.lookup("madeUpId771"),
        )
        assertEquals(
            SegmentLookup.Answered(listOf(SkipSegment(50.5.seconds, 60.seconds, SkipCategory.OUTRO))),
            source.lookup("madeUpId2064"),
        )
        assertEquals(listOf("6a77a", "6a77a"), asked)
    }

    @Test
    fun `an answer with only other videos in it says that there are none`() = runTest {
        val body = """[{"videoID": "ABC123", "segments": [{"segment": [1, 2], "category": "sponsor"}]}]"""
        val source = SponsorBlockSegmentSource(fetcher = { FetchResult.Success(body) })
        assertEquals(SegmentLookup.Answered(emptyList()), source.lookup("abc123"))
    }

    @Test
    fun `an answer of another shape is not an answer`() = runTest {
        val body = """[{"segment": [12.5, 45.0], "category": "sponsor"}]"""
        val source = SponsorBlockSegmentSource(fetcher = { FetchResult.Success(body) })
        assertTrue(source.lookup("abc123") is SegmentLookup.Unavailable)
    }

    @Test
    fun `a 404 is SponsorBlock answering that there are none`() = runTest {
        val source = SponsorBlockSegmentSource(fetcher = { FetchResult.Failure("HTTP 404", httpStatus = 404) })
        assertEquals(SegmentLookup.Answered(emptyList()), source.lookup("abc123"))
    }

    @Test
    fun `a failure to ask is not an answer, so nothing stored is overwritten`() = runTest {
        val offline = SponsorBlockSegmentSource(fetcher = { FetchResult.Failure("Unable to resolve host") })
        assertTrue(offline.lookup("abc123") is SegmentLookup.Unavailable)
        val broken = SponsorBlockSegmentSource(fetcher = { FetchResult.Failure("HTTP 503", httpStatus = 503) })
        assertTrue(broken.lookup("abc123") is SegmentLookup.Unavailable)
    }
}
