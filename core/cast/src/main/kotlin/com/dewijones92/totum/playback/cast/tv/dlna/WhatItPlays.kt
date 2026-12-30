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
    private const val ALAC = "audio/alac"
    private const val AC3 = "audio/ac3"
    private const val EAC3 = "audio/eac3"
    private const val DTS = "audio/vnd.dts"
    private const val TRUEHD = "audio/true-hd"
    private const val FLAC = "audio/flac"
    private const val MP3 = "audio/mpeg"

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
        Kind(MP3, MP3),
        Kind("audio/mp4", AAC, ALAC, AC3, EAC3),
        Kind("audio/aac", AAC),
        Kind(FLAC, FLAC),
        Kind("audio/ogg", OPUS, VORBIS, FLAC),
        Kind("audio/x-matroska", AAC, MP3, OPUS, VORBIS, FLAC, AC3, EAC3, DTS, TRUEHD),
        Kind("audio/webm", OPUS, VORBIS),
        Kind(AC3, AC3),
        Kind(EAC3, EAC3),
        Kind("audio/amr", "audio/3gpp"),
        Kind("audio/amr-wb", "audio/amr-wb"),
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
