package com.dewijones92.totum.ui.search

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.search.asPodcast
import com.dewijones92.totum.data.search.map
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.ui.common.ActionsInReach
import com.dewijones92.totum.ui.common.FactEmoji
import com.dewijones92.totum.ui.common.MediaItemActions
import com.dewijones92.totum.ui.common.nextPageFooter
import com.dewijones92.totum.ui.common.toMediaItem
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import com.dewijones92.totum.ui.search.SearchViewModel.UiState

@Suppress("LongParameterList")
internal class SearchRowActions(
    val onSubscribe: (SearchHit.Podcast) -> Unit,
    val onPlayVideo: (SearchHit.Video) -> Unit,
    val onPlaySong: (SearchHit.Song) -> Unit,
    val onPlayTorrent: (SearchHit.Torrent) -> Unit,
    val onDownloadTorrent: (SearchHit.Torrent) -> Unit,
    val onPlayBook: (SearchHit.Book) -> Unit,
    val onPlayYours: (SearchHit.Yours) -> Unit,
    val onOpenSeries: (SearchHit.YoursSeries) -> Unit,
    val actions: MediaItemActions,
    val onGoToChannel: (MediaItem) -> Unit,
    val more: SearchMore,
) {
    fun bookActions() = BookSections(onPlayBook, onPlayTorrent, onDownloadTorrent)
}

internal class SearchTabView(
    val results: Results.Loaded,
    val state: UiState,
    val rows: SearchRowActions,
    val shelf: TorrentShelf,
    val bookShelf: TorrentShelf,
    val reach: ActionsInReach,
)

internal fun LazyListScope.tabSections(tab: SearchTab?, view: SearchTabView) {
    when (tab) {
        SearchTab.YOURS -> yoursSection(view.results, view.state, view.rows)
        SearchTab.VIDEOS -> videoSection(view.results, view.state, view.rows)
        SearchTab.TORRENTS -> torrentSection(
            view.results,
            view.rows.onPlayTorrent,
            view.rows.onDownloadTorrent,
            view.shelf,
            view.reach,
        )
        SearchTab.AUDIOBOOKS -> bookSections(view.results, view.bookShelf, view.rows.bookActions())
        SearchTab.PODCASTS -> podcastSection(view.results, view.state, view.rows.onSubscribe)
        SearchTab.BBC -> bbcSection(view.results, view.state, view.rows.onSubscribe)
        SearchTab.SONGS -> songSection(
            view.results,
            view.state.resolving,
            view.rows.onPlaySong,
            view.rows.actions,
            view.rows.more.music
        )
        SearchTab.ALBUMS_AND_ARTISTS -> musicCollectionSections(view.results, view.rows.more.music)
        null -> Unit
    }
}

internal fun LazyListScope.tabFooter(info: SearchTabInfo?, view: SearchTabView) {
    if (info != null && info.empty) {
        item {
            SectionMessage(
                when (info.tab) {
                    SearchTab.YOURS -> stringResource(R.string.search_tab_empty_yours, view.results.query)
                    SearchTab.BBC -> stringResource(R.string.search_tab_empty_bbc, view.results.query)
                    else -> stringResource(
                        R.string.search_tab_empty,
                        stringResource(info.tab.label).lowercase(),
                        view.results.query
                    )
                },
            )
        }
        view.results.emptyNotesFor(info.tab).forEach { note ->
            item { SectionMessage(note) }
        }
    }
    nextPageFooter(
        view.results.loadingMore,
        failed = view.results.nextPageFailed && info?.tab == SearchTab.VIDEOS,
        onRetry = view.rows.more.videos,
    )
}

private fun Results.Loaded.emptyNotesFor(tab: SearchTab): List<String> = when (tab) {
    SearchTab.YOURS -> emptyList()
    SearchTab.VIDEOS -> (videos as? SearchSection.Found)?.notes.orEmpty()
    SearchTab.TORRENTS -> (torrents as? SearchSection.Found)?.notes.orEmpty()
    SearchTab.AUDIOBOOKS -> (books as? SearchSection.Found)?.notes.orEmpty() +
        (bookTorrents as? SearchSection.Found)?.notes.orEmpty()
    SearchTab.PODCASTS -> (podcasts as? SearchSection.Found)?.notes.orEmpty()
    SearchTab.BBC -> (programmes as? SearchSection.Found)?.notes.orEmpty()
    SearchTab.SONGS -> (songs as? SearchSection.Found)?.notes.orEmpty()
    SearchTab.ALBUMS_AND_ARTISTS -> (albums as? SearchSection.Found)?.notes.orEmpty() +
        (artists as? SearchSection.Found)?.notes.orEmpty()
}.distinct()

private fun LazyListScope.videoSection(results: Results.Loaded, state: UiState, rows: SearchRowActions) {
    hitSection(
        { labelled(FactEmoji.CHANNEL, R.string.destination_videos) },
        results.videos.map { page -> page.items },
    ) { hit: SearchHit.Video ->
        VideoHitRow(
            hit = hit,
            resolving = state.resolving == hit.watchUrl.value,
            onPlay = { rows.onPlayVideo(hit) },
            actions = rows.actions,
            onGoToChannel = rows.onGoToChannel,
        )
    }
}

private fun LazyListScope.podcastSection(
    results: Results.Loaded,
    state: UiState,
    onSubscribe: (SearchHit.Podcast) -> Unit,
) {
    hitSection({ labelled(FactEmoji.PODCAST, R.string.destination_podcasts) }, results.podcasts) {
            hit: SearchHit.Podcast ->
        PodcastHitRow(
            hit = hit,
            subscribed = hit.feedUrl.value in state.subscribedFeeds,
            onSubscribe = { onSubscribe(hit) },
        )
    }
}

private fun LazyListScope.bbcSection(
    results: Results.Loaded,
    state: UiState,
    onSubscribe: (SearchHit.Podcast) -> Unit,
) {
    hitSection({ labelled(FactEmoji.BBC, R.string.destination_bbc) }, results.programmes) { hit: SearchHit.Programme ->
        val shown = hit.asPodcast()
        PodcastHitRow(
            hit = shown,
            subscribed = hit.feedUrl.value in state.subscribedFeeds,
            onSubscribe = { onSubscribe(shown) },
        )
    }
}

internal fun Results.Loaded.selectableItems(): List<MediaItem> =
    listOf(SearchTab.YOURS, SearchTab.SONGS, SearchTab.VIDEOS).flatMap { selectableOn(it) }.distinctBy { it.id }

/** The rows of [tab] that can be selected: "Select all" means the tab on screen, not the ones behind it. */
internal fun Results.Loaded.selectableOn(tab: SearchTab?): List<MediaItem> = when (tab) {
    SearchTab.YOURS -> yours.itemsOrNull.orEmpty().filterIsInstance<SearchHit.Yours>().map { it.playable.item }
    SearchTab.SONGS -> songs.itemsOrNull?.items.orEmpty().take(shown(MusicShelf.SONGS)).map {
        it.toMediaItem(SearchViewModel.AD_HOC_MUSIC_SOURCE)
    }
    SearchTab.VIDEOS -> videos.itemsOrNull?.items.orEmpty().map { it.toMediaItem(SearchViewModel.AD_HOC_VIDEO_SOURCE) }
    SearchTab.TORRENTS, SearchTab.AUDIOBOOKS, SearchTab.PODCASTS, SearchTab.BBC, SearchTab.ALBUMS_AND_ARTISTS, null ->
        emptyList()
}
