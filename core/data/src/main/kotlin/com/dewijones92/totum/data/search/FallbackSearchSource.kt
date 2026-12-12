package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PageToken

/**
 * Tries [primary] and falls back to [fallback] when it fails or finds nothing.
 * Keeps two independent backends for one pillar useful without either knowing
 * about the other — used so InnerTube search (which carries upload dates) can
 * fail over to the yt-dlp engine if YouTube changes the response shape.
 */
public class FallbackSearchSource(
    private val primary: SearchSource,
    private val fallback: SearchSource,
) : SearchSource {

    override suspend fun search(query: SearchQuery, limit: Int, after: PageToken?): SearchOutcome =
        when (val result = primary.search(query, limit, after)) {
            is SearchOutcome.Success ->
                if (result.page.items.isEmpty()) {
                    fellBack("the first search found nothing", query, limit, after)
                } else {
                    result
                }
            is SearchOutcome.Failure ->
                fellBack("the first search failed (${result.detail})", query, limit, after)
        }

    private suspend fun fellBack(why: String, query: SearchQuery, limit: Int, after: PageToken?): SearchOutcome {
        val second = fallback.search(query, limit, after)
        val outcome = when (second) {
            is SearchOutcome.Success -> "fallbackResults=${second.page.items.size}"
            is SearchOutcome.Failure -> "fallbackFailed=${second.detail}"
        }
        Diag.log(
            "search",
            "fell back to the yt-dlp search: $why [queryChars=${query.value.length} " +
                "page=${if (after != null) "later" else "first"}]: $outcome",
        )
        return second
    }
}
