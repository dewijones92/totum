package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.data.queue.groupLabel
import com.dewijones92.totum.data.queue.movingGroup
import com.dewijones92.totum.data.queue.movingGroupPast

fun PlaybackQueue.moveGroupPast(id: String, target: Int) =
    reorder("move group ${state.value.groupLabel(id)} past place ${target + 1}") { it.movingGroupPast(id, target) }

fun PlaybackQueue.moveGroup(id: String, to: GroupDestination) =
    reorder("move group ${state.value.groupLabel(id)} to $to") { it.movingGroup(id, to) }
