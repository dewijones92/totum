package com.dewijones92.totum.ai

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

/** The songs of a karaoke page are the owner's own (ADR 305): neither played nor starred ones go to an AI. */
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

    private fun starred(id: String, source: SourceId = SourceId("s")) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = source,
            title = "title of $id",
            publishedAt = null,
            duration = null,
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
}
