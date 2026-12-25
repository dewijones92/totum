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

    override suspend fun search(query: SearchQuery, limit: Int, after: PageToken?): SearchOutcome {
        val result = primary.search(query, limit, after)
        if (after != null) return result
        return when (result) {
            is SearchOutcome.Success ->
                if (result.page.items.isEmpty()) {
                    fellBack("the first search found nothing", query, limit)
                } else {
                    result
                }
            is SearchOutcome.Failure -> fellBack("the first search failed (${result.detail})", query, limit)
        }
    }

    private suspend fun fellBack(why: String, query: SearchQuery, limit: Int): SearchOutcome {
        val second = fallback.search(query, limit, after = null)
        val outcome = when (second) {
            is SearchOutcome.Success -> "fallbackResults=${second.page.items.size}"
            is SearchOutcome.Failure -> "fallbackFailed=${second.detail}"
        }
        Diag.log(
            "search",
            "fell back to the yt-dlp search: $why [queryChars=${query.value.length} page=first]: $outcome",
        )
        return second
    }
}
