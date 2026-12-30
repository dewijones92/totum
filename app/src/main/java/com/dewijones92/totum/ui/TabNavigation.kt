package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.parts.PartOnScreen
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.parts.rememberWayOut
import com.dewijones92.totum.ui.ask.AskScreen
import com.dewijones92.totum.ui.common.HeaderScrollHost
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.ui.common.PageBackHandler
import com.dewijones92.totum.ui.music.MusicPageScreen
import com.dewijones92.totum.ui.search.SearchRequests
import com.dewijones92.totum.ui.search.SearchScreen

@Stable
internal class TabNavigation(searching: Boolean = false, asking: Boolean = false) {
    var showSearch by mutableStateOf(searching)
        private set
    var showAsk by mutableStateOf(asking)
        private set
    val pages = mutableStateListOf<MusicPage>()
    var onSearchOpened: () -> Unit = {}

    /** Whether any page lies over the tab. A new kind of page is added here, and everything that asks knows of it. */
    val anyPageOpen: Boolean get() = showSearch || showAsk || pages.isNotEmpty()

    /**
     * An external search request (deep link / ACTION_SEARCH) waiting for the
     * search screen to run it, identified by the request's own id so asking for
     * the same words again still counts as a new request.
     */
    var pendingSearchRequest by mutableStateOf<SearchRequests.Request?>(null)
        private set

    fun openSearch(over: TopLevelDestination) {
        Diag.log("nav", "search opened over $over (music pages open=${pages.size})")
        pages.clear()
        showSearch = true
        onSearchOpened()
    }

    /** Search opened by an external request, carrying the request it made. */
    fun openSearch(request: SearchRequests.Request) {
        Diag.log("nav", "search opened by an external request (music pages open=${pages.size})")
        pages.clear()
        showAsk = false
        pendingSearchRequest = request
        showSearch = true
        onSearchOpened()
    }

    fun openAsk(from: String) {
        Diag.log("nav", "ask opened from $from (search=$showSearch, music pages open=${pages.size})")
        pages.clear()
        showSearch = false
        pendingSearchRequest = null
        showAsk = true
    }

    /** The search screen has run the pending request, so the shell stops holding it. */
    fun searchRequestApplied() {
        pendingSearchRequest = null
    }

    fun closeAsk() {
        Diag.log("nav", "ask closed")
        showAsk = false
    }

    fun closeSearch() {
        Diag.log("nav", "search closed")
        showSearch = false
        pendingSearchRequest = null
    }

    fun open(page: MusicPage) {
        Diag.log("nav", "music page ${page.label} over ${pages.size} others, search=$showSearch")
        pages.add(page)
    }

    fun back() {
        val closed = pages.removeLastOrNull() ?: return
        Diag.log("nav", "closed music page ${closed.label}; ${pages.size} left")
    }

    fun <T> choosing(select: (T) -> Unit): (T) -> Unit = { chosen ->
        tabChosen()
        select(chosen)
    }

    fun searchOpener(over: TopLevelDestination): () -> Unit = { openSearch(over) }

    fun pageOpener(onOpened: () -> Unit): (MusicPage) -> Unit = { page ->
        open(page)
        onOpened()
    }

    fun tabChosen() {
        if (anyPageOpen) {
            Diag.log("nav", "tab chosen: closing search=$showSearch ask=$showAsk and ${pages.size} music page(s)")
        }
        showSearch = false
        showAsk = false
        pendingSearchRequest = null
        pages.clear()
    }

    companion object {
        /*
         * The pending external request is saved too (id and query): without it,
         * a recreation in the gap between the request opening search and the
         * search screen running it would restore an open search with no request
         * to run. Once the screen applies the request it clears the shell's
         * copy (see searchRequestApplied), so a saved request is always one
         * that has not run yet.
         */
        val Saver: Saver<TabNavigation, List<Any?>> = Saver(
            save = { listOf(it.showSearch, it.showAsk, it.pendingSearchRequest?.id, it.pendingSearchRequest?.query) },
            restore = { saved ->
                val parts = saved.iterator()
                fun next(): Any? = if (parts.hasNext()) parts.next() else null
                TabNavigation(
                    searching = next() as Boolean,
                    asking = next() as? Boolean ?: false,
                ).also { nav ->
                    val id = next() as? Long
                    val query = next() as? String
                    if (id != null && query != null) nav.pendingSearchRequest = SearchRequests.Request(id, query)
                }
            },
        )
    }
}

@Composable
internal fun rememberTabNavigation(): TabNavigation = rememberSaveable(saver = TabNavigation.Saver) { TabNavigation() }

@Composable
internal fun TabOverlays(container: AppContainer, tabs: TabNavigation) {
    val searchRequested by SearchRequests.requested.collectAsState()
    LaunchedEffect(searchRequested) {
        searchRequested?.let { request ->
            tabs.openSearch(request)
            SearchRequests.consumed()
        }
    }
    val outOfAsk = rememberWayOut(TotumPart.ASK, tabs::closeAsk)
    // Keyed, so that each is the newest once it opens: Back goes to it before it goes to anything in the tab under it.
    key(tabs.showAsk) {
        PageBackHandler(enabled = tabs.showAsk && !tabs.showSearch && tabs.pages.isEmpty()) { outOfAsk() }
    }
    if (tabs.showAsk) {
        Surface(Modifier.fillMaxSize()) {
            HeaderScrollHost("ask") {
                PartOnScreen(TotumPart.ASK) { AskScreen(container, onBack = outOfAsk) }
            }
        }
    }
    key(tabs.showSearch) {
        PageBackHandler(enabled = tabs.showSearch && tabs.pages.isEmpty()) { tabs.closeSearch() }
    }
    if (tabs.showSearch) {
        Surface(Modifier.fillMaxSize()) {
            HeaderScrollHost("search") {
                SearchScreen(
                    container,
                    onBack = tabs::closeSearch,
                    initialRequest = tabs.pendingSearchRequest,
                    onRequestApplied = { tabs.searchRequestApplied() },
                )
            }
        }
    }
    key(tabs.pages.isNotEmpty()) { PageBackHandler(enabled = tabs.pages.isNotEmpty()) { tabs.back() } }
    val pageStates = rememberSaveableStateHolder()
    tabs.pages.lastOrNull()?.let { page ->
        key(page) {
            Surface(Modifier.fillMaxSize()) {
                pageStates.SaveableStateProvider("${tabs.pages.size} ${page.label}") {
                    HeaderScrollHost("music page ${page.label}") {
                        MusicPageScreen(container, page, onBack = tabs::back)
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberSearchOpener(tabs: TabNavigation, selected: TopLevelDestination): () -> Unit {
    val over by rememberUpdatedState(selected)
    return remember(tabs) { { tabs.searchOpener(over = over)() } }
}
