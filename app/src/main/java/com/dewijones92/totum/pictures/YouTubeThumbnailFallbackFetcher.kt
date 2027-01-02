package com.dewijones92.totum.pictures

import coil3.ImageLoader
import coil3.Uri
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.network.HttpException
import coil3.request.Options
import coil3.toUri
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.youTubeThumbnailFallback
import kotlinx.coroutines.CancellationException

internal class YouTubeThumbnailFallbackFetcher(
    private val primary: Fetcher,
    private val fallback: suspend () -> FetchResult?,
) : Fetcher {
    override suspend fun fetch(): FetchResult? = try {
        primary.fetch()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: HttpException) {
        if (!isGoneForGood(failure)) throw failure
        Diag.log("pictures", "dewidebug thumbnail http ${failure.response.code}, falling back to hqdefault")
        fallback()
    }

    class Factory(private val network: Fetcher.Factory<Uri>) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val fallbackUrl = data.toString().youTubeThumbnailFallback() ?: return null
            val primary = network.create(data, options, imageLoader) ?: return null
            return YouTubeThumbnailFallbackFetcher(primary) {
                network.create(fallbackUrl.toUri(), options, imageLoader)?.fetch()
            }
        }
    }
}
