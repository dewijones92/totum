package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.TriesSoFar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Joins what is written down about the downloads with what is only known while the app runs. It changes nothing. */
internal class WhatDownloadsSay(
    private val store: DownloadStore,
    private val phases: DownloadPhases,
    private val upgrades: Upgrades,
    private val book: DownloadFactsBook,
    private val automaticMayUse: (Signal) -> Boolean,
    private val ruleChanges: Flow<Any>,
) {
    fun states(): Flow<Map<MediaItemId, DownloadState>> =
        combine(store.observeAll(), phases.byItem, upgrades.failed) { states, phase, failed ->
            if (phase.isEmpty() && failed.isEmpty()) return@combine states
            states.mapValues { (id, state) -> state.withPhase(phase[id]).withPictureOf(failed[id]) }
        }

    fun copies(): Flow<List<DownloadedMedia>> =
        combine(store.observeDownloaded(), upgrades.failed) { copies, failed ->
            if (failed.isEmpty()) return@combine copies
            copies.map { it.withPictureOf(failed[it.item.id]) }
        }

    fun records(): Flow<List<DownloadRecord>> =
        combine(store.observeRecords(), phases.byItem, upgrades.failed) { rows, phase, failed ->
            if (phase.isEmpty() && failed.isEmpty()) return@combine rows
            rows.map { row ->
                val id = row.item.item.id
                row.copy(state = row.state.withPhase(phase[id]).withPictureOf(failed[id]))
            }
        }

    /** The rule for mobile data is asked again when it changes, and each time a download changes its phase. */
    fun facts(): Flow<Map<MediaItemId, DownloadFacts>> =
        combine(book.byItem, phases.tries, phases.byItem, ruleChanges) { known, tries, _, _ ->
            known.mapValues { it.withTries(tries) }
        }
            .untilTheSpeedIsOld(book)
            .distinctUntilChanged()

    private fun Map.Entry<MediaItemId, DownloadFacts>.withTries(tries: Map<MediaItemId, TriesSoFar>): DownloadFacts {
        val origin = value.askedBy?.origin() ?: return value
        return value.copy(tries = tries[key], wifiOnly = !origin.mayUse(A_METERED_NETWORK, automaticMayUse))
    }

    private fun DownloadState.withPhase(phase: DownloadPhase?): DownloadState =
        if (this is DownloadState.Downloading && phase != null) copy(phase = phase) else this
}

private val A_METERED_NETWORK = Signal(online = true, metered = true)
