package com.dewijones92.totum.playback

import android.os.Bundle
import com.dewijones92.totum.domain.Picture

internal const val EXTRA_HAS_PICTURE: String = "com.dewijones92.totum.HAS_PICTURE"

internal fun Bundle.putPicture(picture: Picture) {
    if (picture != Picture.UNKNOWN) putString(EXTRA_HAS_PICTURE, picture.name)
}

internal fun Bundle?.picture(): Picture {
    val name = this?.getString(EXTRA_HAS_PICTURE)
    return Picture.entries.firstOrNull { it.name == name } ?: Picture.UNKNOWN
}
