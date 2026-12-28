package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.SinkList

internal object WhatItPlays {
    private const val AVC = "video/avc"
    private const val HEVC = "video/hevc"
    private const val MPEG4 = "video/mp4v-es"
    private const val MPEG2 = "video/mpeg2"
    private const val H263 = "video/3gpp"
    private const val AV1 = "video/av01"
    private const val VP8 = "video/x-vnd.on2.vp8"
    private const val VP9 = "video/x-vnd.on2.vp9"
    private const val AAC = "audio/mp4a-latm"
    private const val OPUS = "audio/opus"
    private const val VORBIS = "audio/vorbis"

    private class Kind(val type: String, vararg val needsOneOf: String)

    private val KINDS = listOf(
        Kind("video/mp4", AVC, HEVC, MPEG4, AV1, H263),
        Kind("video/quicktime", AVC, HEVC, MPEG4),
        Kind("video/3gpp", AVC, MPEG4, H263),
        Kind("video/x-matroska", AVC, HEVC, MPEG4, AV1, VP8, VP9),
        Kind("video/webm", AV1, VP8, VP9),
        Kind("video/mp2t", AVC, HEVC, MPEG2),
        Kind("video/mpeg", MPEG2),
        Kind("video/x-msvideo", AVC, MPEG4),
        Kind("video/x-flv", AVC),
        Kind(Http.MPD, AVC),
        Kind("audio/mpeg", "audio/mpeg"),
        Kind("audio/mp4", AAC),
        Kind("audio/aac", AAC),
        Kind("audio/flac", "audio/flac"),
        Kind("audio/ogg", OPUS, VORBIS),
        Kind("audio/webm", OPUS, VORBIS),
        Kind("audio/ac3", "audio/ac3"),
        Kind("audio/eac3", "audio/eac3"),
    )

    fun sink(decoders: Set<String>): String {
        val known = decoders.map { it.lowercase() }.toSet()
        val types = KINDS.filter { kind -> kind.needsOneOf.any { it in known } }.map { it.type } + "audio/wav"
        val lists = if (AVC in known) DlnaControl.HLS_MIMES else emptySet()
        return (types.flatMap(::spellings) + lists).distinct().joinToString(",") { "http-get:*:$it:*" }
    }

    private fun spellings(type: String): List<String> =
        listOf(type) + SinkList.OTHER_NAMES.firstOrNull { type in it }.orEmpty()
}
