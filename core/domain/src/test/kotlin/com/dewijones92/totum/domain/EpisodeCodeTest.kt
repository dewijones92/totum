package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeCodeTest {

    @Test
    fun `each way of writing an episode is read, wherever it stands`() {
        assertEquals(EpisodeCode(2, 3), episodeCodeOf("A Show S02 E03"))
        assertEquals(EpisodeCode(2, 3), episodeCodeOf("a.show.s02.e03.720p"))
        assertEquals(EpisodeCode(2, 3), episodeCodeOf("S02 - E03"))
        assertEquals(EpisodeCode(2, 3), episodeCodeOf("S02E03"))
        assertEquals(EpisodeCode(1, 104), episodeCodeOf("A Show s1e104 720p"))
        assertEquals(EpisodeCode(1, 4), episodeCodeOf("a.show.1x04"))
        assertEquals(EpisodeCode(10, 12), episodeCodeOf("10X12 A Show"))
    }

    @Test
    fun `a name with no episode in it has no code`() {
        listOf("", "x", "1x", "e1", "Season 2", "1x4", "2x4y3", "Exeter 1 x 2", "123x456").forEach {
            assertNull(it, episodeCodeOf(it))
        }
        listOf("Jobs2 E03", "S02 E2021", "S02 and E03").forEach { assertNull(it, episodeCodeOf(it)) }
    }
}
