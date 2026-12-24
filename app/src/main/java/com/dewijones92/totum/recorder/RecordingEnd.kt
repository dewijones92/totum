package com.dewijones92.totum.recorder

import android.media.MediaRecorder
import androidx.annotation.StringRes
import com.dewijones92.totum.R

internal enum class StoppedItself(@StringRes val said: Int) {
    NO_ROOM(R.string.recorder_stopped_no_room),
    COULD_NOT_GO_ON(R.string.recorder_stopped_could_not_go_on),
}

internal fun stoppedItselfAt(info: Int): StoppedItself? =
    StoppedItself.COULD_NOT_GO_ON.takeIf { info == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED }

internal fun leftFreeFrom(freeAtStart: Long): Long =
    (freeAtStart - LEAST_BYTES).coerceIn(0, KEPT_FREE_BYTES)

internal fun isOutOfRoom(freeNow: Long?, leftFree: Long?): Boolean =
    freeNow != null && leftFree != null && freeNow <= leftFree

internal sealed interface RecordingResult {
    data class Saved(val bytes: Long) : RecordingResult

    data object TooShort : RecordingResult

    data class Lost(val why: String) : RecordingResult

    data class NotInTheGalleryYet(val why: String) : RecordingResult
}

internal fun recordingResult(
    stoppedWell: Boolean,
    bytes: Long,
    playableMs: Long?,
    tookMs: Long,
    stoppedItself: StoppedItself? = null,
): RecordingResult {
    val tooShort = tookMs < TOO_SHORT_MS && stoppedItself == null
    if (stoppedWell && bytes > 0) return RecordingResult.Saved(bytes)
    return when (val verdict = orphanVerdict(bytes, playableMs)) {
        OrphanVerdict.Publish -> RecordingResult.Saved(bytes)
        is OrphanVerdict.Delete ->
            if (tooShort) RecordingResult.TooShort else RecordingResult.Lost(verdict.why)
    }
}

private const val KEPT_FREE_BYTES = 200L * 1024 * 1024
private const val LEAST_BYTES = 10L * 1024 * 1024
private const val TOO_SHORT_MS = 2_000L
