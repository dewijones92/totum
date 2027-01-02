package com.dewijones92.totum.ui.common

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.dewijones92.totum.data.torrent.sendingTheHomeToken
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.karaoke.KaraokePictureFetcher
import com.dewijones92.totum.phonemedia.PhoneThumbnailFetcher
import com.dewijones92.totum.pictures.PicturesOnThisPhone
import com.dewijones92.totum.pictures.SavedPictureFetcher
import com.dewijones92.totum.pictures.YouTubeThumbnailFallbackFetcher
import okhttp3.OkHttpClient

internal fun homeServerImageClient(): OkHttpClient = OkHttpClient.Builder()
    .sendingTheHomeToken()
    .build()

internal fun homeServerAwareImageLoader(
    context: PlatformContext,
    pictures: PicturesOnThisPhone?,
    karaoke: Karaoke,
): ImageLoader {
    val network = OkHttpNetworkFetcherFactory(callFactory = { pictures?.client ?: homeServerImageClient() })
    return ImageLoader.Builder(context)
        .components {
            add(PhoneThumbnailFetcher.Factory(context))
            add(KaraokePictureFetcher.Factory(karaoke, network))
            if (pictures != null) {
                add(SavedPictureFetcher.Factory(pictures.saved, network, pictures::link, pictures.loads))
            }
            add(YouTubeThumbnailFallbackFetcher.Factory(network))
            add(network)
        }
        .apply { if (pictures != null) eventListener(pictures.loads.listener) }
        .crossfade(true)
        .build()
}
