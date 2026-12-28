package com.dewijones92.totum.tv

import androidx.media3.common.PlaybackException
import com.dewijones92.totum.playback.cast.tv.TvFailure

internal fun kindOf(
    errorCode: Int,
    begun: Boolean,
    mimeType: String?,
    cause: Throwable? = null,
): TvFailure.Kind = when {
    generateSequence(cause) { it.cause }.any { it is NotFromThePhone } -> TvFailure.Kind.NOT_FROM_THE_PHONE
    errorCode in NOT_THERE -> TvFailure.Kind.NOT_THERE
    errorCode in NO_ANSWER -> if (begun) TvFailure.Kind.BROKE_OFF else TvFailure.Kind.NOT_REACHED
    errorCode in READING -> TvFailure.Kind.FILE
    errorCode in NO_DECODER -> when (mimeType?.substringBefore('/')) {
        "video" -> TvFailure.Kind.PICTURE
        "audio" -> TvFailure.Kind.SOUND
        else -> TvFailure.Kind.OTHER
    }
    errorCode in DECODING -> TvFailure.Kind.DECODER
    errorCode in PROTECTION -> TvFailure.Kind.PROTECTED
    else -> TvFailure.Kind.OTHER
}

private val NOT_THERE = setOf(
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
)
private val NO_ANSWER = setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)
private val NO_DECODER = setOf(
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
)
private val READING = 3_000..3_999
internal val DECODING = 4_000..4_999
private val PROTECTION = 6_000..6_999
