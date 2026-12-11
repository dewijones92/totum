package com.dewijones92.totum.trip

import com.dewijones92.totum.common.Diag

data class TripVerdict(
    val wanted: Int,
    val ready: Int,
    val stillToCome: Int,
    val notFetched: List<Skipped>,
    val lowSpace: Boolean,
) {
    val allReady: Boolean get() = ready >= wanted && !lowSpace

    val readiness: Readiness
        get() = when {
            allReady -> Readiness.READY
            ready >= wanted -> Readiness.EVERYTHING_BUT_LOW_SPACE
            else -> Readiness.NOT_ALL
        }
}

enum class Readiness { READY, EVERYTHING_BUT_LOW_SPACE, NOT_ALL }

fun verdictOf(plan: TripPlan): TripVerdict = TripVerdict(
    wanted = plan.wanted.size,
    ready = plan.onPhone,
    stillToCome = (plan.wanted.size - plan.onPhone - plan.skipped.size).coerceAtLeast(0),
    notFetched = plan.skipped,
    lowSpace = plan.lowSpace,
)

internal fun TripPorts.announceVerdict(verdict: TripVerdict, late: Boolean = false) {
    val lateness = if (late) " (late: the departure passed while the app was closed)" else ""
    Diag.log(
        "trip",
        "dewidebug trip departure verdict$lateness: " +
            "ready=${verdict.ready} of wanted=${verdict.wanted} " +
            "stillToCome=${verdict.stillToCome} notFetched=${verdict.notFetched.size} " +
            "lowSpace=${verdict.lowSpace} allReady=${verdict.allReady} readiness=${verdict.readiness}",
    )
    if (verdict.wanted == 0) {
        return Diag.log("trip", "dewidebug trip departure: nothing was wanted from the queue, so no notice")
    }
    announce(verdict)
}
