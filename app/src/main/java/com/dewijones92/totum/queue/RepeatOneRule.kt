package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.video.PictureLimit

sealed interface QueueSavePausedReason {
    data class TimedOut(val waitedMs: Long) : QueueSavePausedReason
    data class LoadFailed(val detail: String) : QueueSavePausedReason
    data class SaveFailed(val detail: String) : QueueSavePausedReason
}

sealed interface QueueNotice {
    data class RepeatOneOff(val groupTitle: String) : QueueNotice
    data class CarriedOn(val positionMs: Long, val from: ReachedOn? = null) : QueueNotice
    data class AlreadyQueued(
        val item: PlayableItem,
        val position: Int,
        val playing: Boolean,
        val next: Boolean,
    ) : QueueNotice {
        val canMoveUp: Boolean get() = !playing && !next
    }
    data class MovedNext(val item: PlayableItem, val from: Int, val to: Int) : QueueNotice
    data class SomeAlreadyQueued(val count: Int) : QueueNotice
    data class NothingToExplore(val afterAFilm: Boolean) : QueueNotice
    data class SavePaused(val reason: QueueSavePausedReason) : QueueNotice
    data class PictureSteppedDown(val rungText: String, val forTheLink: Boolean = false) : QueueNotice
    data class WouldNotPlayThere(val item: PlayableItem, val device: String?, val reason: String) : QueueNotice
    data class FileIsGone(val item: PlayableItem) : QueueNotice
    data class StaysWithoutItsPicture(val item: PlayableItem, val device: String?) : QueueNotice
    data class NoScreenThere(val on: PlaysOn) : QueueNotice
    data class BeyondThisDevice(val limit: PictureLimit) : QueueNotice
}

class RepeatOneRule(
    private val chosen: () -> RepeatMode,
    private val kidLocked: () -> Boolean,
    private val setMode: (RepeatMode) -> Unit,
) {
    fun switchOffForRunOf(groupTitle: String): Boolean {
        val mode = chosen()
        return when {
            mode != RepeatMode.ONE -> false.also {
                Diag.log("queue", "run of \"$groupTitle\" starts: repeat is $mode, left as it is")
            }
            kidLocked() -> false.also {
                Diag.log("queue", "run of \"$groupTitle\" starts: repeat one is chosen but kid lock sets repeat itself")
            }
            else -> true.also {
                Diag.log("queue", "run of \"$groupTitle\" starts: repeat one was on, switched off so the run moves on")
                setMode(RepeatMode.OFF)
            }
        }
    }
}
