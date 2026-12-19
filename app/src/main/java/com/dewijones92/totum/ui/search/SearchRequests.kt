package com.dewijones92.totum.ui.search

import android.app.SearchManager
import android.content.Intent
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A search asked for from outside the app: the `totum://search?q=…` deep link, or an
 * ACTION_SEARCH intent — what an assistant or another app sends when it wants Totum
 * to search for something without driving its UI. Mirrors
 * [com.dewijones92.totum.ui.ask.AskRequests]: MainActivity hands intents here, and
 * the shell's search overlay answers them.
 *
 * The query itself is never logged. It is whatever the user asked to look up, and
 * the diagnostics log is shareable; that a search arrived, and how, is logged.
 */
object SearchRequests {
    private val pending = MutableStateFlow<String?>(null)
    val requested: StateFlow<String?> = pending.asStateFlow()

    /** The query a `totum://search?q=…` link carries, or null when the intent is not one. */
    fun deepLinkQuery(intent: Intent): String? {
        val data = intent.data?.takeIf { it.scheme == "totum" && it.host == "search" } ?: return null
        return data.getQueryParameter("q")?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Answers an ACTION_SEARCH intent, taking the query from [SearchManager.QUERY].
     * The deep link is deliberately not handled here: it arrives as a VIEW intent and
     * goes through MainActivity's share pipeline, whose replay rules it must follow.
     */
    fun handle(intent: Intent, via: String) {
        if (intent.action != Intent.ACTION_SEARCH) return
        val query = intent.getStringExtra(SearchManager.QUERY)?.trim()?.takeIf { it.isNotEmpty() }
        if (query == null) {
            Diag.warn("search", "ACTION_SEARCH arrived with no query via $via; ignored")
            return
        }
        // Consumed, like AskRequests: a redelivered intent must not search twice.
        intent.action = null
        request(query, via = "ACTION_SEARCH via $via")
    }

    fun request(query: String, via: String) {
        Diag.log("search", "external search requested via $via (${query.length} chars)")
        pending.value = query
    }

    fun consumed() {
        pending.value = null
    }
}
