package com.dewijones92.totum.stats

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaybackState

data class PlaySight(
    val itemId: String,
    val wantsToPlay: Boolean,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
)

fun PlaybackState.sight(): PlaySight = PlaySight(
    itemId = itemId.value,
    wantsToPlay = wantsToPlay,
    isPlaying = isPlaying,
    isBuffering = isBuffering,
)

class PlayQualityTracker(
    private val record: (StatEvent.PlayQuality) -> Unit,
    private val pictureOf: (String) -> PlayedPicture?,
    private val wallClockMs: () -> Long,
    private val monotonicMs: () -> Long,
) {
    private class Play(val sight: PlaySight, val beganAt: Long) {
        var askedAt: Long? = null
        var startMs: Long? = null
        var stalls = 0
        var bufferingMs = 0L
        var bufferingSince: Long? = null
    }

    private var play: Play? = null

    fun observe(sight: PlaySight?) {
        val now = monotonicMs()
        if (sight == null || sight.itemId != play?.sight?.itemId) {
            finish(if (sight == null) "nothing is loaded now" else "another item took over")
        }
        if (sight == null) return
        val current = play ?: begin(sight) ?: return
        step(current, sight, now)
    }

    private fun begin(sight: PlaySight): Play? {
        if (!sight.wantsToPlay) return null
        return Play(sight, wallClockMs()).also {
            play = it
            Diag.log("play-quality", "dewidebug play began: item=${sight.itemId} tracking its start")
        }
    }

    private fun step(current: Play, sight: PlaySight, now: Long) {
        if (current.startMs == null) {
            stepBeforeStart(current, sight, now)
        } else {
            stepAfterStart(current, sight, now)
        }
    }

    private fun stepBeforeStart(current: Play, sight: PlaySight, now: Long) {
        if (!sight.wantsToPlay) {
            current.askedAt = null
            return
        }
        val asked = current.askedAt ?: now.also { current.askedAt = it }
        if (sight.isPlaying) {
            current.startMs = now - asked
            Diag.log(
                "play-quality",
                "dewidebug play started: item=${sight.itemId} startMs=${now - asked} " +
                    "(counted from the first sight of it wanting to play)",
            )
        }
    }

    private fun stepAfterStart(current: Play, sight: PlaySight, now: Long) {
        val stalledNow = sight.wantsToPlay && sight.isBuffering && !sight.isPlaying
        val since = current.bufferingSince
        when {
            stalledNow && since == null -> {
                current.bufferingSince = now
                current.stalls++
            }
            !stalledNow && since != null -> {
                current.bufferingMs += now - since
                current.bufferingSince = null
            }
        }
    }

    fun finish(why: String) {
        val done = play ?: return
        play = null
        val now = monotonicMs()
        done.bufferingSince?.let { done.bufferingMs += now - it }
        val picture = pictureOf(done.sight.itemId)
        val event = StatEvent.PlayQuality(
            at = done.beganAt,
            playId = "${done.sight.itemId}@${done.beganAt}",
            itemId = done.sight.itemId,
            startMs = done.startMs,
            stalls = done.stalls,
            bufferingMs = done.bufferingMs,
            playedHeight = picture?.played,
            rememberedHeight = picture?.remembered,
        )
        record(event)
        Diag.log(
            "play-quality",
            "dewidebug play recorded ($why): item=${event.itemId} startMs=${event.startMs ?: "never started"} " +
                "stalls=${event.stalls} bufferingMs=${event.bufferingMs} " +
                "playedHeight=${event.playedHeight ?: "unknown"} rememberedHeight=${event.rememberedHeight ?: "none"}",
        )
    }
}

data class PlayedPicture(val played: Int?, val remembered: Int?)

private const val PICTURES_KEPT = 32

class PlayedPictures {
    private val byItem = object : LinkedHashMap<String, PlayedPicture>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlayedPicture>?) =
            size > PICTURES_KEPT
    }

    @Synchronized
    fun note(itemId: String, played: Int?, remembered: Int?) {
        byItem[itemId] = PlayedPicture(played, remembered)
    }

    @Synchronized
    fun of(itemId: String): PlayedPicture? = byItem[itemId]
}
