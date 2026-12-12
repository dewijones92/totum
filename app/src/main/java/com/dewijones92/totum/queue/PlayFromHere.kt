package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.PlayPlacement

fun PlaybackQueue.playFromHere(chooser: PlacementChooser?, entryPoint: String, title: String, run: RunFromRow) {
    if (chooser == null) {
        Diag.log(
            "queue",
            "dewidebug play-from-here $entryPoint \"$title\": no chooser was given, so it plays now, as it always did",
        )
        return placeFromHere(PlayPlacement.NOW, run, entryPoint)
    }
    chooser.ask(entryPoint, title, run.fromThereOn.size) { placement -> placeFromHere(placement, run, entryPoint) }
}

internal fun PlaybackQueue.placeFromHere(placement: PlayPlacement, run: RunFromRow, entryPoint: String) {
    val queuing = if (placement == PlayPlacement.NOW && run.nowKeepsTheListAbove) run.items else run.fromThereOn
    Diag.log(
        "queue",
        "dewidebug play-from-here $entryPoint: ${placement.diagName} from ${run.from?.value ?: "the top"} " +
            "[list=${run.items.size} fromThereOn=${run.fromThereOn.size} queuing=${queuing.size} " +
            "group=\"${run.group.title}\"]",
    )
    placeAll(placement, queuing, run.group, startAt = run.from, reason = run.reason)
}
