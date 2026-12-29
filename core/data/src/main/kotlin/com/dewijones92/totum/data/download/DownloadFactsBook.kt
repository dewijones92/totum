package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * What is known about every download besides its state (ADR 346). Who asked, when, and which file came by which route
 * are written down, so that they are still known when the download is finished and after a restart. The speed is not.
 *
 * What is told is known at once, and nobody waits for the disk: the file is read and written on [io], from [scope].
 * News is joined together, at most one write a second, so a process that dies loses the last second of it.
 */
internal class DownloadFactsBook(
    private val file: DownloadFactsFile,
    private val clockMs: () -> Long,
    private val nowMs: () -> Long,
    private val scope: CoroutineScope,
    private val io: CoroutineContext,
) {
    /** What was told before the file was read, so that what the file says does not undo it. */
    private class BeforeTheRead {
        val forgotten = HashSet<MediaItemId>()
        val replacing = HashSet<MediaItemId>()
    }

    private class Measured(val meter: PaceMeter = PaceMeter(), @Volatile var atMs: Long = Long.MIN_VALUE) {
        fun isQuiet(now: Long) = now - atMs >= QUIET_AFTER_MS
    }

    private val measured = HashMap<MediaItemId, Measured>()
    private val ofTheCopyHeld = HashMap<MediaItemId, DownloadFacts>()
    private val facts = MutableStateFlow(emptyMap<MediaItemId, DownloadFacts>())
    private var beforeTheRead: BeforeTheRead? = BeforeTheRead()
    private var hasNews = false

    /** Only one coroutine reads or writes at a time, and it ends when there is no news. */
    private var atWork = true

    init {
        scope.launch {
            add(withContext(io) { file.read() })
            writeTheNews()
        }
    }

    val byItem: StateFlow<Map<MediaItemId, DownloadFacts>> = facts.asStateFlow()

    @Synchronized
    fun began(
        id: MediaItemId,
        origin: DownloadOrigin,
        soundOnly: Boolean,
        mostHeight: Int? = null,
        replaces: Boolean = false,
    ) {
        measured.remove(id)
        if (replaces) beforeTheRead?.replacing?.add(id)
        val before = facts.value[id]
        before?.takeIf { replaces && it.endedAtMs != null }?.let { ofTheCopyHeld[id] = it }
        val height = mostHeight.takeUnless { soundOnly }
        val now = DownloadFacts(origin.askedBy(), clockMs(), soundOnly = soundOnly, mostHeight = height)
        put(id, now.goingOnFrom(before))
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
        beforeTheRead?.forgotten?.add(id)
        if (id !in facts.value && beforeTheRead == null) return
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

    private fun put(id: MediaItemId, known: DownloadFacts) = facts.update { it + (id to known) }

    /** What was told while the file was being read is newer than the file, so it wins. */
    @Synchronized
    private fun add(written: Map<MediaItemId, DownloadFacts>) {
        val told = beforeTheRead ?: return
        beforeTheRead = null
        val known = written - told.forgotten
        told.replacing.filter { facts.value[it]?.endedAtMs == null }.forEach { id ->
            known[id]?.takeIf { it.endedAtMs != null }?.let { ofTheCopyHeld[id] = it }
        }
        facts.update { now -> known + now.mapValues { (id, one) -> one.goingOnFrom(known[id]) } }
    }

    /** Called with the lock held. */
    private fun save() {
        hasNews = true
        if (atWork) return
        atWork = true
        scope.launch { writeTheNews() }
    }

    private suspend fun writeTheNews() {
        while (true) {
            val news = takeTheNews() ?: return
            withContext(io) { file.write(news) }
            delay(WRITE_EVERY_MS)
        }
    }

    @Synchronized
    private fun takeTheNews(): Map<MediaItemId, DownloadFacts>? {
        if (!hasNews) {
            atWork = false
            return null
        }
        hasNews = false
        if (facts.value.size > MOST_KEPT) facts.update { it.newest(MOST_KEPT) }
        return facts.value
    }

    internal companion object {
        const val MOST_KEPT = 1_000
        const val QUIET_AFTER_MS = 5_000L
        const val WRITE_EVERY_MS = 1_000L
    }
}

private fun Map<MediaItemId, DownloadFacts>.newest(most: Int) =
    entries.sortedByDescending { it.value.beganAtMs ?: 0L }.take(most).associate { it.key to it.value }

/** The same download as [before], begun again after a stop: it keeps the time it began and the file it had found. */
private fun DownloadFacts.goingOnFrom(before: DownloadFacts?): DownloadFacts {
    if (before == null || before.endedAtMs != null) return this
    if (before.soundOnly != soundOnly || before.askedBy != askedBy) return this
    return copy(beganAtMs = before.beganAtMs ?: beganAtMs, came = came ?: before.came)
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
