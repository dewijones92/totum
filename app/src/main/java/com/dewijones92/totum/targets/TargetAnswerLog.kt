package com.dewijones92.totum.targets

import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.skipSegments
import com.dewijones92.totum.domain.inWords

internal class TargetAnswerLog {
    private val skips = LogOnChange("targets")

    fun note(state: TargetState) {
        noteSkips(state)
    }

    private fun noteSkips(state: TargetState) {
        val told = state.skips ?: return
        val id = state.target.id
        val item = state.current?.item?.itemId ?: return
        val segments = state.skipSegments
        skips.log(
            "$id-segments",
            "dewidebug $id: $item: ${segments.size} segment(s) for the Pi to skip: ${segments.inWords()} " +
                "[categories the Pi holds: ${told.categories ?: "none said, so its default"}]",
        )
        val last = told.last ?: return
        val line = "$item: skipped ${last.fromMs}ms -> ${last.toMs}ms (skip ${last.count} of this item, " +
            "SponsorBlock ${last.category ?: "category unknown"})"
        skips.log("$id-skipped", "dewidebug $id: the Pi $line")
        FirstUses.note(
            FirstUses.Feature.SEGMENT_SKIPPED_ON_A_DEVICE,
            "$id, ${segments.size} segment(s): ${segments.inWords()}",
            line,
        )
    }
}
