package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.VideoCodecFamily
import java.util.concurrent.ConcurrentHashMap

/** What was found out about an item that is sent once more, by its id. Starting afresh forgets all of that. */
internal class SentOnceMore {
    val steppingDown: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Every picture of it was refused, so its sound goes alone until it starts afresh. */
    val soundOnly: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Refused as it was, so its picture is converted until it starts afresh. */
    val converted: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val ceilings = ConcurrentHashMap<String, PictureCeiling>()
    val codecSteps = ConcurrentHashMap<String, Int>()
    val triedAfterwards = ConcurrentHashMap<String, Pair<String, VideoCodecFamily>>()
    val versions = ConcurrentHashMap<String, Int>()

    /** Of what opens next. One that starts afresh goes as it is, because [isWhatOpens] forgets this too. */
    fun wasRefused(mediaId: String): Boolean = mediaId in converted && mediaId in steppingDown

    /** Of what opens next, and forgotten in the same way. */
    fun goesWithoutPicture(mediaId: String): Boolean = mediaId in soundOnly && mediaId in steppingDown

    /** Asked once for every session: whether it is the same item once more. */
    fun isWhatOpens(mediaId: String): Boolean {
        if (steppingDown.remove(mediaId)) return true
        converted.remove(mediaId)
        soundOnly.remove(mediaId)
        listOf(ceilings, codecSteps, triedAfterwards, versions).forEach { it.remove(mediaId) }
        return false
    }

    fun clear() {
        listOf(steppingDown, soundOnly, converted).forEach { it.clear() }
        listOf(ceilings, codecSteps, triedAfterwards, versions).forEach { it.clear() }
    }
}
