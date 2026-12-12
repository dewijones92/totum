package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Busy
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.source.ChannelCredits
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class ChannelChooser(
    private val credits: ChannelCredits,
    private val operations: Operations? = null,
    private val finding: (String) -> String = { it },
) {
    enum class Purpose { GO, FOLLOW }

    class Ask(val item: MediaItem, val channels: List<MediaSource.VideoChannel>, val purpose: Purpose) {
        private val answer = CompletableDeferred<MediaSource.VideoChannel?>()

        fun pick(channel: MediaSource.VideoChannel) {
            answer.complete(channel)
        }

        fun dismiss() {
            answer.complete(null)
        }

        internal suspend fun await(): MediaSource.VideoChannel? = answer.await()
    }

    sealed interface Choice {
        data class Picked(val channel: MediaSource.VideoChannel) : Choice

        data object Dismissed : Choice

        data object JustOne : Choice

        data object Unknown : Choice

        data object AlreadyLookingUp : Choice
    }

    private val asking = MutableSharedFlow<Ask>(extraBufferCapacity = 1)
    val asks: SharedFlow<Ask> = asking.asSharedFlow()

    fun mayAsk(item: MediaItem): Boolean = credits.mayCreditSeveral(item)

    suspend fun choose(item: MediaItem, purpose: Purpose): Choice {
        if (!credits.mayCreditSeveral(item)) return Choice.JustOne
        if (asking.subscriptionCount.value == 0) {
            Diag.warn("nav", "channel chooser for \"${item.title}\": nothing is showing questions, so it was not asked")
            return Choice.Unknown
        }
        val key = "channels:${item.id.value}"
        if (operations?.isRunning(key) == true) {
            Diag.log("nav", "channels of ${item.id.value}: already being looked up; tap ignored")
            return Choice.AlreadyLookingUp
        }
        val channels = operations.showing(key, finding(item.title)) {
            Busy.during("channels of ${item.id.value}") { credits.channelsOf(item) }
        }
        return when {
            channels.isEmpty() -> Choice.Unknown
            channels.size == 1 -> Choice.Picked(channels.single()).also {
                Diag.log("nav", "\"${item.title}\" byline \"${item.author}\" credits one channel: ${it.channel.title}")
            }
            else -> {
                val ask = Ask(item, channels, purpose)
                asking.emit(ask)
                val picked = ask.await()
                Diag.log(
                    "nav",
                    "channel chooser ($purpose) for \"${item.title}\" offered ${channels.size}: " +
                        (picked?.let { "picked ${it.title} ${it.channelUrl.value}" } ?: "dismissed"),
                )
                FirstUses.note(
                    FirstUses.Feature.CHANNEL_CHOOSER_ASKED,
                    "purpose=$purpose offered=${channels.size} byline=\"${item.author}\"",
                    picked?.let { "picked ${it.title}" } ?: "dismissed",
                )
                picked?.let { Choice.Picked(it) } ?: Choice.Dismissed
            }
        }
    }
}
