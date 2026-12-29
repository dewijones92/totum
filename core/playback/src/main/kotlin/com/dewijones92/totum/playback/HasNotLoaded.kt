package com.dewijones92.totum.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline

/** Nothing of the current item has been read yet, so the player does not know its length and refuses a jump in it. */
internal val Player.hasNotLoaded: Boolean
    get() {
        val timeline = currentTimeline
        val index = currentMediaItemIndex
        return index < timeline.windowCount && timeline.getWindow(index, Timeline.Window()).isPlaceholder
    }
