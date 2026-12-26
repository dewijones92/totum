package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.TakesFile

public object AirPlayFiles {
    private val FILMS = setOf("video/mp4", "video/quicktime")
    private val SOUNDS = setOf("audio/mpeg", "audio/mp4", "audio/aac", "audio/wav", "audio/aiff", "audio/flac")
    private val PICTURES = setOf("avc1", "avc3", "hvc1", "hev1")

    public fun takes(file: FileKind): TakesFile {
        val pictureIsCarried = file.codec?.let { it in PICTURES } ?: true
        val isCarried = file.type in SOUNDS || file.type in FILMS && pictureIsCarried
        return if (isCarried) TakesFile.As(file.type) else TakesFile.No(NoOriginal.THIS_WAY_CANNOT_CARRY_IT)
    }
}
