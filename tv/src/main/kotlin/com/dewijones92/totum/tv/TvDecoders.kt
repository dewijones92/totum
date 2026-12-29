package com.dewijones92.totum.tv

import android.media.MediaCodecList

internal fun decodersOfThisTv(): Set<String> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
    .filterNot { it.isEncoder }
    .flatMap { it.supportedTypes.asList() }
    .toSet()
