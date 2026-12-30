package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalResources
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.ShareLink
import com.dewijones92.totum.domain.messageFor
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.shareLink
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.moments.MomentActions
import com.dewijones92.totum.music.ArtistCredits
import com.dewijones92.totum.music.discoverSeed
import com.dewijones92.totum.notforme.NotForMeRejecter
import com.dewijones92.totum.pins.PinHoldings
import com.dewijones92.totum.playback.ItemAction
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.group.rememberGroupPicker
import com.dewijones92.totum.ui.player.LocalTrail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Builds the app-wide [ItemActions] and provides it to every row beneath.
 *
 * [onOpenSource] is the one genuinely screen-shaped piece — where "go to channel/podcast" lands —
 * so the shell supplies it once instead of each screen hosting its own channel overlay.
 */
@Composable
internal fun ProvideItemActions(
    container: AppContainer,
    onOpenSource: (MediaSource) -> Unit,
    content: @Composable () -> Unit,
) {
    val rowActions = rememberMediaItemActions(container)
    val scope = rememberCoroutineScope()
    val openMusicPage = LocalOpenMusicPage.current
    val resources = LocalResources.current
    val offers = LocalSnackbarOffers.current
    val copier = rememberCopier()
    val sharer = rememberSharer()
    val links = remember(copier, sharer) { ItemLinks(copier, sharer) }
    val groupPicker = rememberGroupPicker(container)
    val actions = remember(
        container,
        rowActions,
        scope,
        onOpenSource,
        openMusicPage,
        offers,
        resources,
        links,
        groupPicker,
    ) {
        ContainerItemActions(
            container,
            rowActions,
            scope,
            onOpenSource,
            openMusicPage,
            offers,
            resources,
            links,
            groupPicker,
        )
    }
    val openSource: (MediaSource) -> Unit = remember(onOpenSource) {
        {
                source ->
            Diag.log("nav", "open source \"${source.title}\" [pillar=${source.pillar} id=${source.id.value}]")
            onOpenSource(source)
        }
    }
    CompositionLocalProvider(
        LocalItemActions provides actions,
        LocalDownloadLocking provides container.lockingDownloads,
        LocalHomeDownloads provides container.homeDownloads,
        LocalTrail provides container.trail,
        LocalReadyAhead provides remember(container) {
            {
                    item: MediaItem ->
                container.readyAhead.ready(item.toPlayableOrNull(), "menu opened")
            }
        },
        LocalOpenSource provides openSource,
        LocalStartRadio provides remember(container) { { item: MediaItem -> startRadio(container, item) } },
        LocalStartDiscover provides remember(container) { { item: MediaItem -> startDiscover(container, item) } },
        LocalStartDiscoverFrom provides remember(container) {
            {
                    items: List<MediaItem> ->
                startDiscoverFrom(container, items)
            }
        },
        LocalStartRadioMix provides remember(container) {
            {
                    items: List<MediaItem> ->
                startRadioMix(container, items)
            }
        },
        LocalMoments provides remember(container) { momentsHostOf(container) },
        LocalPins provides rememberPinActions(container),
        LocalRecent provides container.recentActions,
        LocalFavourites provides remember(container) {
            FavouritesHost(container.musicFavourites, container.applicationScope)
        },
        LocalStars provides remember(container) {
            StarHost(container.stars, container.musicFavourites, container.applicationScope)
        },
        content = content,
    )
}

@Suppress("TooManyFunctions", "LongParameterList")
private class ContainerItemActions(
    private val container: AppContainer,
    private val rows: MediaItemActions,
    private val scope: CoroutineScope,
    private val onOpenSource: (MediaSource) -> Unit,
    private val openMusicPage: ((MusicPage) -> Unit)?,
    private val offers: SnackbarOffers?,
    private val resources: Resources,
    private val links: ItemLinks,
    private val openGroupPicker: (MediaSource) -> Unit,
) : ItemActions {
    private val credits = ArtistCredits(container.musicCatalogue, container.operations) { title ->
        resources.getString(R.string.finding_artists, title)
    }

    override fun queue(items: List<MediaItem>, next: Boolean) = rows.queueAll(items, next)
    override fun addToPlaylist(items: List<MediaItem>) = rows.addToPlaylist(items)
    override fun peek(item: MediaItem) = rows.peek(item)

    override fun download(item: MediaItem, audioOnly: Boolean) {
        scope.launch { container.downloadManager.download(item, audioOnly) }
    }

    override fun downloadSome(items: List<MediaItem>, title: String) {
        if (container.downloadChooser.requestAllRemembered(items)) return
        val playable = items.mapNotNull { it.toPlayableOrNull() }
        Diag.log("download", "${items.size} selected to download (${playable.size} playable); asking how, in the sheet")
        container.episodeDownloads.ask(title, playable)
    }

    override val devices: TargetsRepository? get() = container.targets.takeIf { it.available }

    override fun playOn(item: MediaItem, option: PlayOnOption) {
        val playable = item.toPlayableOrNull() ?: run {
            Diag.warn("targets", "play on ${option.target.label}: \"${item.title}\" has nothing playable")
            return
        }
        Diag.log("targets", "play on ${option.target.label} asked from the item menu for \"${item.title}\"")
        container.targets.chooseToPlay(option)
        scope.launch { container.playbackQueue.playNow(playable) }
    }

    override val downloadChoice: DownloadChoice?
        get() = container.appPreferences.settings.value.downloadChoice

    override fun chooseDownload(item: MediaItem, pillar: MediaKind, askAnyway: Boolean, videoOnly: Boolean) {
        container.downloadChooser.request(item, pillar, askAnyway, videoOnly)
    }

    override fun deleteDownload(id: MediaItemId) {
        scope.launch { container.downloadManager.deleteSoon(id) }
    }

    override fun cancelDownloads(ids: Collection<MediaItemId>, where: String) {
        container.downloadCancel.cancel(ids, where)
    }

    override fun setPlayed(id: MediaItemId, played: Boolean) {
        scope.launch { container.progressByHand.setPlayed(id, played) }
    }

    override fun sourceLink(item: MediaItem): (() -> Unit)? {
        val open = openMusicPage
        val artist = item.artistPage()
        return when {
            open != null && artist != null -> {
                {
                    Diag.log("nav", "go to ${artist.label} from \"${item.title}\"")
                    if (credits.needsAsking(item)) {
                        scope.launch { credits.pageFor(item)?.let(open) }
                    } else {
                        open(artist)
                    }
                }
            }
            container.sourceLocator.canLocate(item) -> { { rows.goToSource(item, onOpenSource) } }
            else -> null
        }
    }

    override fun addToGroup(item: MediaItem): (() -> Unit)? {
        if (item.contentKind == MediaContentKind.MUSIC || !container.sourceLocator.canLocate(item)) return null
        return {
            Diag.log("group", "add to a group from \"${item.title}\": finding its channel or show")
            rows.goToSource(item, openGroupPicker)
        }
    }

    override fun albumLink(item: MediaItem): (() -> Unit)? {
        val open = openMusicPage ?: return null
        val album = item.albumPage() ?: return null
        return {
            Diag.log("nav", "go to ${album.label} from \"${item.title}\"")
            open(album)
        }
    }

    override val audioMode: Boolean get() = rows.audioMode

    override fun audioModeFor(itemId: MediaItemId): Boolean = rows.audioModeFor(itemId)

    private val rejecter by lazy {
        NotForMeRejecter(container.playbackQueue, container.notForMe) { container.playbackController.setPlaying(false) }
    }

    override fun notForMe(item: MediaItem): () -> Unit = { reject(item, setOf(item.id), "the item menu") }

    override fun notForMeList(pack: MediaItem, files: List<MediaItem>): (() -> Unit)? {
        if (files.isEmpty()) return null
        return { reject(pack, files.mapTo(mutableSetOf()) { it.id }, "the menu of a pack of ${files.size} files") }
    }

    private fun reject(item: MediaItem, queuedIds: Set<MediaItemId>, from: String) {
        scope.launch {
            val rejection = rejecter.reject(item, queuedIds, from)
            if (offers == null) {
                Diag.log("notforme", "dewidebug no snackbar host here, so no undo is offered for \"${item.title}\"")
            } else {
                offers.offer(
                    resources.getString(R.string.not_for_me_done, container.aiFeatures.spoilerShield.titleOf(item)),
                    resources.getString(R.string.undo),
                    "notforme",
                    SnackbarDuration.Long,
                ) { rejecter.undo(rejection) }
            }
        }
    }

    override fun share(item: MediaItem): () -> Unit = {
        val link = item.shareLink(HomeServerAuth.homeHost())
        val shown = container.aiFeatures.spoilerShield.titleOf(item)
        Diag.log("share", "dewidebug sharing \"${item.title}\" as \"$shown\" [id=${item.id.value}]: ${link.why}")
        links.share(link.messageFor(shown), shown)
    }

    override fun copyLink(item: MediaItem): (() -> Unit)? {
        val link = item.shareLink(HomeServerAuth.homeHost())
        if (link !is ShareLink.Link) {
            Diag.log("share", "dewidebug no link to copy for \"${item.title}\" [id=${item.id.value}]: ${link.why}")
            return null
        }
        return {
            Diag.log("share", "dewidebug copying the link of \"${item.title}\" [id=${item.id.value}]: ${link.why}")
            links.copy(link.url.value, resources.getString(R.string.details_copy_link))
        }
    }

    override fun shareList(title: String, items: List<MediaItem>): (() -> Unit)? {
        if (items.isEmpty()) return null
        return {
            Diag.log(
                "share",
                "dewidebug sharing the list \"$title\": ${items.size} titles, no link because a group has none"
            )
            val shield = container.aiFeatures.spoilerShield
            links.share(resources.shareListMessage(title, items, shield::titleOf), title)
        }
    }

    override fun sendToPhone(title: String, items: List<MediaItem>): (() -> Unit)? {
        val hub = container.phoneInbox ?: return null
        val sendable = items.mapNotNull { it.toPlayableOrNull() }
        if (sendable.isEmpty()) return null
        return { hub.ask(title, sendable) }
    }

    override fun watch(item: MediaItem) {
        rows.switchMode(item, toAudio = false, audioOnMessage = "", videoOnMessage = "", from = "player")
    }

    override fun switchMode(item: MediaItem) {
        // Labels come from the row; the mode change and its announcement live in MediaItemActions.
        rows.switchMode(item, toAudio = !audioModeFor(item.id), audioOnMessage = "", videoOnMessage = "")
    }
}

internal class ItemLinks(val copy: (String, String) -> Unit, val share: (String, String) -> Unit)

internal fun pinHoldingsOf(container: AppContainer) = PinHoldings(
    episodes = container.podcastRepository.observeEpisodes(),
    downloaded = container.downloadManager.observeDownloaded(),
    downloadStates = container.downloadManager.observeDownloads(),
    playStates = container.rowPlayStates,
    knowledge = container.homeDownloads.knowledge,
    scope = container.applicationScope,
)

private fun momentsHostOf(container: AppContainer): MomentsHost {
    val moments = MomentActions(container.playbackController, container.playbackQueue, container.playbackProgressStore)
    return MomentsHost(
        moments = container.moments,
        save = {
            val playing = container.playbackController.state.value
            if (playing == null) {
                Diag.log("moments", "dewidebug the save-moment button was tapped with nothing playing; nothing saved")
            } else {
                container.applicationScope.launch {
                    container.itemNotificationActions.perform(
                        ItemAction.SAVE_MOMENT,
                        listOf(playing.itemId),
                        playing.positionMs,
                        "the player",
                    )
                }
            }
        },
        play = { item, moment -> container.applicationScope.launch { moments.play(item, moment, "the item page") } },
    )
}

private fun startRadioMix(container: AppContainer, items: List<MediaItem>) {
    val seeds = items.mapNotNull { item -> item.radioVideoId()?.let { it to item.title } }
    Diag.log("radio", "radio from ${items.size} selected item(s): ${seeds.size} with a YouTube id")
    if (seeds.isEmpty()) return
    container.applicationScope.launch { container.musicRadio.startMix(seeds) }
}

/** A radio starts from a song of YouTube, so a file on the phone or a karaoke song has none. */
internal val MediaItem.canStartRadio: Boolean
    get() = contentKind == MediaContentKind.MUSIC && radioVideoId() != null

internal fun MediaItem.radioVideoId(): String? = mediaUrl?.youTubeVideoId() ?: HttpUrl.parse(id.value)?.youTubeVideoId()

private fun startDiscover(container: AppContainer, item: MediaItem) {
    val seed = item.discoverSeed()
    if (seed == null) {
        Diag.warn("discover", "\"${item.title}\" has no YouTube id to discover from")
        return
    }
    container.applicationScope.launch { container.musicRadio.startDiscover(seed) }
}

private fun startDiscoverFrom(container: AppContainer, items: List<MediaItem>) {
    val seeds = items.mapNotNull { it.discoverSeed() }
    Diag.log("discover", "discover from ${items.size} selected item(s): ${seeds.size} usable, starting from the first")
    val seed = seeds.firstOrNull() ?: return
    container.applicationScope.launch { container.musicRadio.startDiscover(seed) }
}

private fun startRadio(container: AppContainer, item: MediaItem) {
    val videoId = item.radioVideoId()
    if (videoId == null) {
        Diag.warn("radio", "\"${item.title}\" has no YouTube id to start a radio from")
        return
    }
    container.applicationScope.launch { container.musicRadio.start(RadioSeed.forSong(videoId), item.title) }
}
