package com.dewijones92.totum.ai

import com.dewijones92.totum.data.notforme.SuppressedItem
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** The songs of a karaoke page are the owner's own (ADR 305), so an AI is told of none of them. */
class WhatAnAiIsToldOfKaraokeTest {

    private fun listen(id: String) = StatEvent.Listen(
        at = 1,
        playId = "p$id",
        itemId = id,
        title = "title of $id",
        author = "who made $id",
        kind = ListenKind.MUSIC,
        heardMs = 60_000,
    )

    private fun starred(
        id: String,
        source: SourceId = SourceId("s"),
        length: Duration? = null,
    ) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = source,
            title = "title of $id",
            publishedAt = null,
            duration = length,
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `a karaoke song that was sung is not told, and other music is`() {
        val told = listOf<StatEvent>(listen("karaoke:tin-boat"), listen("madeUpSong1")).listensToTell()

        assertEquals(listOf("madeUpSong1"), told.map { it.itemId })
    }

    @Test
    fun `a starred karaoke song is not told, and another star is`() {
        val told = listOf(starred("karaoke:tin-boat", KaraokeIds.SOURCE), starred("episode")).itemsToTell()

        assertEquals(listOf("episode"), told.map { it.item.id.value })
    }

    @Test
    fun `a karaoke song that is not for me is not told, and another title is`() {
        val told = listOf("karaoke:tin-boat", "episode").map { SuppressedItem(it, "title of $it", atMs = 1) }
            .titlesToTell()

        assertEquals(listOf("title of episode"), told)
    }

    @Test
    fun `a long karaoke film in the queue is not summarised in the night, and a long episode is`() {
        val queue = QueueSnapshot(
            listOf(starred("karaoke:tin-boat", KaraokeIds.SOURCE, 20.minutes), starred("episode", length = 20.minutes))
                .map { QueueEntry(it) },
        )

        assertEquals(listOf("episode"), queue.longOnesToTell().map { it.item.id.value })
    }
}
