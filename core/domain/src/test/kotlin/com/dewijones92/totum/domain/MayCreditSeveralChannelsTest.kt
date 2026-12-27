package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MayCreditSeveralChannelsTest {

    private fun video(
        author: String?,
        kind: MediaContentKind = MediaContentKind.STANDARD,
        mediaUrl: String? = "https://www.youtube.com/watch?v=abcdefghijk",
    ) = MediaItem(
        id = MediaItemId("abcdefghijk"),
        sourceId = SourceId("ytfeed:SUBSCRIPTIONS"),
        title = "A video",
        publishedAt = null,
        duration = null,
        author = author,
        mediaUrl = mediaUrl?.let(HttpUrl::of),
        contentKind = kind,
    )

    @Test
    fun `a byline that joins names is a collaboration worth asking about`() {
        assertTrue(video("The Dairy Show and 2 more").mayCreditSeveralChannels())
        assertTrue(video("Harish Gaudin and Harish Gaudin - Hindi").mayCreditSeveralChannels())
    }

    @Test
    fun `a plain channel name is not`() {
        assertFalse(video("The Dairy Show").mayCreditSeveralChannels())
        assertFalse(video("Sandwich + Pickle").mayCreditSeveralChannels())
        assertFalse(video(null).mayCreditSeveralChannels())
    }

    @Test
    fun `music has its own artist chooser, so it is left to that`() {
        assertFalse(video("Nora Simmons and Bill Everley", MediaContentKind.MUSIC).mayCreditSeveralChannels())
    }

    @Test
    fun `an episode of a podcast has one feed, whatever its name says`() {
        assertFalse(
            video("Tam and Jorry Show", mediaUrl = "https://cdn.example/episode.mp3").mayCreditSeveralChannels(),
        )
    }
}
