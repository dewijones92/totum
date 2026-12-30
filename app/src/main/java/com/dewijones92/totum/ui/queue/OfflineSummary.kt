package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.OfflineReadiness
import com.dewijones92.totum.ui.common.Fold
import com.dewijones92.totum.ui.common.FoldAway
import com.dewijones92.totum.ui.common.LocalFolds

/**
 * One line at the top of the queue answering "could I listen to this with no signal?".
 *
 * Dewi, 2026-08-02: *"I expect the gui / labels etc to be very very clear"*. Before this the
 * only sign of offline readiness was a small headphones glyph per row, so the question could
 * only be answered by scrolling 77 of them and counting — and the case that actually bit,
 * automatic downloads paused waiting for Wi-Fi, was invisible entirely.
 *
 * States are ordered by what a person needs to know first: blocked, then in progress, then
 * done. Saying "62 of 77 ready" while downloads are stalled would be true and useless.
 */
@Suppress("CyclomaticComplexMethod")
@Composable
internal fun OfflineSummary(
    readiness: OfflineReadiness,
    /** True when automatic downloads are switched off — then this line must not promise them. */
    autoDownloadOff: Boolean,
    /** True when downloads are waiting for Wi-Fi, which is otherwise completely silent. */
    waitingForWifi: Boolean,
    modifier: Modifier = Modifier,
    playable: OfflinePlayable? = null,
    /** True when automatic downloads are held because free space is under the floor. */
    pausedForRoom: Boolean = false,
) {
    if (readiness.total + readiness.streamOnly == 0) return

    // Once nothing is left to fetch, what can never be here is named too, in one count: "62 of 66" would look as if
    // something silently went missing.
    val settled = with(readiness) { downloading + waiting + pausedForSignal + notAutomatic == 0 }
    val onlineOnly = (readiness.streamOnly + if (settled) readiness.unavailableOffline else 0).takeIf { it > 0 }
        ?.let { pluralStringResource(R.plurals.online_only_count, it, it) }
    if (readiness.total == 0 && onlineOnly != null) {
        return Banner(brief = onlineOnly, text = onlineOnly, playable = playable, modifier = modifier)
    }

    val signalLost = readiness.pausedForSignal > 0 && readiness.downloading == 0
    val text = when {
        // Named first and plainly: this is the one state where nothing will improve on its own,
        // and the person has to do something about it.
        autoDownloadOff && readiness.waiting > 0 ->
            pluralStringResource(R.plurals.queue_offline_auto_off, readiness.waiting, readiness.waiting)

        pausedForRoom && readiness.waiting > 0 ->
            pluralStringResource(R.plurals.queue_offline_paused_room, readiness.waiting, readiness.waiting)

        waitingForWifi && readiness.waiting > 0 ->
            pluralStringResource(R.plurals.queue_offline_waiting_wifi, readiness.waiting, readiness.waiting)

        signalLost -> pluralStringResource(
            R.plurals.queue_offline_paused_signal,
            readiness.pausedForSignal,
            readiness.ready,
            readiness.total,
            readiness.pausedForSignal,
        )

        readiness.downloading > 0 || readiness.waiting > 0 || readiness.pausedForSignal > 0 -> pluralStringResource(
            R.plurals.queue_offline_in_progress,
            readiness.downloading + readiness.waiting + readiness.pausedForSignal,
            readiness.ready,
            readiness.total,
            readiness.downloading + readiness.waiting + readiness.pausedForSignal,
        )

        // Downloadable, but only if asked — a film, which nothing fetches on your behalf. Said
        // before what is online only, because the two are different answers and this one
        // has something the person can do about it.
        readiness.notAutomatic > 0 -> pluralStringResource(
            R.plurals.queue_offline_manual_only,
            readiness.notAutomatic,
            readiness.ready,
            readiness.notAutomatic,
        )

        onlineOnly != null -> pluralStringResource(R.plurals.queue_offline_ready_some, readiness.ready, readiness.ready)

        else -> pluralStringResource(R.plurals.queue_offline_ready_all, readiness.ready, readiness.ready)
    }

    Banner(
        brief = if (signalLost) stringResource(R.string.queue_offline_paused_signal_brief) else text,
        text = listOfNotNull(text, onlineOnly).joinToString(" · "),
        playable = playable,
        modifier = modifier,
    )
}

internal data class OfflinePlayable(
    val count: Int,
    val offline: Boolean,
    val onlyThose: Boolean,
    val onToggle: () -> Unit,
)

/** Folded it says only [brief]. A filter that is on stays in sight, because it hides rows. */
@Composable
private fun Banner(brief: String, text: String, playable: OfflinePlayable?, modifier: Modifier = Modifier) {
    val chip = playable?.takeIf { it.count > 0 || it.onlyThose }
    val opened by LocalFolds.current.open.collectAsStateWithLifecycle()
    val open = Fold.QUEUE_DOWNLOADS in opened
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth(),
    ) {
        val inside = Modifier.padding(horizontal = 16.dp)
        if (chip == null && brief == text) {
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = inside.padding(vertical = 8.dp))
        } else {
            FoldAway(
                Fold.QUEUE_DOWNLOADS,
                inside,
                beside = { chip?.takeIf { it.onlyThose }?.let { PlayableChip(it) } },
                line = { place ->
                    Text(if (open) text else brief, style = MaterialTheme.typography.bodySmall, modifier = place)
                },
            ) {
                chip?.let { PlayableChip(it) }
            }
        }
    }
}

@Composable
private fun PlayableChip(playable: OfflinePlayable) {
    FilterChip(
        selected = playable.onlyThose,
        onClick = playable.onToggle,
        label = {
            Text(
                pluralStringResource(
                    if (playable.offline) R.plurals.queue_playable_now else R.plurals.queue_playable_with_no_signal,
                    playable.count,
                    playable.count,
                ),
            )
        },
        modifier = Modifier.testTag(QUEUE_PLAYABLE_CHIP_TAG),
    )
}

internal const val QUEUE_PLAYABLE_CHIP_TAG = "queue-playable-chip"
