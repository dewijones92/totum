package com.dewijones92.totum.trip

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class TripNoticeTest {

    private fun item(id: String, title: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            title,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private val spoilerShield = object : ItemShield {
        override fun face(item: MediaItem) = ItemFace("Neutral title for ${item.id.value}", null, null, shielded = true)
    }

    private fun verdict(vararg skipped: Skipped) = TripVerdict(
        wanted = skipped.size,
        ready = 0,
        stillToCome = 0,
        notFetched = skipped.toList(),
        lowSpace = false,
    )

    @Test
    fun `an item that was not fetched is named by its shielded title, not the real one`() {
        val lines = notFetchedLines(
            verdict(Skipped(item("m1", "Wales win the final 3-1"), "a film is a download you ask for")),
            spoilerShield,
        )

        assertEquals(listOf(NotFetchedLine("Neutral title for m1", "a film is a download you ask for")), lines)
    }

    @Test
    fun `only the first three are listed`() {
        val skipped = (1..5).map { Skipped(item("i$it", "Real $it"), "why $it") }

        val lines = notFetchedLines(verdict(*skipped.toTypedArray()), spoilerShield)

        assertEquals(
            listOf("Neutral title for i1", "Neutral title for i2", "Neutral title for i3"),
            lines.map { it.title }
        )
    }
}
