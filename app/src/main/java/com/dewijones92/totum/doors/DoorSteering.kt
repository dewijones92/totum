package com.dewijones92.totum.doors

import android.content.Context
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.SharesInFlight
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchOutcome
import com.dewijones92.totum.data.search.SearchQuery
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.barDecision
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.placeholderFor
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.queue.playCurrentOrNext
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.ui.common.LONG_OFFER_MS
import com.dewijones92.totum.ui.common.toMediaItem
import com.dewijones92.totum.ui.search.SearchRequests
import com.dewijones92.totum.ui.search.SearchViewModel
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes

internal class DoorSteering(
    private val context: Context,
    private val container: AppContainer,
    private val who: String,
) {

    private val device: String?
        get() = container.targets.run { targets.value.barDecision(selected.value).state?.target?.id }

    fun play(): Answer = onTheDevice(TargetAction.PLAY) {
        if (container.playbackController.state.value != null) {
            container.playbackController.setPlaying(true)
        } else {
            container.applicationScope.launch {
                container.playbackQueue.playCurrentOrNext("another app's play, with nothing loaded")
            }
        }
    }

    fun pause(): Answer = onTheDevice(TargetAction.PAUSE) { container.playbackController.setPlaying(false) }

    fun next(): Answer =
        onTheDevice(TargetAction.NEXT) { container.queueSkips.skip(SkipDirection.NEXT, "another app") }

    private fun onTheDevice(action: TargetAction, here: () -> Unit): Answer {
        val there = device
        if (there == null) here() else container.targets.act(there, TargetControl(action))
        return Answer(done = true, "$action on ${there ?: "this phone"}")
    }

    fun sleepIn(minutes: Int): Answer {
        val there = device
        if (there == null) {
            container.sleepTimer.start(minutes.minutes)
        } else {
            container.targets.startSleep(there, minutes.minutes)
        }
        val words = context.resources.getQuantityString(R.plurals.door_sleep_set, minutes, who, minutes)
        container.teller.wentWell(words, DoorKeeper.TAG)
        return Answer(done = true, "sleep timer of $minutes minutes on ${there ?: "this phone"}")
    }

    fun addToQueue(video: HttpUrl): Answer = lookedUp(video, "the queue") { item ->
        val playable = PlayableItem(item, PlayHandle.Video(video))
        if (!container.playbackQueue.enqueue(playable)) return@lookedUp
        val added = container.playbackQueue.state.value.entries.firstOrNull { it.item.item.id == item.id }
        container.teller.tell(
            Message.Plain(
                context.getString(R.string.door_added, who, ItemShields.titleOf(item)),
                DoorKeeper.TAG,
                added?.let {
                    MessageButton(context.getString(R.string.undo), LONG_OFFER_MS) {
                        container.playbackQueue.remove(it)
                    }
                },
            ),
        )
    }

    fun download(video: HttpUrl): Answer = lookedUp(video, "the downloads") { item ->
        container.downloadChooser.requestWithoutAsking(listOf(item), "another app")
        val words = context.getString(R.string.door_downloads, who, ItemShields.titleOf(item))
        container.teller.wentWell(words, DoorKeeper.TAG)
    }

    private fun lookedUp(video: HttpUrl, goesTo: String, use: (MediaItem) -> Unit): Answer {
        val placeholder = placeholderFor(video, SOURCE) ?: return Answer(done = false, "refused, no video in the link")
        SharesInFlight.launch(container.applicationScope) {
            use(container.videoPlaybackLauncher.describe(video, SOURCE) ?: placeholder)
        }
        return Answer(done = true, "looking a video up for $goesTo")
    }

    fun playTheFirstFound(words: String): Answer {
        context.startActivity(MainActivity.intent(context, openPlayer = true))
        container.applicationScope.launch {
            val outcome = container.videoSearchSource.search(SearchQuery(words), LOOKED_AT, null)
            val found = (outcome as? SearchOutcome.Success)?.page?.items.orEmpty()
                .filterIsInstance<SearchHit.Video>()
                .firstOrNull { !it.membersOnly }
            if (found == null) {
                Diag.log(DoorKeeper.TAG, "dewidebug nothing to play was found for another app; the search is opened")
                SearchRequests.request(words, via = "another app, nothing found to play at once")
            } else {
                val item = found.toMediaItem(SearchViewModel.AD_HOC_VIDEO_SOURCE)
                val playable = PlayableItem(item, PlayHandle.Video(found.watchUrl))
                val plays = container.playbackQueue.playNow(playable, reason = PlayReason.Chosen(ChosenWay.LINK))
                Diag.log(DoorKeeper.TAG, "dewidebug the first video found for another app: plays=$plays")
                val told = context.getString(R.string.door_plays, who, ItemShields.titleOf(item))
                if (plays) container.teller.wentWell(told, DoorKeeper.TAG)
            }
        }
        return Answer(done = true, "looking for ${words.length} characters, to play the first video found")
    }

    private companion object {
        val SOURCE = SourceId("another-app")
        const val LOOKED_AT = 10
    }
}
