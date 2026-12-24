package com.dewijones92.totum.innertube.search

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.browse.Continuations
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.SearchTarget
import com.dewijones92.totum.innertube.browse.YouTubeLocale
import com.dewijones92.totum.innertube.browse.parsed
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.feeds.LockupParser
import kotlinx.serialization.json.Json

/**
 * [YouTubeSearch] over InnerTube's public search endpoint.
 *
 * **Attributed to the account when it can be.** Dewi, 2026-08-11: *"authed requests every if
 * sensibly possible"* — his searches are an algorithm input, and an anonymous one credits nobody.
 * So a signed-in search is tried first, as the TV client (the only identity that accepts a bearer).
 *
 * It can only ever improve on the anonymous search, never replace it: an authed attempt that fails
 * OR returns nothing is discarded and the anonymous one runs instead. That matters because nobody
 * here can know whether the TV client answers search with renderers this parser understands — and
 * "no results" is not an error, so without that rule a wrong guess would silently empty the search
 * screen rather than failing visibly. Which path answered is logged, so the next diagnostics report
 * settles it rather than another guess.
 */
public class HttpYouTubeSearch(
    private val client: InnerTubeClient,
    /** The account's token when signed in; null leaves search anonymous, as it was. */
    private val token: suspend () -> AccessToken? = { null },
) : YouTubeSearch {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun searchVideos(query: String, limit: Int, after: PageToken?): SearchVideosResult {
        val target = after?.let { SearchTarget.Continuation(it.value) } ?: SearchTarget.Query(query)
        val from = client.searchLocale()
        val accessToken = token()
        val asked = Asked(query.length, after != null, accessToken != null, from)
        val account = accessToken?.let { asAccount(target, it, from) }
        account?.page?.let { return answered(asked, SearchVideosResult.Success(it), "TV signed-in", null) }
        val skipped = account?.why ?: "no account to search as"
        val result = when (val response = client.search(target, from)) {
            is InnerTubeResponse.Success -> SearchVideosResult.Success(response.parsed { it.toPage() })
            // Search needs no token, so a 401/403 here is YouTube refusing the
            // request rather than a sign-in problem — report it as a failure.
            InnerTubeResponse.Unauthorized -> SearchVideosResult.Failure("rejected")
            is InnerTubeResponse.Failure -> SearchVideosResult.Failure(response.detail)
        }
        return answered(asked, result, "WEB anonymous", skipped)
    }

    private class Asked(val queryChars: Int, val laterPage: Boolean, val signedIn: Boolean, val from: YouTubeLocale)

    private class Attempt(val page: Page<SearchedVideo>?, val why: String?)

    private fun answered(
        asked: Asked,
        result: SearchVideosResult,
        client: String,
        skipped: String?,
    ): SearchVideosResult {
        val outcome = when (result) {
            is SearchVideosResult.Success ->
                "results=${result.page.items.size} moreAfterThis=${result.page.next != null}"
            is SearchVideosResult.Failure -> "failed=${result.detail}"
        }
        val why = skipped?.let { "; the signed-in TV search was not used: $it" }.orEmpty()
        Diag.log(
            "search",
            "video search answered by $client [queryChars=${asked.queryChars} page=" +
                "${if (asked.laterPage) "later" else "first"} signed_in=${asked.signedIn} ${asked.from.describe()}]: " +
                "$outcome$why",
        )
        return result
    }

    /** The signed-in attempt: a page, or no page and why, which means "use the anonymous one". */
    private suspend fun asAccount(target: SearchTarget, accessToken: AccessToken, from: YouTubeLocale): Attempt {
        val response = client.searchAsAccount(target, accessToken, from)
        if (response !is InnerTubeResponse.Success) return Attempt(null, "it was refused ($response)")
        val page = response.parsed { it.toAccountPage() }
        if (page.items.isEmpty()) return Attempt(null, "it parsed to no results")
        return Attempt(page, null)
    }

    /**
     * The signed-in response, which is a DIFFERENT SHAPE from the anonymous one.
     *
     * Measured against the live API on 2026-08-11 with a real token: the TV client answers
     * `/search` with `lockupViewModel` tiles, not the classic `videoRenderer` the WEB client
     * returns — which is why the first attempt at this parsed to nothing and fell back. The
     * lockup shape is already parsed for the channel tabs, so this reuses that rather than
     * growing a third search parser. The classic shape is tried as well, since one response
     * carrying both is cheaper to allow than to find out about later.
     */
    private fun String.toAccountPage(): Page<SearchedVideo> {
        val lockups = LockupParser.videos(this)
        if (lockups.items.isNotEmpty()) {
            return Page(lockups.items.map { it.asSearched() }, lockups.next)
        }
        return toPage()
    }

    /**
     * The continuation is dropped when the page came back empty: YouTube will keep
     * handing out a token forever, and following one that yields nothing is an endless
     * scroll that never adds a row.
     */
    private fun String.toPage(): Page<SearchedVideo> {
        val videos = SearchResultsParser.videos(this)
        if (videos.isEmpty()) return Page.last(videos)
        val root = runCatching { json.parseToJsonElement(this) }.getOrNull() ?: return Page.last(videos)
        return Page(videos, Continuations.find(root))
    }
}

/**
 * A feed tile as a search result. The two types carry the same facts under different names —
 * every field maps straight across, which is what makes reusing the lockup parser honest rather
 * than a squeeze.
 */
private fun FeedVideo.asSearched(): SearchedVideo = SearchedVideo(
    videoId = videoId,
    title = title,
    author = author,
    publishedText = publishedText,
    durationSeconds = durationSeconds,
    thumbnailUrl = thumbnailUrl,
    watchUrl = watchUrl,
    viewsText = viewsText,
    membersOnly = membersOnly,
    kind = kind,
    channelId = channelId,
)
