package com.dewijones92.totum.music

import com.dewijones92.totum.common.Busy
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.SEVERAL_ARTISTS
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.ui.common.artistPage
import com.dewijones92.totum.ui.common.artistsPage
import com.dewijones92.totum.ui.common.radioVideoId

class ArtistCredits(
    private val catalogue: YouTubeMusicCatalogue,
    private val operations: Operations? = null,
    private val finding: (String) -> String = { it },
) {

    /** Only a song of YouTube has its artists there to be asked for. */
    fun needsAsking(item: MediaItem): Boolean = idToAsk(item) != null

    private fun idToAsk(item: MediaItem): String? =
        item.radioVideoId()?.takeIf { item.author?.let(SEVERAL_ARTISTS::containsMatchIn) == true }

    private val known = HashMap<String, MusicPage?>()

    suspend fun pageFor(item: MediaItem): MusicPage? {
        val single = item.artistPage() ?: return null
        val id = idToAsk(item) ?: return single
        known[id]?.let { return it }
        if (operations?.isRunning("artists:$id") == true) {
            Diag.log("nav", "artists of $id: already being looked up; tap ignored")
            return null
        }
        val answer = operations.showing("artists:$id", finding(item.title)) {
            Busy.during("artists of $id") { catalogue.radio(RadioSeed.forSong(id), null) }
        }
        val song = (answer as? MusicResult.Success)?.value?.songs?.firstOrNull { it.videoId == id }
        val page = artistsPage(song?.artists.orEmpty(), item.title, single)
        val credited = song?.artists?.map { it.name } ?: answer
        Diag.log("nav", "artists of $id \"${item.author}\": YouTube Music credits $credited -> ${page?.label}")
        if (answer is MusicResult.Success) known[id] = page
        return page
    }
}
