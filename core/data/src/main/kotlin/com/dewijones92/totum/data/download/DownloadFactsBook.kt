package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.withSound
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.CopyCaptions
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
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
    private class Measured(val meter: PaceMeter = PaceMeter(), @Volatile var atMs: Long = Long.MIN_VALUE) {
        fun isQuiet(now: Long) = now - atMs >= QUIET_AFTER_MS
    }

    private val measured = HashMap<MediaItemId, Measured>()
    private val facts = MutableStateFlow(emptyMap<MediaItemId, DownloadFacts>())

    /** What was told before the file was read. It is done again on what the file says. Null once that is done. */
    private var beforeTheRead: MutableList<(KnownFacts) -> KnownFacts>? = mutableListOf()
    private var hasNews = false

    /** Only one coroutine reads or writes at a time, and it ends when there is no news. */
    private var atWork = true

    init {
        scope.launch {
            add(withContext(io) { file.read() })
            writeTheNews()
        }
    }

    val byItem: StateFlow<KnownFacts> = facts.asStateFlow()

    @Synchronized
    fun began(
        id: MediaItemId,
        origin: DownloadOrigin,
        soundOnly: Boolean,
        mostHeight: Int? = null,
        replaces: Boolean = false,
    ) {
        measured.remove(id)
        val height = mostHeight.takeUnless { soundOnly }
        val now = DownloadFacts(origin.askedBy(), clockMs(), soundOnly = soundOnly, mostHeight = height)
        change(id) { before -> now.goingOnFrom(before).copy(copyHeld = before?.ofTheCopy().takeIf { replaces }) }
    }

    /** Which file comes. Bytes of a file that nobody named are not those of the file that was named before. */
    @Synchronized
    fun heard(id: MediaItemId, state: DownloadState.Downloading) = change(id) { it?.hearing(state) }

    /** Before the first byte there is no speed: the site is still being asked, or a part is found on the disk. */
    @Synchronized
    fun moved(id: MediaItemId, state: DownloadState.Downloading) {
        if (state.phase != DownloadPhase.Receiving || state.downloadedBytes == 0L) return stopped(id)
        val known = facts.value[id] ?: return
        val here = measured.getOrPut(id) { Measured() }
        here.atMs = nowMs()
        val moreComesAfterIt = (state.came ?: known.came)?.format?.carries == Carries.PICTURE
        val pace = here.meter.saw(here.atMs, state.downloadedBytes, state.totalBytes.takeUnless { moreComesAfterIt })
        change(id, isNews = false) { it?.copy(pace = pace) }
    }

    /** Nothing moves now, so there is no speed to tell. */
    @Synchronized
    fun stopped(id: MediaItemId) {
        measured.remove(id)
        change(id, isNews = false) { it?.copy(pace = null) }
    }

    /** A new copy did not come, so what is told is about the old one again, or nothing when that is not known. */
    @Synchronized
    fun backToTheCopyHeld(id: MediaItemId) {
        measured.remove(id)
        change(id) { it?.ofTheCopy() }
    }

    @Synchronized
    fun ended(id: MediaItemId) {
        measured.remove(id)
        val at = clockMs()
        change(id) { known ->
            val captions = known?.copyHeld?.captions ?: known?.captions ?: CopyCaptions.SETTLED
            known?.copy(pace = null, endedAtMs = at, captions = captions, copyHeld = null)
        }
    }

    /** What came of the captions of the copy on the disk. */
    @Synchronized
    fun captions(id: MediaItemId, now: (CopyCaptions) -> CopyCaptions) {
        val at = clockMs()
        change(id) { it.withCaptions(at, now) }
    }

    @Synchronized
    fun forget(id: MediaItemId) {
        measured.remove(id)
        change(id) { null }
    }

    /** [all] without the speed of a download that has said nothing for a while. */
    @Synchronized
    fun withoutOldSpeeds(all: KnownFacts): KnownFacts {
        val now = nowMs()
        val quiet = all.filter { (id, known) -> known.pace != null && (measured[id]?.isQuiet(now) ?: true) }
        return if (quiet.isEmpty()) all else all + quiet.mapValues { it.value.copy(pace = null) }
    }

    /** How long until the next speed in [all] is too old to be told, or null when there is none left. */
    @Synchronized
    fun untilASpeedIsOld(all: KnownFacts): Long? {
        val now = nowMs()
        return all.filterValues { it.pace != null }.keys
            .mapNotNull { id -> measured[id]?.takeUnless { it.isQuiet(now) }?.let { it.atMs + QUIET_AFTER_MS - now } }
            .minOrNull()
    }

    /** Called with the lock held. */
    private fun change(id: MediaItemId, isNews: Boolean = true, how: (DownloadFacts?) -> DownloadFacts?) {
        val before = facts.value[id]
        val after = how(before)
        beforeTheRead?.add { all -> all.with(id, how(all[id])) }
        if (after != before) facts.value = facts.value.with(id, after)
        if (!isNews || (after == before && beforeTheRead == null)) return
        hasNews = true
        if (atWork) return
        atWork = true
        scope.launch { writeTheNews() }
    }

    @Synchronized
    private fun add(written: KnownFacts) {
        val told = beforeTheRead.orEmpty()
        beforeTheRead = null
        facts.value = told.fold(written) { all, how -> how(all) }
    }

    private suspend fun writeTheNews() {
        while (true) {
            val news = takeTheNews() ?: return
            withContext(io) { file.write(news) }
            delay(WRITE_EVERY_MS)
        }
    }

    @Synchronized
    private fun takeTheNews(): KnownFacts? {
        if (!hasNews) {
            atWork = false
            return null
        }
        hasNews = false
        facts.value = facts.value.withoutTheOldest(MOST_KEPT)
        return facts.value
    }

    internal companion object {
        const val MOST_KEPT = 1_000
        const val QUIET_AFTER_MS = 5_000L
        const val WRITE_EVERY_MS = 1_000L
    }
}

internal typealias KnownFacts = Map<MediaItemId, DownloadFacts>

private fun KnownFacts.with(id: MediaItemId, known: DownloadFacts?): KnownFacts =
    if (known == null) this - id else this + (id to known)

/** Only those that have ended are counted: the oldest that has not is the one that runs now. */
private fun KnownFacts.withoutTheOldest(mostEnded: Int): KnownFacts {
    val ended = filterValues { it.endedAtMs != null }
    if (ended.size <= mostEnded) return this
    return this - ended.entries.sortedByDescending { it.value.beganAtMs ?: 0L }.drop(mostEnded).map { it.key }.toSet()
}

/** The same download as [before], begun again after a stop: it keeps the time it began and the file it had found. */
private fun DownloadFacts.goingOnFrom(before: DownloadFacts?): DownloadFacts {
    if (before == null || before.endedAtMs != null) return this
    if (before.soundOnly != soundOnly || before.askedBy != askedBy) return this
    return copy(beganAtMs = before.beganAtMs ?: beganAtMs, came = came ?: before.came)
}

/** A copy that was sent in has no facts yet, and it has only just landed when its captions are asked for. */
private fun DownloadFacts?.withCaptions(landedAtMs: Long, now: (CopyCaptions) -> CopyCaptions): DownloadFacts? {
    if (this != null && endedAtMs == null) return copy(copyHeld = copyHeld.withCaptions(landedAtMs, now))
    val copy = this ?: DownloadFacts(endedAtMs = landedAtMs)
    return copy.copy(captions = now(copy.captions)).takeIf { it != DownloadFacts(endedAtMs = copy.endedAtMs) }
}

private fun DownloadFacts.hearing(state: DownloadState.Downloading): DownloadFacts {
    val named = state.came
    val bytesOfAnother = named == null && state.phase == DownloadPhase.Receiving && state.downloadedBytes > 0
    return if (bytesOfAnother) copy(came = null) else copy(came = named?.joinedTo(came) ?: came)
}

/** yt-dlp fetches a film as a picture and then its sound, and names each by itself. Together they are the film. */
private fun WhatCame.joinedTo(before: WhatCame?): WhatCame {
    val known = before?.format ?: return this
    if (route != DownloadRoute.YT_DLP || before.route != route) return this
    val isAPartOfIt = known.carries == Carries.FILM && format.carries != Carries.FILM &&
        format.id != null && format.id in known.id.orEmpty().split('+')
    return when {
        isAPartOfIt -> before
        known.carries == Carries.PICTURE && format.carries == Carries.SOUND -> copy(format = known.withSound(format))
        else -> this
    }
}

/** A speed goes when its download has said nothing for a while, though no other news comes. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<KnownFacts>.untilTheSpeedIsOld(book: DownloadFactsBook): Flow<KnownFacts> = transformLatest { all ->
    while (true) {
        emit(book.withoutOldSpeeds(all))
        delay(book.untilASpeedIsOld(all) ?: return@transformLatest)
    }
}

internal fun DownloadOrigin.askedBy(): AskedBy = when (this) {
    DownloadOrigin.HAND -> AskedBy.A_PERSON
    DownloadOrigin.AUTOMATIC -> AskedBy.THE_APP
    DownloadOrigin.WIFI_ONLY -> AskedBy.FOR_WIFI
}

internal fun AskedBy.origin(): DownloadOrigin = DownloadOrigin.entries.first { it.askedBy() == this }
