package com.dewijones92.totum.karaoke

import coil3.ImageLoader
import coil3.Uri
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.request.Options
import coil3.toUri
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId

/** Draws a song's picture from wherever the page has it today; lists keep only the song's id. */
internal class KaraokePictureFetcher(
    private val song: KaraokeSongId,
    private val karaoke: Karaoke,
    private val fetch: suspend (Uri) -> FetchResult?,
) : Fetcher {
    override suspend fun fetch(): FetchResult? = karaoke.pictureOf(song)?.let { fetch(it.value.toUri()) }

    class Factory(private val karaoke: Karaoke, private val network: Fetcher.Factory<Uri>) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val song = KaraokeIds.parsePicture(data.toString()) ?: return null
            return KaraokePictureFetcher(song, karaoke) { there ->
                network.create(there, options, imageLoader)?.fetch()
            }
        }
    }
}
