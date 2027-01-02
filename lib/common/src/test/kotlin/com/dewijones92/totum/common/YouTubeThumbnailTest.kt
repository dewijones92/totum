package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeThumbnailTest {

    @Test
    fun `valid video id builds hqdefault thumbnail url`() {
        assertEquals(
            "https://i.ytimg.com/vi/abc123DEF_0/hqdefault.jpg",
            youTubeThumbnailUrl("abc123DEF_0")?.value,
        )
        assertNull(youTubeThumbnailUrl("short"))
        assertNull(youTubeThumbnailUrl("too-long-video-id"))
    }

    @Test
    fun `custom and variant ytimg urls fall back to hqdefault`() {
        val expected = "https://i.ytimg.com/vi/abc123DEF_0/hqdefault.jpg"
        assertEquals(
            expected,
            "https://i.ytimg.com/vi/abc123DEF_0/hq720_custom_1.jpg".youTubeThumbnailFallback(),
        )
        assertEquals(
            expected,
            "https://i.ytimg.com/vi/abc123DEF_0/hq720_custom_2.jpg?sqp=one&rs=two".youTubeThumbnailFallback(),
        )
        assertEquals(
            expected,
            "https://i.ytimg.com/vi_webp/abc123DEF_0/maxresdefault.webp".youTubeThumbnailFallback(),
        )
        assertEquals(
            expected,
            "https://i4.ytimg.com/vi/abc123DEF_0/sddefault.jpg".youTubeThumbnailFallback(),
        )
        assertEquals(
            expected,
            "https://img.youtube.com/vi/abc123DEF_0/maxresdefault.jpg".youTubeThumbnailFallback(),
        )
        assertEquals(
            expected,
            "https://i.ytimg.com/vi/abc123DEF_0/hqdefault.jpg?sqp=stale".youTubeThumbnailFallback(),
        )
        assertEquals(
            HttpUrl.of(expected),
            HttpUrl.of("https://i.ytimg.com/vi/abc123DEF_0/hq720_custom_1.jpg").youTubeThumbnailFallback(),
        )
    }

    @Test
    fun `canonical hqdefault and non-youtube urls have no fallback so nothing loops`() {
        assertNull("https://i.ytimg.com/vi/abc123DEF_0/hqdefault.jpg".youTubeThumbnailFallback())
        assertNull(HttpUrl.of("https://i.ytimg.com/vi/abc123DEF_0/hqdefault.jpg").youTubeThumbnailFallback())
        assertNull("https://pictures.example/vi/abc123DEF_0/hq720_custom_1.jpg".youTubeThumbnailFallback())
        assertNull("https://pictures.example/art.jpg".youTubeThumbnailFallback())
    }
}
