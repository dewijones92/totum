package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.queue.PlaybackQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal class PictureFollowsTheDevice(
    private val playsOn: Flow<PlaysOn?>,
    private val queue: PlaybackQueue,
    private val castMoves: () -> Boolean,
    private val itemOnItsWay: () -> Boolean,
    private val scope: CoroutineScope,
) {
    private var wasOnAChromecast = false

    fun start() {
        scope.launch { playsOn.distinctUntilChanged().collect(::nowOn) }
    }

    private suspend fun nowOn(there: PlaysOn?) {
        queue.pictureRule.nowOn(there)
        val chromecast = castMoves()
        val leaveIt = when {
            chromecast || wasOnAChromecast -> "a Chromecast has its own way over"
            itemOnItsWay() -> "a chosen item is on its way to it"
            else -> null
        }
        wasOnAChromecast = chromecast
        val where = there?.device ?: "this phone"
        if (leaveIt != null) {
            Diag.log("cast", "dewidebug it plays on $where now; the item is not loaded again: $leaveIt")
            return
        }
        val changed = queue.followTheDevice(there?.device)
        Diag.log("cast", "dewidebug it plays on $where now; sound or picture changed=$changed")
    }
}
