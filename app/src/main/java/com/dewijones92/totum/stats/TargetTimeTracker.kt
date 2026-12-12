package com.dewijones92.totum.stats

import com.dewijones92.totum.common.Diag

data class TargetSight(val key: String, val label: String, val kind: String)

class TargetTimeTracker(
    private val record: (StatEvent.TargetTime) -> Unit,
    private val wallClockMs: () -> Long,
    private val monotonicMs: () -> Long,
) {
    private class Run(val sight: TargetSight, var partWall: Long, var partMono: Long, var lastSeen: Long)

    private val runs = mutableMapOf<String, Run>()

    fun observe(playing: Set<TargetSight>) {
        val now = monotonicMs()
        val keys = playing.map { it.key }.toSet()
        runs.keys.filter { it !in keys }.forEach { closeRun(runs.getValue(it), now, "it stopped playing") }
        playing.forEach { sight ->
            val run = runs[sight.key]
            when {
                run == null -> begin(sight, now)
                now - run.lastSeen > GAP_CAP_MS -> {
                    closeRun(run, now, "nothing was seen of it for ${now - run.lastSeen}ms")
                    begin(sight, now)
                }
                now - run.partMono >= PART_MS -> {
                    save(run, now, "still playing, saved in a part")
                    run.partWall = wallClockMs()
                    run.partMono = now
                    run.lastSeen = now
                }
                else -> run.lastSeen = now
            }
        }
    }

    private fun begin(sight: TargetSight, now: Long) {
        runs[sight.key] = Run(sight, wallClockMs(), now, now)
        Diag.log("play-quality", "dewidebug counting play time on ${sight.label} (${sight.kind}): it is playing")
    }

    private fun closeRun(run: Run, now: Long, why: String) {
        runs.remove(run.sight.key)
        val end = if (now - run.lastSeen > GAP_CAP_MS) run.lastSeen else now
        save(run, end, why)
    }

    private fun save(run: Run, end: Long, why: String) {
        val spent = end - run.partMono
        if (spent <= 0) return
        record(StatEvent.TargetTime(run.partWall, run.sight.label, run.sight.kind, spent))
        Diag.log(
            "play-quality",
            "dewidebug play time recorded ($why): target=${run.sight.label} kind=${run.sight.kind} playedMs=$spent",
        )
    }

    private companion object {
        const val GAP_CAP_MS = 2 * 60_000L
        const val PART_MS = 10 * 60_000L
    }
}
