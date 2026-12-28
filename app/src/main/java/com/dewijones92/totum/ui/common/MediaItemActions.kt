package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.source.SourceLocator
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.playback.PlaybackIntent
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.PlaybackMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The per-row long-press actions shared by every feed, both pillars — queue and
 * playlist wiring lives here once so no screen re-implements it. A feed item's
 * pillar/handle is inferred from its media URL ([toPlayableOrNull]); items
 * without a playable URL yet simply can't be queued (the action no-ops).
 */
/**
 * The two things a row action needs from the surrounding UI and cannot do itself: say
 * something, and open the player. Bundled because they travel together and are the only
 * parts of [MediaItemActions] that are not pure app state.
 */
interface UiEffects {
    fun announce(message: String)

    /** Says that what was tapped could not be done, which must never end in a log line only. */
    fun couldNot(refusal: RowRefusal)
    fun expandPlayer()
    fun modeMessage(audio: Boolean): String = ""
}

/**
 * Reading and changing the listen/watch mode — one concern, so one dependency.
 *
 * They arrived here as two: an [AppPreferences] to write with, and a hand-rolled
 * `mode == AUDIO` to read with. That read is wrong on [PlaybackMode.AUTO], which is the shipped
 * default and means "audio on mobile data" — so on 4G a row said "Listen only" while already
 * listening, and never offered the picture back. Bundling them means the next caller cannot take the
 * write and re-invent the read.
 */
interface ListenMode {
    /** Whether we are listening RIGHT NOW, network resolved. */
    val listening: Boolean

    fun listeningFor(itemId: MediaItemId): Boolean = listening

    /** Make listening (or watching) the mode from here on. */
    fun choose(audio: Boolean)
}

class MediaItemActions internal constructor(
    private val queue: PlaybackQueue,
    private val openPlaylistPicker: (List<MediaItem>) -> Unit,
    private val locator: SourceLocator,
    private val scope: CoroutineScope,
    private val mode: ListenMode,
    private val ui: UiEffects,
    private val channels: ChannelChooser? = null,
) {
    /**
     * Whether we are listening, so a row can label its action "Listen only" vs "Watch with video".
     *
     * Asked of the caller rather than derived here, because this read used to be `mode == AUDIO` and
     * that is FALSE on [PlaybackMode.AUTO] however metered the connection is -- and AUTO is the shipped
     * default. On mobile data the app played audio while every row offered "Listen only" and never
     * offered the picture back. One answer now, the one playback uses.
     */
    val audioMode: Boolean get() = mode.listening

    fun audioModeFor(itemId: MediaItemId): Boolean = mode.listeningFor(itemId)

    /**
     * Plays [item] the other way round and **makes that the mode**, announcing it —
     * a row action that silently changed a global setting would be baffling, and
     * hiding the mode in a settings screen would be worse.
     */
    fun switchMode(
        item: MediaItem,
        toAudio: Boolean,
        audioOnMessage: String,
        videoOnMessage: String,
        from: String = "row",
    ) {
        PlaybackIntent.mark(if (toAudio) "switch to audio ($from)" else "switch to video ($from)")
        mode.choose(audio = toAudio)
        // Asking a row for video is asking for the PICTURE, so it has to overrule a sound-only rescue
        // the same way the player's own Watch button does. Without this the mode changed, the toast said
        // video was on, and the item came back as sound only -- because the refusal is sticky per item
        // and only WatchViewModel cleared it. Report 0.1.444, "can't see video?mmm": mode=VIDEO and
        // three routes still carrying listen=true. See TheSoundRungPlaysTheFailINGItemTest.
        if (!toAudio) queue.wantsThePictureAgain(item.id)
        val message = (if (toAudio) audioOnMessage else videoOnMessage).ifBlank { ui.modeMessage(toAudio) }
        if (message.isNotBlank()) ui.announce(message)
        val playable = item.toPlayableOrNull() ?: return
        scope.launch { queue.playInChosenMode(playable) }
    }

    fun playNext(item: MediaItem) {
        playableOrRefused(item, "play next")?.let(queue::playNext)
    }

    fun addToQueue(item: MediaItem) {
        playableOrRefused(item, "add to queue")?.let(queue::enqueue)
    }

    private fun playableOrRefused(item: MediaItem, asked: String): PlayableItem? {
        val playable = item.toPlayableOrNull()
        if (playable == null) {
            Diag.warn("queue", "$asked: \"${item.title}\" has nothing to play")
            ui.couldNot(RowRefusal.NothingToPlay(item))
        }
        return playable
    }

    fun queueAll(items: List<MediaItem>, next: Boolean) {
        val playable = items.mapNotNull { it.toPlayableOrNull() }
        Diag.log("queue", "bulk ${if (next) "play next" else "add"}: ${playable.size} of ${items.size} playable")
        if (next) queue.playNextAll(playable) else queue.enqueueAll(playable)
        if (playable.size < items.size) ui.couldNot(RowRefusal.LeftOut(items.size - playable.size))
    }

    fun addToPlaylist(item: MediaItem) = addToPlaylist(listOf(item))

    fun addToPlaylist(items: List<MediaItem>) {
        openPlaylistPicker(items)
    }

    /**
     * Plays the item **without touching the queue** — a one-off, so a carefully
     * built queue survives. The counterpart to tapping, which queues.
     *
     * Opens the full player with it, once it is actually playing. Peeking is "show me
     * this one thing", so leaving it to start invisibly behind the list you peeked from
     * made the action feel like it had done nothing (Dewi, 2026-07-30). Gated on the play
     * succeeding — expanding on a failed resolve would leave the player poised to spring
     * open the next time anything played.
     */
    fun peek(item: MediaItem) {
        val playable = playableOrRefused(item, "peek") ?: return
        scope.launch {
            val playing = queue.peek(playable)
            Diag.log("peek", "\"${item.title}\" -> ${if (playing) "playing, opening the player" else "did not start"}")
            if (playing) ui.expandPlayer()
        }
    }

    /**
     * Resolves the item's source and hands it to [onResolved] to navigate to.
     * A subscribed podcast feed is a local lookup; a video's channel is resolved
     * through the engine, so this may take a moment. Says so when the source
     * can't be determined.
     */
    fun goToSource(item: MediaItem, onResolved: (MediaSource) -> Unit) {
        scope.launch {
            when (val choice = channels?.choose(item, ChannelChooser.Purpose.GO)) {
                is ChannelChooser.Choice.Picked -> {
                    Diag.log("nav", "go to source \"${item.title}\": channel picked \"${choice.channel.title}\"")
                    onResolved(choice.channel)
                    return@launch
                }
                ChannelChooser.Choice.Dismissed -> {
                    Diag.log("nav", "go to source \"${item.title}\": the which-channel question was dismissed")
                    return@launch
                }
                else -> Unit
            }
            val source = locator.locate(item)
            Diag.log(
                "nav",
                "go to source \"${item.title}\" [pillar=${item.pillar} sourceId=${item.sourceId.value}] -> " +
                    when (source) {
                        null -> "nothing found, not navigating"
                        is MediaSource.VideoChannel -> "channel \"${source.title}\" ${source.channelUrl.value}"
                        is MediaSource.PodcastFeed -> "podcast \"${source.title}\" ${source.feedUrl.value}"
                    },
            )
            if (source == null) ui.couldNot(RowRefusal.NoSource(item)) else onResolved(source)
        }
    }
}

/** Wires [MediaItemActions] from the container, hosting the add-to-playlist picker. */
@Composable
fun rememberMediaItemActions(container: AppContainer): MediaItemActions {
    val adder = com.dewijones92.totum.ui.playlist.rememberPlaylistPicker(container)
    val context = LocalContext.current
    val resources = LocalResources.current
    val expandPlayer = LocalExpandPlayer.current
    return remember(container, adder, context, resources, expandPlayer) {
        MediaItemActions(
            queue = container.playbackQueue,
            openPlaylistPicker = adder,
            locator = container.sourceLocator,
            // Not the page's: changing tabs while a play is being resolved must not cancel it.
            scope = container.applicationScope,
            mode = object : ListenMode {
                override val listening: Boolean get() = container.listeningNow
                override fun listeningFor(itemId: MediaItemId): Boolean =
                    container.playbackQueue.pictureRule.listening(itemId)
                override fun choose(audio: Boolean) =
                    container.playbackQueue.pictureRule.choose(listen = audio, container.appPreferences)
            },
            ui = object : UiEffects {
                override fun announce(message: String) = container.teller.wentWell(message, "mode")

                override fun couldNot(refusal: RowRefusal) = container.teller.failed(refusal.words(resources), "row")

                override fun expandPlayer() = expandPlayer()

                override fun modeMessage(audio: Boolean): String =
                    context.modeWords(listen = audio, container.playbackController.playsOn.value)
            },
            channels = container.channelChooser,
        )
    }
}
