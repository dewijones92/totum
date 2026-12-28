package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.VideoCodecFamily
import java.util.concurrent.ConcurrentHashMap

/** What was found out about an item that is sent once more, by its id. Starting afresh forgets all of that. */
internal class SentOnceMore {
    val steppingDown: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val soundOnlyNext: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Refused as it was, so its picture is converted from now on. */
    val converted: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val ceilings = ConcurrentHashMap<String, PictureCeiling>()
    val codecSteps = ConcurrentHashMap<String, Int>()
    val triedAfterwards = ConcurrentHashMap<String, Pair<String, VideoCodecFamily>>()
    val versions = ConcurrentHashMap<String, Int>()

    /** Asked once for every session: whether it is the same item once more. */
    fun isWhatOpens(mediaId: String): Boolean {
        if (steppingDown.remove(mediaId)) return true
        converted.remove(mediaId)
        listOf(ceilings, codecSteps, triedAfterwards, versions).forEach { it.remove(mediaId) }
        return false
    }

    fun clear() {
        listOf(steppingDown, soundOnlyNext, converted).forEach { it.clear() }
        listOf(ceilings, codecSteps, triedAfterwards, versions).forEach { it.clear() }
    }
}
