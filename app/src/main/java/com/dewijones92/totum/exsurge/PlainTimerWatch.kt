package com.dewijones92.totum.exsurge

import com.dewijones92.totum.common.Diag

class PlainTimerWatch {
    private var ignored = 0L

    fun stepsIgnored(settings: ExsurgeSettings, inWindow: Int) {
        if (inWindow < settings.walkResetSteps) return
        ignored++
        if (ignored % LOG_EVERY != 1L) return
        Diag.log(
            ExsurgeController.TAG,
            "dewidebug exsurge steps ignored by the ${settings.clockMode}: $inWindow steps in the last " +
                "${settings.walkWindowMinutes}m would reset a step-aware clock at ${settings.walkResetSteps}; " +
                "readings of that size so far: $ignored; the sitting clock counts on",
        )
    }

    private companion object {
        const val LOG_EVERY = 50L
    }
}
