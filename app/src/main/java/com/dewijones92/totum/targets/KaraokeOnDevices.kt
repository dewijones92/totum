package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.data.targets.PhoneFiles
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.asTold
import com.dewijones92.totum.data.targets.isKaraoke
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem

/** Karaoke songs on the home server's devices: the Pi is told their ids, and this phone shows their names (ADR 330). */
class KaraokeOnDevices(
    private val page: () -> KaraokePageAsk? = { null },
    private val known: (MediaItemId) -> PlayableItem? = { null },
) {
    @Volatile
    private var piCan = false

    internal fun piSays(can: Boolean) {
        if (can == piCan) return
        Diag.log("targets", "dewidebug the home server can play karaoke songs: $can (was $piCan)")
        piCan = can
    }

    /** Why a song cannot go to a device from here. Null when it can. */
    internal fun whyNot(): String? = when {
        !piCan -> PhoneFiles.noKaraokeYet
        page() == null -> PhoneFiles.noKaraokePage
        else -> null
    }

    internal fun asTold(request: TargetQueueRequest): TargetQueueRequest = request.asTold(page())

    internal fun asTold(control: TargetControl, held: TargetState?): TargetControl {
        val putBack = (control.edit as? QueueEdit.PutBack)?.item
        val isAboutASong = putBack?.isKaraoke == true || held?.entries.orEmpty().any { it.item.isKaraoke }
        return control.asTold(if (piCan && isAboutASong) page() else null)
    }

    internal fun named(states: List<TargetState>): List<TargetState> = states.map { state ->
        if (state.entries.none { it.item.isKaraoke }) return@map state
        state.copy(
            entries = state.entries.map { entry ->
                val song = if (entry.item.isKaraoke) known(MediaItemId(entry.item.itemId)) else null
                song?.let { entry.copy(item = it.toBackup()) } ?: entry
            },
        )
    }
}
