package com.dewijones92.totum.pictures

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.network.LinkHealth
import com.dewijones92.totum.data.pictures.SavedPicture
import com.dewijones92.totum.data.pictures.SavedPictures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath

internal class SavedPictureFetcher(
    private val saved: SavedPicture,
    private val options: Options,
    private val network: Fetcher?,
    private val link: () -> LinkHealth,
    private val loads: PictureLoads,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        if (!saved.sameLink) theNetworksOwn()?.let { return it }
        val health = link()
        val instead = !saved.sameLink || !health.online || health.weak
        loads.drawnFromSaved(instead)
        if (instead) {
            FirstUses.note(
                FirstUses.Feature.SAVED_PICTURE_DRAWN,
                "quality=${health.quality} metered=${health.metered} sameLink=${saved.sameLink}",
                "the saved picture was drawn",
            )
        }
        return SourceFetchResult(
            source = ImageSource(file = saved.file.toOkioPath(), fileSystem = options.fileSystem),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    private suspend fun theNetworksOwn(): FetchResult? {
        if (network == null || !link().online) return null
        return withTimeoutOrNull(NETWORK_FIRST_MS) {
            runCatching { network.fetch() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
    }

    class Factory(
        private val saved: SavedPictures,
        private val network: Fetcher.Factory<Uri>,
        private val link: () -> LinkHealth,
        private val loads: PictureLoads,
    ) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val held = saved.find(data.toString()) ?: return null
            return SavedPictureFetcher(held, options, network.create(data, options, imageLoader), link, loads)
        }
    }

    private companion object {
        const val NETWORK_FIRST_MS = 3_000L
    }
}
