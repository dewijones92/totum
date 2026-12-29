package com.dewijones92.totum.video

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.withSound
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.WhatCame

/**
 * What the address of a YouTube stream says about the sound behind it. One that names a video type is called a film, so
 * the log and the brake see it for what it is.
 */
internal fun soundBehind(url: HttpUrl): WhatCame {
    val said = url.value.substringAfter('?', "").split('&').associate {
        it.substringBefore('=') to it.substringAfter('=', "").replace("%2F", "/", ignoreCase = true)
    }
    val mime = said["mime"].orEmpty()
    return WhatCame(
        DownloadRoute.SIGNED_IN,
        FetchedFormat(
            carries = if (mime.startsWith("video/")) Carries.FILM else Carries.SOUND,
            id = said["itag"],
            container = mime.substringAfter('/', "").ifEmpty { null },
            sizeBytes = RangedFetch.lengthOf(url),
            lengthSeconds = said["dur"]?.toDoubleOrNull()?.toLong()?.takeIf { it > 0 },
        ),
    )
}

/** The film that [quality] is, in one stream or as a picture that gets its sound from another. */
internal fun filmBehind(quality: VideoQuality): WhatCame {
    val film = soundBehind(quality.videoUrl).format
        .copy(carries = Carries.FILM, videoCodec = quality.codec, height = quality.height)
    val sound = quality.audioUrl?.let { soundBehind(it).format }
    return WhatCame(DownloadRoute.SIGNED_IN, if (sound == null) film else film.withSound(sound))
}
