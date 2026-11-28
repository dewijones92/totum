package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.Diag

internal fun QueueSnapshot.logPlaced(action: String, run: List<QueueEntry>, at: Int, sizeAfter: Int) {
    Diag.log(
        "queue",
        "dewidebug placed $action: ${run.size} item(s) " +
            "[${run.take(LOGGED_PLACED_IDS).joinToString { it.item.item.id.value }}] at #$at of $sizeAfter, " +
            "straight after $placeHow [place=#$place cursor=#$currentIndex]",
    )
}

private const val LOGGED_PLACED_IDS = 5
