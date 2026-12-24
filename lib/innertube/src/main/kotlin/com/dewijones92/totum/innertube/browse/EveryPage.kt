package com.dewijones92.totum.innertube.browse

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.AccessTokenResult
import com.dewijones92.totum.innertube.auth.YouTubeAccount

/** One page's items plus where the next page starts, or null when there is no more. */
internal data class ListPage<T>(val items: List<T>, val next: PageToken?)

internal sealed interface WholeList<out T> {
    /** [complete] is false whenever the walk stopped short of the list's own end, whatever the reason. */
    data class Read<T>(val items: List<T>, val complete: Boolean) : WholeList<T>
    data object SignedOut : WholeList<Nothing>
    data class Failure(val detail: String) : WholeList<Nothing>
}

/**
 * Reads one of the account's lists to its end, a page after a page. A TV grid arrives one
 * screenful at a time with a continuation token for the rest, so reading only the first
 * response makes the app's idea of the list whatever fitted on page one.
 */
internal class EveryPage(
    private val account: YouTubeAccount,
    private val innerTube: InnerTubeClient,
    private val tag: String,
    private val maxPages: Int,
    /** Whether an empty last page is this list's known way to end, not a shape the parser cannot read. */
    private val mayEndEmpty: Boolean = false,
) {
    suspend fun <T : Any> of(
        browseId: String,
        keyOf: (T) -> String,
        parse: (String) -> ListPage<T>?,
    ): WholeList<T> = when (val result = account.accessToken()) {
        is AccessTokenResult.Available -> walk(browseId, result.token, keyOf, parse)
        AccessTokenResult.SignedOut -> WholeList.SignedOut
        is AccessTokenResult.Failure -> WholeList.Failure(result.detail)
    }

    private suspend fun <T : Any> walk(
        browseId: String,
        token: AccessToken,
        keyOf: (T) -> String,
        parse: (String) -> ListPage<T>?,
    ): WholeList<T> {
        val held = LinkedHashMap<String, T>()
        var target: BrowseTarget? = BrowseTarget.Id(browseId)
        var pagesRead = 0
        // Whether the list itself said there was nothing beyond the last page read.
        // Tracked apart from [target]: the walk also stops at the page cap, or at a page
        // that only repeats what is already held, and neither of those is the end.
        var reachedEnd = false

        while (target != null && pagesRead < maxPages) {
            val page = when (val browsed = innerTube.browse(target, token)) {
                is InnerTubeResponse.Success ->
                    browsed.parsed(parse) ?: return held.orFailure(browseId, "unparseable page", pagesRead)
                InnerTubeResponse.Unauthorized -> return WholeList.SignedOut
                is InnerTubeResponse.Failure -> return held.orFailure(browseId, browsed.detail, pagesRead)
            }
            val before = held.size
            page.items.forEach { held.putIfAbsent(keyOf(it), it) }
            pagesRead++
            Diag.log(
                tag,
                "$browseId page $pagesRead gave ${page.items.size} (${held.size - before} new), " +
                    "${held.size} total, " +
                    if (page.next == null) "no more pages" else "more to come",
            )
            reachedEnd = endsWith(browseId, page, pagesRead)
            // A token that returns only what we already have is a token pointing at itself.
            // Following it would spend every page allowed to learn nothing.
            target = page.next?.value
                ?.takeIf { pagesRead == 1 || held.size > before }
                ?.let(BrowseTarget::Continuation)
        }
        if (target != null) {
            Diag.warn(tag, "$browseId cut short: stopped at $maxPages pages holding ${held.size}")
        }
        return WholeList.Read(held.values.toList(), complete = reachedEnd)
    }

    private fun endsWith(browseId: String, page: ListPage<*>, pagesRead: Int): Boolean {
        if (pagesRead == 1 || page.items.isNotEmpty()) return page.next == null
        Diag.warn(tag, "$browseId page $pagesRead gave nothing at all: its end, or a shape we cannot read")
        return page.next == null && mayEndEmpty
    }

    /**
     * A page that fails is no reason to throw away the pages that worked: a short list is wrong
     * in the same direction as no list at all, but far less so. It is marked partial, so nobody
     * may present it as the whole list.
     */
    private fun <T : Any> Map<String, T>.orFailure(browseId: String, detail: String, pagesRead: Int): WholeList<T> =
        if (isEmpty()) {
            WholeList.Failure(detail)
        } else {
            Diag.warn(tag, "$browseId: keeping $size from $pagesRead page(s); next page failed: $detail")
            WholeList.Read(values.toList(), complete = false)
        }
}
