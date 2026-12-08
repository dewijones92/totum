package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.targets.TargetPlayLog
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.markLabel
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class TargetPlayRecorder(
    private val scope: CoroutineScope,
    private val playLog: suspend (PlayableItem, PlayedOn) -> Unit,
) {
    private val playing = HashMap<String, String>()
    private var seeded = false

    fun noteWholeRead(listed: List<TargetState>, why: String) = note(listed, why, wholeRead = true)

    fun noteOne(state: TargetState) = note(listOf(state), "state of ${state.target.label}", wholeRead = false)

    private fun note(listed: List<TargetState>, why: String, wholeRead: Boolean) {
        val began = synchronized(playing) {
            val seen = TargetPlayLog.seen(playing.toMap(), listed)
            if (wholeRead) playing.clear() else playing.keys.removeAll(listed.map { it.target.id }.toSet())
            playing.putAll(seen.playing)
            val seeding = wholeRead && !seeded
            if (wholeRead) seeded = true
            if (seeding && seen.began.isNotEmpty()) {
                Diag.log(
                    "targets",
                    "dewidebug first read of the devices ($why): ${seen.began.size} already playing, " +
                        "not logged as new plays: ${seen.began.joinToString { it.target.label }}",
                )
            }
            if (seeding) emptyList() else seen.began
        }
        began.forEach { play ->
            val on = PlayedOn(play.target.id, play.target.markLabel())
            Diag.log(
                "targets",
                "dewidebug history: ${play.item.item.id.value} began playing on ${on.label} (${on.deviceId}); " +
                    "recorded with that device ($why)",
            )
            scope.launch { playLog(play.item, on) }
        }
    }
}
