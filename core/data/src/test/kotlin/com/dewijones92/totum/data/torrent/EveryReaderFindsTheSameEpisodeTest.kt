package com.dewijones92.totum.data.torrent

import com.dewijones92.totum.domain.EpisodeCode
import com.dewijones92.totum.domain.episodeCodeOf
import org.junit.Assert.assertEquals
import org.junit.Test

class EveryReaderFindsTheSameEpisodeTest {

    /** [code] is null where there is no episode, and [title] is what a search and a poster are looked up by. */
    private class Row(val name: String, val code: EpisodeCode?, val title: String, val key: String?)

    private val third = EpisodeCode(1, 3)

    private val episodes = listOf(
        Row("Slow Otters S01E03", third, "Slow Otters", "slow otters s01e03"),
        Row("Slow Otters s1e3", third, "Slow Otters", "slow otters s01e03"),
        Row("Slow Otters S01 E03", third, "Slow Otters", "slow otters s01e03"),
        Row("Slow Otters 1x03", third, "Slow Otters", "slow otters s01e03"),
        Row("Slow Otters 01X03", third, "Slow Otters", "slow otters s01e03"),
        Row("Slow Otters 1x03 1920x1080", third, "Slow Otters", "slow otters s01e03"),
        Row("Slow Otters 2019 1x03", third, "Slow Otters", "slow otters 2019"),
    )

    private val noEpisodes = listOf(
        Row("Slow Otters 1920x1080 x264", null, "Slow Otters 1920x1080 x264", null),
        Row("Slow Otters 2x4 1080p", null, "Slow Otters 2x4", "slow otters 2x4"),
        Row("Slow Otters 2019 x265", null, "Slow Otters", "slow otters 2019"),
        Row("Slow Otters 2024-10-12 720p", null, "Slow Otters", "slow otters 2024"),
        Row("Slow Otters DDP5.1x264 720p", null, "Slow Otters DDP5 1x264", "slow otters ddp5 1x264"),
    )

    private fun askedFor(query: String) = Torrentio.Asked.of(query).let { EpisodeCode(it.season, it.episode) }

    private fun titleOf(name: String) = ReleaseName(name).title.joinToString(" ")

    @Test
    fun `an episode is the same one to a list, a search and a release's name, however it is written`() {
        episodes.forEach { row ->
            assertEquals(row.name, row.code, episodeCodeOf(row.name))
            assertEquals(row.name, row.code, askedFor(row.name))
            assertEquals(row.name, true, ReleaseName(row.name).singleEpisode)
            assertEquals(row.name, row.key, ReleaseName(row.name).key)
            assertEquals(row.name, row.title, titleOf(row.name))
        }
    }

    @Test
    fun `sizes, years, dates and codecs are no episodes to any of them`() {
        noEpisodes.forEach { row ->
            assertEquals(row.name, null, episodeCodeOf(row.name))
            assertEquals(row.name, EpisodeCode(1, 1), askedFor(row.name))
            assertEquals(row.name, false, ReleaseName(row.name).singleEpisode)
            assertEquals(row.name, row.key, ReleaseName(row.name).key)
            assertEquals(row.name, row.title, titleOf(row.name))
        }
    }

    @Test
    fun `where 10x10 may be a film's own name, a search and a release's name are read as before`() {
        listOf("10x10 2018 1080p", "The 10x10 Story 2018 1080p").forEach { film ->
            assertEquals(film, EpisodeCode(1, 1), askedFor(film))
            assertEquals(film, false, ReleaseName(film).isSeries)
        }
        assertEquals("10x10 2018", ReleaseName("10x10 2018 1080p").key)
        assertEquals("the 10x10 story 2018", ReleaseName("The 10x10 Story 2018 1080p").key)
        assertEquals("10x10", Torrentio.Asked.of("10x10").title)
    }

    @Test
    fun `a file with two episodes in it is not taken for the first of them`() {
        assertEquals("slow otters s01e02e03", ReleaseName("Slow Otters S01E02E03 1080p").key)
        assertEquals(EpisodeCode(1, 1), askedFor("Slow Otters S01E02E03"))
        listOf("S01E02E03", "S01 E01-E10", "S01 E01 - 10", "1x01-1x10").forEach { several ->
            assertEquals(several, false, ReleaseName("Slow Otters $several 1080p").singleEpisode)
        }
    }

    @Test
    fun `what is left to search for has no episode in it`() {
        listOf("Slow Otters S01 E03", "Slow Otters 1x03", "Slow Otters S01E03").forEach { query ->
            assertEquals("Slow Otters", Torrentio.Asked.of(query).title)
        }
    }
}
