package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.labels.willAskWhoTalks
import com.dewijones92.totum.ui.player.LocalDigests
import com.dewijones92.totum.ui.player.LocalTranscripts
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Makes play state available to every row in the app, from one place — installed around
 * the whole shell in `MainActivity`. This is what lets [MediaItemRow] default to it: no
 * screen, and no view model, has to know that lists show played/part-way status.
 */
@Composable
internal fun ProvidePlayStates(
    container: AppContainer,
    onOpenSource: (MediaSource) -> Unit,
    content: @Composable () -> Unit,
) {
    // The account's watched positions count too, merged by the same rule resume uses — so a video
    // half-watched on the website shows half-watched in every list here (report 0.1.477, 22 Aug).
    val states = remember(container) { container.rowPlayStates }.collectAsStateWithLifecycle(emptyMap())
    val readDownloads = remember(container) { container.downloadManager.observeDownloads() }
        .collectAsStateWithLifecycle(null)
    val downloads = remember(readDownloads) { derivedStateOf { readDownloads.value.orEmpty() } }
    val downloadsRead = remember(readDownloads) { derivedStateOf { readDownloads.value != null } }
    val artwork by remember(container) { container.sourceArtwork }.collectAsStateWithLifecycle(emptyMap())
    val homeJobs = remember(container) { container.homeDownloads.jobs }.collectAsStateWithLifecycle()
    val piKnowledge = remember(container) { container.homeDownloads.knowledge }.collectAsStateWithLifecycle()
    val filesElsewhere = remember(container) { container.sharedPlaylists.filesElsewhere }
        .collectAsStateWithLifecycle()
    val deviceMarks = remember(container) { container.deviceMarks.marks }.collectAsStateWithLifecycle()
    val liveStates = remember(container) { container.liveStates.states }.collectAsStateWithLifecycle()
    val playedFrom = remember(container) { container.playbackQueue.playedFrom }.collectAsStateWithLifecycle()
    val labels = remember(container) { container.labelBook.known }.collectAsStateWithLifecycle()
    val voicesNotebook = remember(container) { container.voicesNotes.book }.collectAsStateWithLifecycle()
    val askWhoTalks = remember(container) {
        container.appPreferences.settings.map { it.willAskWhoTalks }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = container.appPreferences.settings.value.willAskWhoTalks)
    val scope = rememberCoroutineScope()
    val setPlayed = remember(container, scope) {
        {
                id: MediaItemId, played: Boolean ->
            scope.launch { container.progressByHand.setPlayed(id, played) }
            Unit
        }
    }
    // Row capabilities are provided together, in one place: what a row SHOWS (play and
    // offline state) and everything it can DO. All of it exists so no screen has to
    // remember to wire them — the screens that forgot are why these are defaults.
    CompositionLocalProvider(
        LocalPlayStates provides states,
        LocalExploreMode provides container.exploreMode,
        LocalActiveModes provides container.activeModes,
        LocalQueueStays provides container.queueStays,
        LocalAppPreferences provides container.appPreferences,
        LocalTranscripts provides container.transcripts,
        LocalDigests provides container.aiFeatures.digestRuns,
        LocalListeningSwitch provides listeningSwitchUi(container),
        LocalPictureOffer provides pictureOfferUi(container),
        LocalSoundToSaveData provides soundToSaveData(container),
        LocalDownloadStates provides downloads,
        LocalDownloadsRead provides downloadsRead,
        LocalHomeJobs provides homeJobs,
        LocalPiKnowledge provides piKnowledge,
        LocalFilesElsewhere provides filesElsewhere,
        LocalPinHoldings provides remember(container) { pinHoldingsOf(container) },
        LocalDeviceMarks provides deviceMarks,
        LocalOtherPlaces provides container.targets.places,
        LocalReachedOnDevices provides rememberReachedOnDevices(container.targets.places),
        LocalPlayedFrom provides playedFrom,
        LocalLiveStates provides liveStates,
        LocalLiveRefresher provides container.liveRefresher,
        LocalSetPlayed provides setPlayed,
        LocalSourceArtwork provides artwork,
        LocalAlbumYears provides container.albumYears,
        LocalItemLabels provides labels,
        LocalLabelBook provides container.labelBook,
        LocalVoicesNotebook provides voicesNotebook,
        LocalAskWhoTalks provides askWhoTalks,
        LocalLengthBackfill provides container.lengthBackfill,
    ) {
        ProvideSpoilerShield(container) {
            ProvideDownloadFacts(container) {
                ProvideFollowing(container) { ProvideItemActions(container, onOpenSource, content) }
            }
        }
    }
}
