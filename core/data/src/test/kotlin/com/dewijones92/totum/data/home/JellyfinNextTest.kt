package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.JellyfinListing
import com.dewijones92.totum.domain.EpisodeCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JellyfinNextTest {

    private fun episode(id: String, season: Int, number: Int) = JellyfinItem(
        id = id,
        name = "Episode $number",
        kind = JellyfinKind.EPISODE,
        seriesName = "Blonk",
        seasonNumber = season,
        episodeNumber = number,
        container = "mkv",
    )

    private val library = mapOf<String?, List<JellyfinItem>>(
        null to listOf(
            JellyfinItem("film0000", "Hoof", JellyfinKind.MOVIE),
            JellyfinItem("series00", "Blonk", JellyfinKind.SERIES),
        ),
        "series00" to listOf(
            JellyfinItem("season01", "Season 1", JellyfinKind.SEASON, seriesName = "Blonk"),
            JellyfinItem("season02", "Season 2", JellyfinKind.SEASON, seriesName = "Blonk"),
        ),
        "season01" to listOf(episode("ep0101", 1, 1), episode("ep0102", 1, 2), episode("ep0103", 1, 3)),
        "season02" to listOf(episode("ep0201", 2, 1), episode("ep0202", 2, 2)),
    )

    private var unreadable: String? = null

    private val api = object : JellyfinApi {
        override suspend fun browse(parent: String?, start: Int): HomeAnswer<JellyfinListing> {
            if (parent != null && parent == unreadable) return HomeAnswer.No("no answer", unreachable = true)
            val items = library[parent] ?: return HomeAnswer.No("no such folder")
            return HomeAnswer.Ok(JellyfinListing(parent, "listing", items))
        }

        override fun streamUrl(item: JellyfinItem): HttpUrl =
            HttpUrl.of("https://pi.test/jellyfin/stream/${item.id}.mkv")
    }

    private suspend fun after(season: Int, number: Int) =
        api.episodesAfter("Blonk", EpisodeCode(season, number))?.map { it.item.id.value }

    @Test
    fun `the rest of the season follows an episode in order`() = runTest {
        assertEquals(listOf("jellyfin:ep0102", "jellyfin:ep0103"), after(1, 1))
    }

    @Test
    fun `the last episode of a season is followed by the next season`() = runTest {
        assertEquals(listOf("jellyfin:ep0201", "jellyfin:ep0202"), after(1, 3))
    }

    @Test
    fun `the last episode of the series has nothing after it`() = runTest {
        assertEquals(emptyList<String>(), after(2, 2))
    }

    @Test
    fun `a season that could not be read is unknown, so the next season is not played after episode one`() = runTest {
        unreadable = "season01"
        assertNull(after(1, 1))
    }

    @Test
    fun `seasons that could not be read are unknown, not the end of the series`() = runTest {
        unreadable = "series00"
        assertNull(after(1, 1))
    }

    @Test
    fun `a series that is not in the library is unknown, not empty`() = runTest {
        assertNull(api.episodesAfter("Pimmy", EpisodeCode(1, 1)))
    }
}
