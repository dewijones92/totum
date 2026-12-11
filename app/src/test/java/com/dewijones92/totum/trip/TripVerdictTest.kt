package com.dewijones92.totum.trip

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripVerdictTest {

    private fun item(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun plan(
        wanted: List<PlayableItem>,
        onPhone: Int,
        skipped: List<Skipped> = emptyList(),
        lowSpace: Boolean = false,
    ) = TripPlan(
        wanted = wanted,
        onPhone = onPhone,
        fetching = 0,
        fetch = emptyList(),
        copyFromPi = emptyList(),
        piExtras = emptyList(),
        skipped = skipped,
        failed = 0,
        lowSpace = lowSpace,
    )

    @Test
    fun `everything wanted is on the phone means ready`() {
        val verdict = verdictOf(plan(listOf(item("a"), item("b")), onPhone = 2))

        assertTrue(verdict.allReady)
        assertEquals(0, verdict.stillToCome)
    }

    @Test
    fun `what is neither on the phone nor skipped is still to come, and what was skipped is named`() {
        val film = Skipped(item("film"), "a film or a torrent is a download you ask for")
        val wanted = listOf(item("a"), item("b"), item("c"), item("film"))
        val verdict = verdictOf(plan(wanted, onPhone = 1, skipped = listOf(film)))

        assertFalse(verdict.allReady)
        assertEquals(1, verdict.ready)
        assertEquals(2, verdict.stillToCome)
        assertEquals(listOf(film), verdict.notFetched)
    }

    @Test
    fun `low space is never called ready even when every wanted item is there`() {
        assertFalse(verdictOf(plan(listOf(item("a")), onPhone = 1, lowSpace = true)).allReady)
    }

    @Test
    fun `everything on the phone with low space is its own case, not a shortfall`() {
        val verdict = verdictOf(plan(listOf(item("a"), item("b")), onPhone = 2, lowSpace = true))

        assertEquals(Readiness.EVERYTHING_BUT_LOW_SPACE, verdict.readiness)
    }

    @Test
    fun `readiness is ready, short, or everything but low space`() {
        val both = listOf(item("a"), item("b"))

        assertEquals(Readiness.READY, verdictOf(plan(both, onPhone = 2)).readiness)
        assertEquals(Readiness.NOT_ALL, verdictOf(plan(both, onPhone = 1)).readiness)
        assertEquals(Readiness.NOT_ALL, verdictOf(plan(both, onPhone = 1, lowSpace = true)).readiness)
    }
}
