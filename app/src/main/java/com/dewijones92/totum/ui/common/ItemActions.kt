package com.dewijones92.totum.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.targets.TargetsRepository

/**
 * Everything you can do to a media item, available to any row without the screen wiring it.
 *
 * This exists because of a measured failure, not a theory. `MediaItemRow`'s actions were all
 * optional parameters with null defaults, so each of ten call sites hand-picked a subset —
 * and adoption collapsed: `pillar` (required) was passed by 10/10 screens, while
 * `onGoToSource` reached 4/10, `onPeek` 4/10 and `onSetPlayed` 1/10. Nobody *decided* to
 * omit them; an optional parameter makes forgetting silent and indistinguishable from
 * choosing. So the menu differed by screen for no reason anyone intended.
 *
 * Providing the capability once and defaulting the row to it inverts that: a screen now has
 * to work to *remove* an action, and genuinely contextual ones (move within the queue,
 * remove from a playlist) stay explicit because they really do only exist somewhere.
 */
@Suppress("TooManyFunctions")
internal interface ItemActions {
    fun queue(items: List<MediaItem>, next: Boolean)
    fun addToPlaylist(items: List<MediaItem>)
    fun peek(item: MediaItem)
    fun download(item: MediaItem, audioOnly: Boolean)
    fun downloadSome(items: List<MediaItem>, title: String) = items.forEach { download(it, audioOnly = false) }
    fun chooseDownload(item: MediaItem, pillar: MediaKind, askAnyway: Boolean, videoOnly: Boolean = false) {
        download(item, audioOnly = false)
    }
    fun deleteDownload(id: MediaItemId)
    fun cancelDownloads(ids: Collection<MediaItemId>, where: String) {}
    fun cancelDownload(id: MediaItemId, where: String) = cancelDownloads(listOf(id), where)
    fun setPlayed(id: MediaItemId, played: Boolean)

    /**
     * Goes to the item's channel, feed or artist, or null when it has none to go to. Hosted once by
     * the shell, so it works anywhere.
     */
    fun sourceLink(item: MediaItem): (() -> Unit)?

    /**
     * Resolves the item's channel or show and opens the group picker for it, or null when the item
     * came from no channel or show (a torrent file, a Jellyfin film, a song).
     */
    fun addToGroup(item: MediaItem): (() -> Unit)? = null

    /** Opens the item's album page, or null when it names no album or nothing can open one. */
    fun albumLink(item: MediaItem): (() -> Unit)? = null

    val devices: TargetsRepository? get() = null

    fun playOn(item: MediaItem, option: PlayOnOption) {}

    /** The remembered sound-or-video choice, so a menu can say what Download will do. */
    val downloadChoice: DownloadChoice? get() = null

    /** True while the app is in listen-only mode, so a row can label its switch action. */
    val audioMode: Boolean

    fun audioModeFor(itemId: MediaItemId): Boolean = audioMode

    fun switchMode(item: MediaItem)

    fun watch(item: MediaItem) {}

    fun notForMe(item: MediaItem): (() -> Unit)? = null

    fun notForMeList(pack: MediaItem, files: List<MediaItem>): (() -> Unit)? = null

    fun share(item: MediaItem): (() -> Unit)? = null

    fun copyLink(item: MediaItem): (() -> Unit)? = null

    fun shareList(title: String, items: List<MediaItem>): (() -> Unit)? = null

    fun sendToPhone(title: String, items: List<MediaItem>): (() -> Unit)? = null
}

/** Null only in previews and tests, where a row legitimately has nothing behind it. */
internal val LocalItemActions = staticCompositionLocalOf<ItemActions?> { null }

internal val LocalStartRadio = staticCompositionLocalOf<((MediaItem) -> Unit)?> { null }
internal val LocalStartDiscover = staticCompositionLocalOf<((MediaItem) -> Unit)?> { null }
internal val LocalStartDiscoverFrom = staticCompositionLocalOf<((List<MediaItem>) -> Unit)?> { null }
internal val LocalStartRadioMix = staticCompositionLocalOf<((List<MediaItem>) -> Unit)?> { null }

internal val LocalReadyAhead = staticCompositionLocalOf<(MediaItem) -> Unit> { {} }

internal val LocalOpenSource = staticCompositionLocalOf<((MediaSource) -> Unit)?> { null }

/**
 * Binds one action to a row callback, or null where no actions are provided.
 *
 * Exists so a row can default a dozen callbacks without a dozen `?.let`s in its
 * signature — which is both unreadable and, taken together, more branching than the
 * function's actual logic.
 */
internal inline fun ItemActions?.bind(crossinline action: ItemActions.() -> Unit): (() -> Unit)? {
    val actions = this ?: return null
    return { actions.action() }
}
