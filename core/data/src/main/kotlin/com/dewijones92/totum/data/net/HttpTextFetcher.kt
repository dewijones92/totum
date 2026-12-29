package com.dewijones92.totum.data.net

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.LabelledText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Port for fetching a text document over HTTP (feeds, search APIs, …);
 * nothing above this layer talks HTTP directly.
 *
 * [fetchIfChanged] is the same fetch asking "has it changed since these validators?" (an `ETag` and
 * a `Last-Modified` the server gave last time). An implementation that cannot ask answers with a full
 * fetch, so a caller can always use it.
 */
public fun interface HttpTextFetcher {
    public suspend fun fetch(url: HttpUrl): FetchResult

    public suspend fun fetchIfChanged(url: HttpUrl, known: FeedValidators): ConditionalFetch =
        when (val fetched = fetch(url)) {
            is FetchResult.Success -> ConditionalFetch.Changed(fetched.body, FeedValidators.NONE)
            is FetchResult.Failure -> ConditionalFetch.Failed(fetched)
        }
}

public sealed interface FetchResult {
    public data class Success(val body: String) : FetchResult

    /**
     * [retryAfterS] is what the server asked for in `Retry-After`, when it said it in seconds. [kind] is the exception's
     * class. Unlike [detail] it never names the host.
     */
    public data class Failure(
        val detail: String,
        val httpStatus: Int? = null,
        val retryAfterS: Long? = null,
        val kind: String? = null,
    ) : FetchResult
}

/** OkHttp-backed [HttpTextFetcher]. With [userAgent] it says who asks, for a service that wants to know. */
public class OkHttpTextFetcher(
    private val client: OkHttpClient,
    private val userAgent: String? = null,
) : HttpTextFetcher {

    override suspend fun fetch(url: HttpUrl): FetchResult =
        when (val fetched = fetchIfChanged(url, FeedValidators.NONE)) {
            is ConditionalFetch.Changed -> FetchResult.Success(fetched.body)
            ConditionalFetch.NotModified -> FetchResult.Failure("HTTP $NOT_MODIFIED", httpStatus = NOT_MODIFIED)
            is ConditionalFetch.Failed -> fetched.failure
        }

    override suspend fun fetchIfChanged(url: HttpUrl, known: FeedValidators): ConditionalFetch =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url.value).apply {
                userAgent?.let { header("User-Agent", it) }
                known.etag?.let { header("If-None-Match", it) }
                known.lastModified?.let { header("If-Modified-Since", it) }
            }.build()
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.code == NOT_MODIFIED && !known.isEmpty -> ConditionalFetch.NotModified
                        response.isSuccessful -> ConditionalFetch.Changed(
                            LabelledText.decode(response.body.bytes(), response.body.contentType()?.charset()),
                            FeedValidators(response.header("ETag"), response.header("Last-Modified")),
                        )
                        else -> ConditionalFetch.Failed(
                            FetchResult.Failure(
                                "HTTP ${response.code}",
                                httpStatus = response.code,
                                retryAfterS = response.header("Retry-After")?.toLongOrNull(),
                            )
                        )
                    }
                }
            } catch (e: IOException) {
                ConditionalFetch.Failed(
                    FetchResult.Failure(e.message ?: "network error", kind = e.javaClass.simpleName),
                )
            }
        }

    private companion object {
        const val NOT_MODIFIED = 304
    }
}
