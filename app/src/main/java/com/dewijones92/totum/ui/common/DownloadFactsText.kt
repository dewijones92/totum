package com.dewijones92.totum.ui.common

import android.content.res.Resources
import com.dewijones92.totum.R
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.formatBytes
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal fun downloadSourceText(resources: Resources, source: DownloadSource): String {
    val label = resources.getString(
        when (source.kind) {
            DownloadSourceKind.YOUTUBE -> R.string.download_source_youtube
            DownloadSourceKind.PODCAST -> R.string.download_source_podcast
            DownloadSourceKind.TORRENT -> R.string.download_source_torrent
            DownloadSourceKind.JELLYFIN -> R.string.download_source_jellyfin
        },
    )
    return listOfNotNull(label, source.name).joinToString(FACT_SEPARATOR)
}

@Suppress("CyclomaticComplexMethod")
internal fun FactLine.text(resources: Resources, nowMs: Long = System.currentTimeMillis()): String = when (this) {
    is FactLine.Fault ->
        reasonWithOneEmoji(reason) { resources.getString(R.string.download_fact_fault, it) }
    is FactLine.Waits -> transferText(resources, transfer)
    FactLine.NotKnownYet -> resources.getString(R.string.download_fact_not_known_yet)
    is FactLine.File -> resources.getString(R.string.download_fact_file, fileFacts(resources, this))
    is FactLine.Language -> resources.getString(R.string.download_fact_language, languageName(resources, tag))
    is FactLine.Route -> resources.getString(R.string.download_fact_route, routeText(resources, route))
    is FactLine.PassedOver -> resources.getString(R.string.download_fact_passed_over, why)
    is FactLine.Offered -> resources.getString(R.string.download_fact_offered, offeredText(resources, offered))
    is FactLine.Asked -> resources.getString(askedWords(by))
    is FactLine.Began -> resources.getString(R.string.download_fact_began, momentText(resources, atMs, nowMs))
    is FactLine.Ended -> resources.getString(
        if (failed) R.string.download_fact_stopped else R.string.download_fact_ended,
        momentText(resources, atMs, nowMs),
    )
    is FactLine.Again ->
        resources.getString(R.string.download_fact_again, tries.attempt, tries.of, tries.lastFault)
    is FactLine.Network ->
        resources.getString(if (wifiOnly) R.string.download_fact_wifi_only else R.string.download_fact_any_network)
    is FactLine.Kept -> keptText(resources, this)
}

/** That there is no sound by itself says why a film came. The other kinds are told when there are any. */
private fun offeredText(resources: Resources, offered: OfferedFormats): String {
    fun some(words: Int, count: Int) = count.takeIf { it > 0 }?.let { resources.getQuantityString(words, it, it) }
    return listOfNotNull(
        some(R.plurals.download_offered_sounds, offered.sounds)
            ?: resources.getString(R.string.download_offered_no_sound),
        some(R.plurals.download_offered_films, offered.films),
        some(R.plurals.download_offered_pictures, offered.pictures),
    ).joinToString(", ")
}

internal fun fileFacts(resources: Resources, file: FactLine.File): String {
    val kbps = file.kbps?.let { resources.getString(R.string.download_fact_kbps, it.toString()) }
    val id = file.id?.let { resources.getString(R.string.download_fact_format_id, it) }
    return (file.codecs + listOfNotNull(kbps, file.container, id)).joinToString(", ")
}

internal fun routeText(resources: Resources, route: DownloadRoute): String = resources.getString(
    when (route) {
        DownloadRoute.YT_DLP -> R.string.download_route_yt_dlp
        DownloadRoute.SIGNED_IN -> R.string.download_route_signed_in
        DownloadRoute.FROM_THE_STREAM -> R.string.download_route_from_the_stream
        DownloadRoute.FROM_HOME -> R.string.download_route_from_home
    },
)

private fun askedWords(by: AskedBy): Int = when (by) {
    AskedBy.A_PERSON -> R.string.download_fact_asked_by_you
    AskedBy.THE_APP -> R.string.download_fact_asked_by_the_app
    AskedBy.FOR_WIFI -> R.string.download_fact_asked_for_wifi
}

private fun keptText(resources: Resources, kept: FactLine.Kept): String {
    val where = resources.getString(placeWords(kept.place))
    val free = kept.freeBytes?.let(::formatBytes)
    return when {
        free != null -> resources.getString(R.string.download_fact_kept_free, where, free)
        else -> resources.getString(R.string.download_fact_kept, where)
    }
}

private fun languageName(resources: Resources, tag: String): String =
    Locale.forLanguageTag(tag).getDisplayLanguage(resources.configuration.locales[0]).ifBlank { tag }

/** The clock time on the same day, and the date with it otherwise. */
private fun momentText(resources: Resources, atMs: Long, nowMs: Long): String {
    val locale = resources.configuration.locales[0]
    val day = DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
    val on = day.format(Date(atMs))
    val time = clockTime(resources, atMs)
    return if (on == day.format(Date(nowMs))) time else "$on, $time"
}
