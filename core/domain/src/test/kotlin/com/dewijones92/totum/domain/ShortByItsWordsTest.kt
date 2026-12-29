package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ShortByItsWordsTest {
    private fun item(
        title: String,
        length: Duration? = null,
        link: String? = "https://www.youtube.com/watch?v=abcdefghijk",
        kind: MediaContentKind = MediaContentKind.STANDARD,
    ) = MediaItem(
        id = MediaItemId("abcdefghijk"),
        sourceId = SourceId("shared"),
        title = title,
        publishedAt = null,
        duration = length,
        mediaUrl = link?.let(HttpUrl::of),
        contentKind = kind,
    )

    private fun kindOf(title: String, length: Duration? = null) = item(title, length).asAShortIfItIsOne().contentKind

    @Test
    fun `the tag counts with a length that a short can have`() {
        assertEquals(MediaContentKind.SHORT, kindOf("Tin boats #shorts", 40.seconds))
        assertEquals(MediaContentKind.SHORT, kindOf("#Shorts: tin boats", 3.minutes))
        assertEquals(MediaContentKind.SHORT, kindOf("Tin boats#SHORTS #boats", 3.minutes))
    }

    @Test
    fun `without a length, on a long video, or as part of another word it says nothing`() {
        assertEquals(MediaContentKind.STANDARD, kindOf("Tin boats #shorts"))
        assertEquals(MediaContentKind.STANDARD, kindOf("The best of #shorts", 3.minutes + 1.seconds))
        assertEquals(MediaContentKind.STANDARD, kindOf("Tin boats #shortstories", 40.seconds))
        assertEquals(MediaContentKind.STANDARD, kindOf("Shorts for summer", 40.seconds))
    }

    @Test
    fun `a shorts link always counts`() {
        val shared = item("Tin boats", link = "https://www.youtube.com/shorts/abcdefghijk")
        assertEquals(MediaContentKind.SHORT, shared.asAShortIfItIsOne().contentKind)
    }

    @Test
    fun `a podcast, a stream and a song stay what they are`() {
        listOf(
            item("Ep 4 #shorts", 2.minutes, link = "https://example.com/shorts/4.mp3"),
            item("Ep 4 #shorts", 2.minutes, link = null),
            item("Live now #shorts", 2.minutes, kind = MediaContentKind.LIVE),
            item("Tin boat #shorts", 2.minutes, kind = MediaContentKind.MUSIC),
        ).forEach { assertSame(it, it.asAShortIfItIsOne()) }
    }

    @Test
    fun `it is judged again when the length is learned, whichever way that comes`() {
        val row = item("Tin boats #shorts")

        assertEquals(MediaContentKind.SHORT, row.withLength(40.seconds).contentKind)
        assertEquals(MediaContentKind.STANDARD, row.withLength(20.minutes).contentKind)
        val resolved = item("Tin boats #shorts", 40.seconds, link = "https://media.example.com/stream?id=7")
        assertEquals(MediaContentKind.SHORT, row.fillingSilenceFrom(resolved).contentKind)
        assertEquals(MediaContentKind.SHORT, row.withStreamFrom(resolved).contentKind)
    }

    @Test
    fun `a report says how many wait for a length, without a title`() {
        val rows = listOf(
            item("Tin boats #shorts", 40.seconds).asAShortIfItIsOne(),
            item("Paper boats #shorts"),
            item("The best of #shorts", 20.minutes),
            item("Boats"),
        )
        assertEquals("3 titles say #shorts: 1 count as shorts, 1 have no length yet", rows.shortsToldInWords())
    }
}
