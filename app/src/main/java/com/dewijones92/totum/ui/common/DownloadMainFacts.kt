package com.dewijones92.totum.ui.common

import android.content.res.Resources
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.pictureHeightName
import java.util.concurrent.TimeUnit

/**
 * The words for a download's facts, for every page and the notification (ADR 346): what it is in the first line, and in
 * the second how far it is and how fast it goes.
 */
internal fun mainFacts(resources: Resources, told: ToldDownload): List<String> = listOfNotNull(
    kindText(resources, told),
    listOfNotNull(sizeText(resources, told), paceText(resources, told), leftText(resources, told))
        .takeIf { it.isNotEmpty() }?.joinToString(FACT_SEPARATOR),
    captionsText(resources, told),
)

private fun captionsText(resources: Resources, told: ToldDownload): String? =
    resources.getString(R.string.download_captions_missing).takeIf { told.captionsMissing }

private fun kindText(resources: Resources, told: ToldDownload): String? {
    val words = when (told.kind ?: return null) {
        FetchedKind.SOUND -> R.string.download_kind_sound
        FetchedKind.FILM -> R.string.download_kind_film
        FetchedKind.FILM_FOR_ITS_SOUND -> R.string.download_kind_film_for_sound
        FetchedKind.EPISODE -> R.string.download_kind_episode
        FetchedKind.SOUND_ASKED -> R.string.download_kind_sound_asked
        FetchedKind.FILM_ASKED -> R.string.download_kind_film_asked
    }
    return listOfNotNull(
        resources.getString(words),
        told.height?.let(::pictureHeightName),
        told.askedHeight?.let { resources.getString(R.string.download_height_at_most, pictureHeightName(it)) },
        formatText(resources, told),
    ).joinToString(FACT_SEPARATOR)
}

/** The codec as people know it: that of the picture for a film, and otherwise that of the sound with its bitrate. */
private fun formatText(resources: Resources, told: ToldDownload): String? {
    val format = told.facts.came?.format ?: return null
    if (format.carries != Carries.SOUND && told.pillar != MediaKind.PODCAST) return format.videoCodec?.let(::codecName)
    val kbps = format.kbps?.let { resources.getString(R.string.download_fact_kbps, it.toString()) }
    return listOfNotNull(format.audioCodec?.let(::codecName), kbps).takeIf { it.isNotEmpty() }?.joinToString(" ")
}

private fun sizeText(resources: Resources, told: ToldDownload): String? {
    if (!told.moves) return null
    val whole = told.wholeBytes
    return when {
        whole != null -> resources.getString(R.string.download_bytes_of, formatBytes(told.bytes), formatBytes(whole))
        told.bytes > 0 -> resources.getString(R.string.download_bytes_so_far, formatBytes(told.bytes))
        else -> null
    }
}

private fun paceText(resources: Resources, told: ToldDownload): String? =
    told.facts.pace?.takeIf { told.moves }
        ?.let { resources.getString(R.string.download_speed, formatBytes(it.bytesPerSecond)) }

private fun leftText(resources: Resources, told: ToldDownload): String? {
    val seconds = told.facts.pace?.secondsLeft?.takeIf { told.moves } ?: return null
    val hours = TimeUnit.SECONDS.toHours(seconds)
    val minutes = TimeUnit.SECONDS.toMinutes(seconds) % MINUTES_PER_HOUR
    return when {
        hours > 0 -> resources.getString(R.string.download_left_hours, hours, minutes)
        minutes > 0 -> resources.getString(R.string.download_left_minutes, minutes)
        else -> resources.getString(R.string.download_left_seconds, seconds)
    }
}

/** What a screen reader says of it: no speed, and the time it is ready instead of the seconds left. */
internal fun spokenFacts(resources: Resources, told: ToldDownload, readyAtMs: Long?): String? = listOfNotNull(
    kindText(resources, told),
    told.wholeBytes?.takeIf { told.moves }?.let(::formatBytes),
    readyAtMs?.takeIf { told.moves }?.let { resources.getString(R.string.download_ready_at, clockTime(resources, it)) },
    captionsText(resources, told),
).takeIf { it.isNotEmpty() }?.joinToString(FACT_SEPARATOR)

private const val MINUTES_PER_HOUR = 60L
