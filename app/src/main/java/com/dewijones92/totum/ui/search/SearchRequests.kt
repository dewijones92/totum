package com.dewijones92.totum.ui.search

import android.app.SearchManager
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dewijones92.totum.ShareArrival
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.search.toSingleLineQuery
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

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
/**
 * Hands out the ids of one process's requests: a random per-process salt over
 * a rising sequence. The salt is what makes an id collision-resistant across
 * processes — the id of the request the search screen last applied is saved
 * across process death, so a fresh process handing out plain sequence numbers
 * (or numbers seeded from a clock that can move backwards) could repeat one
 * and have a genuinely new request swallowed as already-applied. Two
 * processes collide only if they draw the same 32-bit salt.
 */
internal class RequestIds(salt: Int = Random.nextInt()) {
    private val base = (salt.toLong() and SALT_MASK) shl SEQUENCE_BITS
    private val sequence = AtomicLong()

    fun next(): Long = base or sequence.incrementAndGet()

    private companion object {
        const val SALT_MASK = 0xFFFF_FFFFL
        const val SEQUENCE_BITS = 32
    }
}

object SearchRequests {

    /**
     * One external search, identified by [id] rather than by its text: asking for
     * the same words twice is two requests, and the second must run like the
     * first — deduping on the text would swallow it, and would also swallow a
     * first request whose text the user had already typed but not submitted.
     */
    data class Request(val id: Long, val query: String)

    private val ids = RequestIds()
    private val pending = MutableStateFlow<Request?>(null)
    val requested: StateFlow<Request?> = pending.asStateFlow()

    /** The query a `totum://search?q=…` link carries, or null when the intent is not one. */
    fun deepLinkQuery(intent: Intent): String? {
        val data = intent.data?.takeIf { it.scheme == "totum" && it.host == "search" } ?: return null
        return data.getQueryParameter("q")?.toSingleLineQuery()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Answers a `totum://search?q=…` link. It is not something to play, so
     * MainActivity offers it here from its not-a-link chain, before the share
     * pipeline can read the URL as a video link; [arrival] is that activity's
     * replay verdict, and a replayed link is consumed without searching again.
     * Returns true when the intent was a search link, replayed or not.
     */
    internal fun handleDeepLink(
        intent: Intent,
        via: String,
        arrival: () -> ShareArrival,
        onConsumed: () -> Unit,
    ): Boolean {
        val query = deepLinkQuery(intent) ?: return false
        val verdict = arrival()
        if (verdict != ShareArrival.FRESH) {
            Diag.log("search", "ignored a replayed search link [${verdict.why}; via=$via]")
            return true
        }
        request(query, via = "deep link via $via")
        // Consumed, so a process restart cannot run the same search again.
        onConsumed()
        return true
    }

    /**
     * Answers an ACTION_SEARCH intent, taking the query from [SearchManager.QUERY].
     * The deep link is deliberately not handled here: it arrives as a VIEW intent and
     * goes through MainActivity's share pipeline, whose replay rules it must follow.
     *
     * [arrival] is MainActivity's replay verdict, checked as for the deep link:
     * reopening a task from Recents can redeliver the original intent to a fresh
     * process, where clearing the action (below) no longer protects the search —
     * a replayed arrival is ignored rather than searching again.
     */
    internal fun handle(intent: Intent, via: String, arrival: () -> ShareArrival) {
        if (intent.action != Intent.ACTION_SEARCH) return
        val verdict = arrival()
        if (verdict != ShareArrival.FRESH) {
            Diag.log("search", "ignored a replayed ACTION_SEARCH [${verdict.why}; via=$via]")
            return
        }
        val query = intent.getStringExtra(SearchManager.QUERY)?.toSingleLineQuery()?.takeIf { it.isNotEmpty() }
        if (query == null) {
            Diag.warn("search", "ACTION_SEARCH arrived with no query via $via; ignored")
            return
        }
        // Consumed, like AskRequests: a redelivered intent must not search twice.
        intent.action = null
        request(query, via = "ACTION_SEARCH via $via")
    }

    fun request(query: String, via: String) {
        val singleLine = query.toSingleLineQuery()
        Diag.log("search", "external search requested via $via (${singleLine.length} chars)")
        pending.value = Request(id = ids.next(), query = singleLine)
    }

    fun consumed() {
        pending.value = null
    }
}

/**
 * Runs a [SearchRequests.Request] on the search screen: exactly as if its query
 * had been typed and submitted, so the results — and the history entry — are
 * the in-app ones.
 *
 * Keyed on the request's own id rather than its text, so asking again for the
 * same words runs the search again (and a first request is not swallowed just
 * because its text was already typed but never submitted). [onNewSearch] runs
 * first, leaving any channel or series page the previous search had opened.
 * The applied id is the caller's saveable state, so a recreation does not
 * submit a request twice; [onApplied] reports each application, which is also
 * what lets the shell stop holding the request.
 */
@Composable
internal fun ApplyExternalSearchRequest(
    request: SearchRequests.Request?,
    viewModel: SearchViewModel,
    appliedRequestId: Long?,
    onApplied: (Long) -> Unit,
    onNewSearch: () -> Unit,
) {
    LaunchedEffect(request) {
        val current = request ?: return@LaunchedEffect
        if (current.id == appliedRequestId) return@LaunchedEffect
        onNewSearch()
        viewModel.search(current.query)
        onApplied(current.id)
    }
}

/** The words are saved with the page and the results are not: after Android ended the app only the words are back. */
@Composable
internal fun SearchAgainWhenTheResultsAreGone(results: Results, query: String, searchAgain: (String) -> Unit) {
    var found by rememberSaveable { mutableStateOf("") }
    val foundNow = (results as? Results.Loaded)?.query
    LaunchedEffect(foundNow) { if (foundNow != null) found = foundNow }
    LaunchedEffect(Unit) {
        if (found.isNotEmpty() && query.trim() == found && results == Results.Idle) searchAgain(query)
    }
}
