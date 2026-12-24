package com.dewijones92.totum.data.radio

import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentlyHeardTest {

    private fun listen(id: String, at: Long, heardMs: Long) = StatEvent.Listen(
        at = at,
        playId = "$id-$at",
        itemId = id,
        title = "a song",
        kind = ListenKind.MUSIC,
        heardMs = heardMs,
        durationMs = 200_000,
    )

    @Test
    fun `the latest play decides, and a listen too short to count is a skip`() {
        val heard = RecentlyHeard.from(
            listOf(
                listen("a", at = 1, heardMs = 5_000),
                listen("a", at = 9, heardMs = 180_000),
                listen("b", at = 2, heardMs = 180_000),
                listen("b", at = 8, heardMs = 5_000),
            ),
        )

        assertEquals(SongPlay(9, skipped = false), heard.lastPlay("a"))
        assertEquals(SongPlay(8, skipped = true), heard.lastPlay("b"))
        assertEquals(null, heard.lastPlay("never"))
        assertEquals(2, heard.size)
    }
}
