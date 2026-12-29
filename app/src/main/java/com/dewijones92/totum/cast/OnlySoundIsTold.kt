package com.dewijones92.totum.cast

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.pictureForSwitching
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.OnlySound
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.SoundOrPicture
import com.dewijones92.totum.queue.SoundWhy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The queue decides between sound and picture; the card of a device gives the same reason. */
internal fun CoroutineScope.tellWhyOnlySound(queue: PlaybackQueue, tell: (OnlySound?) -> Unit): Job = launch {
    combine(queue.soundOrPicture, queue.nowPlaying) { decided, playing -> whyOnlySound(decided, playing) }
        .distinctUntilChanged()
        .collect { tell(it) }
}

internal fun whyOnlySound(decided: Pair<MediaItemId, SoundOrPicture>?, playing: PlayableItem?): OnlySound? {
    val (id, now) = decided ?: return null
    val hasPicture = playing?.takeIf { it.item.id == id }?.pictureForSwitching == Picture.YES
    if (!hasPicture || now !is SoundOrPicture.Sound) return null
    return now.why.onTheCard()?.let { OnlySound(id.value, it) }
}

/** Null for a reason that counts on the phone only: a device gets one of its own as soon as it plays there. */
private fun SoundWhy.onTheCard(): Reason? = when (this) {
    SoundWhy.PICTURE_GIVEN_UP, SoundWhy.PICTURE_NOT_LOADED -> Reason.PICTURE_COULD_NOT_BE_LOADED
    SoundWhy.MOBILE_DATA -> Reason.ON_MOBILE_DATA
    SoundWhy.NO_SCREEN_THERE -> Reason.PLAYS_SOUND_ONLY
    SoundWhy.LISTEN_MODE, SoundWhy.LISTEN_PRESSED_THERE, SoundWhy.LISTEN_PRESSED_FOR_THIS_SONG ->
        Reason.ONLY_SOUND_WAS_ASKED_FOR
    SoundWhy.ONLY_THE_SOUND_IS_SAVED -> Reason.ONLY_THE_SOUND_IS_SAVED
    SoundWhy.MUSIC_ON_THE_PHONE, SoundWhy.PICTURE_NOT_SHOWN_HERE -> null
}
