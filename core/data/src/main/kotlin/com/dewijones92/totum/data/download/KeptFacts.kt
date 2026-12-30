package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.CopyCaptions
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPace
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.TriesSoFar
import com.dewijones92.totum.domain.WhatCame
import kotlinx.serialization.Serializable

/**
 * [DownloadFacts] as they are written down, in the file beside the downloads and in what the home server tells. A word
 * this version does not know is read as "not known", so an older phone and a newer home server understand each other.
 */
@Serializable
public data class KeptFacts(
    val askedBy: String? = null,
    val beganAtEpochMs: Long? = null,
    val endedAtEpochMs: Long? = null,
    val soundOnly: Boolean? = null,
    val route: String? = null,
    val carries: String? = null,
    val formatId: String? = null,
    val container: String? = null,
    val audioCodec: String? = null,
    val videoCodec: String? = null,
    val kbps: Int? = null,
    val height: Int? = null,
    val sizeBytes: Long? = null,
    val language: String? = null,
    val soundsOffered: Int? = null,
    val filmsOffered: Int? = null,
    val picturesOffered: Int? = null,
    val passedOver: List<String> = emptyList(),
    val bytesPerSecond: Long? = null,
    val secondsLeft: Long? = null,
    val tries: Int? = null,
    val triesOf: Int? = null,
    val lastFault: String? = null,
    val mostHeight: Int? = null,
    val captions: String? = null,
    val copyHeld: KeptFacts? = null,
)

public fun DownloadFacts.kept(): KeptFacts {
    val format = came?.format
    return KeptFacts(
        askedBy = askedBy?.name,
        beganAtEpochMs = beganAtMs,
        endedAtEpochMs = endedAtMs,
        soundOnly = soundOnly,
        route = came?.route?.name,
        carries = format?.carries?.name,
        formatId = format?.id,
        container = format?.container,
        audioCodec = format?.audioCodec,
        videoCodec = format?.videoCodec,
        kbps = format?.kbps,
        height = format?.height,
        sizeBytes = format?.sizeBytes,
        language = format?.language,
        soundsOffered = came?.offered?.sounds,
        filmsOffered = came?.offered?.films,
        picturesOffered = came?.offered?.pictures,
        passedOver = came?.passedOver.orEmpty(),
        bytesPerSecond = pace?.bytesPerSecond,
        secondsLeft = pace?.secondsLeft,
        tries = tries?.attempt,
        triesOf = tries?.of,
        lastFault = tries?.lastFault,
        mostHeight = mostHeight,
        captions = captions.takeUnless { it == CopyCaptions.SETTLED }?.name,
        copyHeld = copyHeld?.kept(),
    )
}

public fun KeptFacts.asFacts(): DownloadFacts = DownloadFacts(
    askedBy = named<AskedBy>(askedBy),
    beganAtMs = beganAtEpochMs,
    endedAtMs = endedAtEpochMs,
    soundOnly = soundOnly,
    came = whatCame(),
    pace = bytesPerSecond?.let { DownloadPace(it, secondsLeft) },
    tries = tries?.let { attempt -> triesOf?.let { TriesSoFar(attempt, it, lastFault.orEmpty()) } },
    mostHeight = mostHeight,
    captions = named<CopyCaptions>(captions) ?: CopyCaptions.SETTLED,
    copyHeld = copyHeld?.asFacts(),
)

private fun KeptFacts.whatCame(): WhatCame? {
    val route = named<DownloadRoute>(route) ?: return null
    val carries = named<Carries>(carries) ?: return null
    return WhatCame(
        route,
        FetchedFormat(carries, formatId, container, audioCodec, videoCodec, kbps, height, sizeBytes, language),
        offered(),
        passedOver,
    )
}

private fun KeptFacts.offered(): OfferedFormats? {
    return OfferedFormats(soundsOffered ?: return null, filmsOffered ?: return null, picturesOffered ?: return null)
}

private inline fun <reified T : Enum<T>> named(name: String?): T? = enumValues<T>().firstOrNull { it.name == name }
