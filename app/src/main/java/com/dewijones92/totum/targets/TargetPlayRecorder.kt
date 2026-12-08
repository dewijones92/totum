package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.targets.TargetPlayTracker
import com.dewijones92.totum.data.targets.TargetPlaysNoted
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.markLabel
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class TargetPlayRecorder(
    private val scope: CoroutineScope,
    private val playLog: suspend (PlayableItem, PlayedOn) -> Unit,
    private val recordsHere: () -> Boolean = { true },
) {
    private val tracker = TargetPlayTracker("phone")

    fun noteWholeRead(listed: List<TargetState>, why: String) = handle(tracker.noteWholeRead(listed, why), why)

    fun noteOne(state: TargetState) = handle(tracker.noteOne(state), "state of ${state.target.label}")

    private fun handle(noted: TargetPlaysNoted, why: String) {
        val here = recordsHere()
        noted.began.forEach { play ->
            val on = PlayedOn(play.target.id, play.target.markLabel())
            if (!here) {
                Diag.log(
                    "targets",
                    "dewidebug history: ${play.item.item.id.value} began playing on ${on.label} (${on.deviceId}); " +
                        "not recorded from this read, the Pi's own play log records it ($why)",
                )
                return@forEach
            }
            Diag.log(
                "targets",
                "dewidebug history: ${play.item.item.id.value} began playing on ${on.label} (${on.deviceId}); " +
                    "recorded with that device ($why)",
            )
            scope.launch { playLog(play.item, on) }
        }
    }
}
