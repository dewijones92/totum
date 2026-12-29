package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * What is known about every download besides its state (ADR 346). Who asked, when, and which file came by which route
 * are written down, so that they are still known when the download is finished and after a restart. The speed is not.
 */
internal class DownloadFactsBook(
    private val file: File,
    private val clockMs: () -> Long,
    private val nowMs: () -> Long,
) {
    private class Measured(val meter: PaceMeter = PaceMeter(), @Volatile var atMs: Long = Long.MIN_VALUE)

    private val measured = HashMap<MediaItemId, Measured>()
    private val ofTheCopyHeld = HashMap<MediaItemId, DownloadFacts>()
    private val facts = MutableStateFlow(read())

    val byItem: StateFlow<Map<MediaItemId, DownloadFacts>> = facts.asStateFlow()

    /** A download that goes on after a restart keeps the time at which it began. */
    @Synchronized
    fun began(
        id: MediaItemId,
        origin: DownloadOrigin,
        soundOnly: Boolean,
        mostHeight: Int? = null,
        replaces: Boolean = false,
    ) {
        measured.remove(id)
        val by = origin.askedBy()
        facts.value[id]?.takeIf { replaces && it.endedAtMs != null }?.let { ofTheCopyHeld[id] = it }
        val before = facts.value[id]?.takeIf { it.endedAtMs == null && it.soundOnly == soundOnly && it.askedBy == by }
        val since = before?.beganAtMs ?: clockMs()
        val height = mostHeight.takeUnless { soundOnly }
        put(id, DownloadFacts(by, since, soundOnly = soundOnly, came = before?.came, mostHeight = height))
        save()
    }

    @Synchronized
    fun came(id: MediaItemId, came: WhatCame?) {
        val known = facts.value[id] ?: return
        if (came == null || known.came == came) return
        put(id, known.copy(came = came))
        save()
    }

    @Synchronized
    fun moved(id: MediaItemId, state: DownloadState.Downloading) {
        val known = facts.value[id] ?: return
        if (state.phase != DownloadPhase.Receiving) return stopped(id)
        val here = measured.getOrPut(id) { Measured() }
        here.atMs = nowMs()
        val pace = here.meter.saw(here.atMs, state.downloadedBytes, state.totalBytes?.takeIf { it.isAllOf(known) })
        if (pace != known.pace) put(id, known.copy(pace = pace))
    }

    /** Nothing moves now, so there is no speed to tell. */
    @Synchronized
    fun stopped(id: MediaItemId) {
        measured.remove(id)
        val known = facts.value[id] ?: return
        if (known.pace != null) put(id, known.copy(pace = null))
    }

    /** A new copy did not come, so what is told is about the old one again, or nothing when that is not known. */
    @Synchronized
    fun backToTheCopyHeld(id: MediaItemId) {
        val held = ofTheCopyHeld.remove(id) ?: return forget(id)
        measured.remove(id)
        put(id, held)
        save()
    }

    @Synchronized
    fun ended(id: MediaItemId) {
        measured.remove(id)
        ofTheCopyHeld.remove(id)
        val known = facts.value[id] ?: return
        put(id, known.copy(pace = null, endedAtMs = clockMs()))
        save()
    }

    @Synchronized
    fun forget(id: MediaItemId) {
        measured.remove(id)
        ofTheCopyHeld.remove(id)
        if (id !in facts.value) return
        facts.update { it - id }
        save()
    }

    /** [all] without the speed of a download that has said nothing for a while. */
    @Synchronized
    fun withoutOldSpeeds(all: Map<MediaItemId, DownloadFacts>): Map<MediaItemId, DownloadFacts> {
        val now = nowMs()
        val quiet = all.filter { (id, known) -> known.pace != null && (measured[id]?.isQuiet(now) ?: true) }
        return if (quiet.isEmpty()) all else all + quiet.mapValues { it.value.copy(pace = null) }
    }

    private fun Measured.isQuiet(now: Long) = now - atMs >= QUIET_AFTER_MS

    private fun put(id: MediaItemId, known: DownloadFacts) = facts.update { it + (id to known) }

    private fun save() {
        val all = facts.value
        val most = all.entries.sortedByDescending { it.value.beganAtMs ?: 0L }.take(MOST_KEPT)
        if (most.size < all.size) facts.value = most.associate { it.key to it.value }
        val written = most.associate { (id, known) -> id.value to known.copy(pace = null, tries = null).kept() }
        runCatching {
            file.parentFile?.mkdirs()
            file.writeTextReplacing(FORMAT.encodeToString(ALL, written))
        }.onFailure { Diag.warn("download", "dewidebug the facts of ${written.size} download(s) were not written", it) }
    }

    private fun read(): Map<MediaItemId, DownloadFacts> = runCatching {
        if (!file.exists()) return emptyMap()
        FORMAT.decodeFromString(ALL, file.readText()).entries.associate { (id, kept) ->
            MediaItemId(id) to kept.asFacts()
        }
    }.onFailure { Diag.warn("download", "dewidebug the facts of the downloads are not readable; starting afresh", it) }
        .getOrDefault(emptyMap())

    internal companion object {
        const val FILE = "download-facts.json"
        const val MOST_KEPT = 1_000
        const val QUIET_AFTER_MS = 5_000L
        private val FORMAT = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
        private val ALL = MapSerializer(String.serializer(), KeptFacts.serializer())
    }
}

/** The speed goes when a download has said nothing for a while, though no other news comes. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Map<MediaItemId, DownloadFacts>>.untilTheSpeedIsOld(
    book: DownloadFactsBook,
): Flow<Map<MediaItemId, DownloadFacts>> = transformLatest { all ->
    emit(book.withoutOldSpeeds(all))
    if (all.values.any { it.pace != null }) {
        delay(DownloadFactsBook.QUIET_AFTER_MS)
        emit(book.withoutOldSpeeds(all))
    }
}

/** The bytes that are counted are those of one file. A film in two files tells the size of both together. */
private fun Long.isAllOf(known: DownloadFacts): Boolean {
    val whole = known.came?.format?.sizeBytes ?: return true
    return whole <= this + this / A_LITTLE
}

private const val A_LITTLE = 20

internal fun DownloadOrigin.askedBy(): AskedBy = when (this) {
    DownloadOrigin.HAND -> AskedBy.A_PERSON
    DownloadOrigin.AUTOMATIC -> AskedBy.THE_APP
    DownloadOrigin.WIFI_ONLY -> AskedBy.FOR_WIFI
}

internal fun AskedBy.origin(): DownloadOrigin = DownloadOrigin.entries.first { it.askedBy() == this }
