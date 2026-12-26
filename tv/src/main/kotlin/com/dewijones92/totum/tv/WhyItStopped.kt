package com.dewijones92.totum.tv

import androidx.media3.common.PlaybackException
import com.dewijones92.totum.playback.cast.tv.TvFailure

internal fun kindOf(errorCode: Int, begun: Boolean, mimeType: String?): TvFailure.Kind = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    -> TvFailure.Kind.NOT_THERE
    in FETCHING -> if (begun) TvFailure.Kind.BROKE_OFF else TvFailure.Kind.NOT_REACHED
    in READING -> TvFailure.Kind.FILE
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    -> when (mimeType?.substringBefore('/')) {
        "video" -> TvFailure.Kind.PICTURE
        "audio" -> TvFailure.Kind.SOUND
        else -> TvFailure.Kind.OTHER
    }
    in DECODING -> TvFailure.Kind.DECODER
    else -> TvFailure.Kind.OTHER
}

private val FETCHING = 2_000..2_999
private val READING = 3_000..3_999
private val DECODING = 4_000..4_999
