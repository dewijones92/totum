package com.dewijones92.totum.ui.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Something the account holds of one video, such as its rating. A tap is shown before YouTube has answered. When every
 * tap is answered, it shows what YouTube took last, or what the account said, and never a tap that was refused.
 */
internal class AccountMark<T>(private val notRead: T) {

    private inner class OfOneVideo {
        var known = notRead
        var taps = 0
        var tapTaken = 0
        var unanswered = 0
    }

    private var here = OfOneVideo()
    private val _shown = MutableStateFlow(notRead)
    val shown: StateFlow<T> = _shown.asStateFlow()

    /** Another video. What still comes for the one before is not shown. */
    fun startAgain() {
        here = OfOneVideo()
        _shown.value = notRead
    }

    /** What the account says. It was asked before a tap that YouTube has taken, so then it is old. */
    fun says(value: T) {
        if (here.tapTaken > 0) return
        here.known = value
        if (here.unanswered == 0) _shown.value = value
    }

    /** Shows [target] at once. What it gives back is told whether YouTube took it. */
    fun shows(target: T): (Boolean) -> Unit {
        val video = here
        val tap = ++video.taps
        video.unanswered++
        _shown.value = target
        return { taken ->
            video.unanswered--
            if (taken && tap > video.tapTaken) {
                video.known = target
                video.tapTaken = tap
            }
            if (video.unanswered == 0 && video === here) _shown.value = video.known
        }
    }
}
