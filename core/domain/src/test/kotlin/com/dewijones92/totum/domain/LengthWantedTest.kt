package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class LengthWantedTest {

    private fun item(
        id: String = "abcdefghijk",
        watch: String? = "https://www.youtube.com/watch?v=abcdefghijk",
        kind: MediaContentKind = MediaContentKind.STANDARD,
        length: kotlin.time.Duration? = null,
    ) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"),
        title = "t",
        publishedAt = null,
        duration = length,
        mediaUrl = watch?.let(HttpUrl::of),
        contentKind = kind,
    )

    @Test
    fun `a YouTube video with no length wants one`() {
        assertTrue(item().wantsALength)
    }

    @Test
    fun `an item that already has a length does not`() {
        assertFalse(item(length = 5.minutes).wantsALength)
    }

    @Test
    fun `a live stream does not, it has the live badge instead`() {
        assertFalse(item(kind = MediaContentKind.LIVE).wantsALength)
    }

    @Test
    fun `an item whose link is not its own YouTube watch page does not`() {
        assertFalse(item(watch = null).wantsALength)
        assertFalse(item(watch = "https://example.com/episode.mp3").wantsALength)
        assertFalse(item(watch = "https://www.youtube.com/watch?v=zzzzzzzzzzz").wantsALength)
    }

    @Test
    fun `a length is filled only into silence`() {
        assertEquals(7.minutes, item().withLength(7.minutes).duration)
        val known = item(length = 5.minutes)
        assertSame(known, known.withLength(7.minutes))
        val silent = item()
        assertSame(silent, silent.withLength(null))
    }
}
