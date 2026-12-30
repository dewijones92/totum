package com.dewijones92.totum.ytdlp.bridge

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.ytdlp.DownloadEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the bridge says it picked (`_WhatCame` in `totum_ytdlp.py`). */
public fun parseChosen(text: String): DownloadEvent.Chosen {
    val obj = Json.parseToJsonElement(text).jsonObject
    return DownloadEvent.Chosen(
        format = FetchedFormat(
            carries = when (obj.word("carries")) {
                "sound" -> Carries.SOUND
                "picture" -> Carries.PICTURE
                else -> Carries.FILM
            },
            id = obj.word("id"),
            container = obj.word("ext"),
            audioCodec = obj.word("acodec")?.takeIf { it != NO_CODEC },
            videoCodec = obj.word("vcodec")?.takeIf { it != NO_CODEC },
            kbps = obj.count("kbps")?.toInt(),
            height = obj.count("height")?.toInt(),
            sizeBytes = obj.count("bytes"),
            language = obj.word("language"),
            lengthSeconds = obj.count("seconds"),
        ),
        offered = obj.offeredAt("offered"),
    )
}

internal fun JsonObject.offeredAt(key: String): OfferedFormats? = (this[key] as? JsonObject)?.let { offered ->
    OfferedFormats(
        sounds = offered.count("sound")?.toInt() ?: 0,
        films = offered.count("film")?.toInt() ?: 0,
        pictures = offered.count("picture")?.toInt() ?: 0,
    )
}

private fun JsonObject.word(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.count(key: String): Long? = this[key]?.jsonPrimitive?.doubleOrNull?.toLong()?.takeIf { it > 0 }

private const val NO_CODEC = "none"
